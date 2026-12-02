package io.local.rootward.shizuku;

import android.content.SharedPreferences;
import java.time.DateTimeException;
import java.time.ZoneId;

final class DeparturePlan {
  static final String MASK = "departureDays";
  static final String END = "departureUntil";
  static final String TARGET = "departureTarget";
  static final String OWNER = "departureWeekday";

  static boolean exists(SharedPreferences p, int day) {
    return (p.getInt(MASK, 0) & (1 << day)) != 0;
  }

  static int time(SharedPreferences p, int day) { return p.getInt("departMinute" + day, 7 * 60); }
  static int target(SharedPreferences p, int day) { return p.getInt("departTarget" + day, p.getInt("high", 75)); }
  static int fallback(SharedPreferences p, int day) { return p.getInt("departLead" + day, 90); }
  static boolean learn(SharedPreferences p, int day) { return p.getBoolean("departLearn" + day, true); }
  static String zone(SharedPreferences p, int day) {
    return p.getString("departZone" + day, ZoneId.systemDefault().getId());
  }

  static void save(SharedPreferences p, int day, int minute, int target, int fallback, boolean learn,
      ZoneId zone) {
    SharedPreferences.Editor e = p.edit();
    if (p.getInt(OWNER, -1) == day) BoostPlan.clear(e);
    e.putInt(MASK, p.getInt(MASK, 0) | (1 << day)).putInt("departMinute" + day, minute)
        .putInt("departTarget" + day, target).putInt("departLead" + day, fallback)
        .putBoolean("departLearn" + day, learn).putString("departZone" + day, zone.getId())
        .putLong("departSaved" + day, System.currentTimeMillis()).apply();
  }

  static void remove(SharedPreferences p, int day) {
    SharedPreferences.Editor edit = p.edit();
    if (p.getInt(OWNER, -1) == day) BoostPlan.clear(edit);
    edit.putInt(MASK, p.getInt(MASK, 0) & ~(1 << day)).apply();
  }

  static DepartureTiming next(SharedPreferences p, int day, long now) {
    if (!exists(p, day)) return null;
    try {
      return DepartureTiming.next(now, ZoneId.of(zone(p, day)), day, time(p, day),
          p.getLong("departUsed" + day, Long.MIN_VALUE));
    } catch (DateTimeException unavailable) {
      return null;
    }
  }

  static boolean startNow(SharedPreferences p, long now, int goal, int minutes) {
    if (!p.getBoolean("watch", false) || goal < p.getInt("high", 75) || goal > 100
        || minutes < 10 || minutes > 360) return false;
    SharedPreferences.Editor edit = BoostPlan.clear(p.edit());
    if (p.getInt("phase", ChargePhase.FILL) == ChargePhase.MANUAL) edit.putInt("phase", ChargePhase.WAIT);
    BoostPlan.saveTo(p, edit, now).putLong(END, now + minutes * DepartureTiming.MINUTE)
        .putInt(TARGET, goal);
    if (edit.commit()) return true;
    BoostPlan.clear(p.edit()).apply();
    return false;
  }

  static void observe(SharedPreferences p, long now, int phase, int level) {
    if (p.getInt(MASK, 0) == 0 || level < 0 || level > 100) return;
    int chosen = -1;
    DepartureTiming earliest = null;
    for (int day = 0; day < 7; day++) {
      DepartureTiming next = next(p, day, now);
      if (next == null || now < p.getLong("departSaved" + day, Long.MAX_VALUE)
          || next.deadline - now > 6 * 60 * DepartureTiming.MINUTE) continue;
      int target = target(p, day);
      if (target < p.getInt("high", 75) || target > 100) continue;
      long lead = learn(p, day) ? DeparturePace.lead(p, level, target, now) : 0;
      if (lead == 0) lead = fallback(p, day) * DepartureTiming.MINUTE;
      if (now < next.deadline - lead) continue;
      if (earliest == null || next.deadline < earliest.deadline) {
        earliest = next;
        chosen = day;
      }
    }
    if (chosen < 0) return;
    int target = target(p, chosen);
    SharedPreferences.Editor e = p.edit().putLong("departUsed" + chosen, earliest.date);
    boolean activate = BoostPlan.start(p) == 0 && phase != ChargePhase.MANUAL && level < target;
    if (activate) {
      BoostPlan.saveTo(p, e, now).putLong(END, earliest.deadline)
          .putInt(TARGET, target).putInt(OWNER, chosen);
    }
    if (!e.commit() && activate) BoostPlan.clear(p.edit()).apply();
  }

  private DeparturePlan() {}
}
