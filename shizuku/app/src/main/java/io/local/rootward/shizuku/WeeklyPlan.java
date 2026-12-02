package io.local.rootward.shizuku;

import android.content.SharedPreferences;
import java.time.ZoneId;
import java.util.Locale;

final class WeeklyPlan {
  static final String DAYS = "weeklyDays";
  static final String FROM_RULE = "boostFromWeekly";
  static final String[] LABELS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
  static int days(SharedPreferences p) { return p.getInt(DAYS, 0); }
  static int minutes(SharedPreferences p) { return p.getInt("weeklyMinutes", 7 * 60); }

  static String describe(SharedPreferences p) {
    int days = days(p);
    if (days == 0) return "每周补电计划";
    StringBuilder result = new StringBuilder();
    for (int i = 0; i < LABELS.length; i++) {
      if ((days & (1 << i)) != 0) {
        if (result.length() > 0) result.append('、');
        result.append(LABELS[i]);
      }
    }
    int minutes = minutes(p);
    return String.format(Locale.CHINA, "%s %02d:%02d（%s）", result, minutes / 60, minutes % 60,
        p.getString("weeklyZone", ""));
  }

  static void save(SharedPreferences p, int days, int minutes, ZoneId zone) {
    SharedPreferences.Editor edit = p.edit();
    if (p.getBoolean(FROM_RULE, false)) BoostPlan.clear(edit);
    // Retain the consumed date when editing an existing rule, including an edit inside its window.
    edit.putInt(DAYS, days).putInt("weeklyMinutes", minutes).putString("weeklyZone", zone.getId())
        .putLong("weeklySavedAt", System.currentTimeMillis()).apply();
  }

  static SharedPreferences.Editor disable(SharedPreferences.Editor edit) {
    return disableWeekly(edit).remove(DeparturePlan.MASK);
  }

  static SharedPreferences.Editor disableWeekly(SharedPreferences.Editor edit) {
    return edit.remove(DAYS).remove("weeklyMinutes").remove("weeklyZone").remove("weeklySavedAt");
  }

  static void observe(SharedPreferences p, long now, int phase, int level) {
    int days = days(p);
    if (days == 0 || level < 0 || level > 100) return;
    ZoneId zone;
    try {
      zone = ZoneId.of(p.getString("weeklyZone", ""));
    } catch (java.time.DateTimeException unavailable) {
      return;
    }
    WeeklyWindow window = WeeklyWindow.current(now, zone, days, minutes(p),
        p.getLong("weeklySavedAt", Long.MAX_VALUE), p.getLong("weeklyLastDay", Long.MIN_VALUE));
    if (window == null) return;
    SharedPreferences.Editor edit = p.edit().putLong("weeklyLastDay", window.day);
    int lo = p.getInt("low", 50), hi = p.getInt("high", 75);
    boolean activate = BoostPlan.start(p) == 0 && phase == ChargePhase.WAIT && level > lo && level < hi;
    if (activate) {
      BoostPlan.saveTo(p, edit, window.start).putBoolean(FROM_RULE, true);
    }
    // Persist the consumed date and this occurrence together before a driver or outlet may act.
    if (!edit.commit() && activate) BoostPlan.clear(p.edit()).apply();
  }

  private WeeklyPlan() {}
}
