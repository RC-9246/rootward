package io.local.rootward.shizuku;

import android.content.SharedPreferences;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Preference access is shared by the UI, foreground observer and optional driver. */
final class BoostPlan {
  static final String START = "boostStart";
  static final String REACHED = "boostReachedBetweenSamples";
  static final String ANNOUNCED = "boostAnnounced";
  static final int NOTICE = 36;
  private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA);

  static long start(SharedPreferences p) { return p.getLong(START, 0); }
  static boolean sameLimits(SharedPreferences p, int lo, int hi, int hot) {
    return p.getInt("boostLow", -1) == lo && p.getInt("boostHigh", -1) == hi
        && p.getInt("boostHeat", -1) == hot;
  }
  static BoostWindow.Stage stage(SharedPreferences p, long now, int phase, int level) {
    int lo = p.getInt("low", 50), hi = p.getInt("high", 75), hot = p.getInt("heat", 40);
    long at = start(p);
    if (at > 0 && p.getLong(REACHED, 0) == at) return BoostWindow.Stage.FINISHED;
    if (departure(p)) {
      if (at <= 0 || target(p) < hi || target(p) > 100 || end(p) - at > 6 * BoostWindow.HOUR)
        return BoostWindow.Stage.FINISHED;
      boolean open = DepartureTiming.open(start(p), end(p), now, target(p), level,
          sameLimits(p, lo, hi, hot) && phase != ChargePhase.MANUAL);
      return open ? BoostWindow.Stage.OPEN : BoostWindow.Stage.FINISHED;
    }
    return BoostWindow.stage(start(p), now, sameLimits(p, lo, hi, hot), phase, level, lo, hi);
  }
  static boolean departure(SharedPreferences p) { return p.contains(DeparturePlan.END); }
  static int target(SharedPreferences p) { return p.getInt(DeparturePlan.TARGET, p.getInt("high", 75)); }
  static long end(SharedPreferences p) { return p.getLong(DeparturePlan.END, start(p) + BoostWindow.HOUR); }

  static boolean permits(SharedPreferences p, long now, int phase, int level, int temp, boolean blocked) {
    BoostWindow.Stage stage = stage(p, now, phase, level);
    if (departure(p))
      return stage == BoostWindow.Stage.OPEN && level >= 0 && level < target(p)
          && temp != Integer.MIN_VALUE && !blocked;
    return BoostWindow.permits(stage, level, p.getInt("low", 50), p.getInt("high", 75), temp, blocked);
  }

  static String window(SharedPreferences p) { return window(start(p), end(p)); }
  static String window(long start) { return window(start, start + BoostWindow.HOUR); }
  private static String window(long start, long end) {
    ZoneId zone = ZoneId.systemDefault();
    return CLOCK.format(Instant.ofEpochMilli(start).atZone(zone)) + " 至 "
        + CLOCK.format(Instant.ofEpochMilli(end).atZone(zone));
  }
  static void save(SharedPreferences p, long at) {
    saveTo(p, p.edit(), at).remove(WeeklyPlan.FROM_RULE).apply();
  }
  static SharedPreferences.Editor saveTo(SharedPreferences p, SharedPreferences.Editor edit, long at) {
    return edit.remove(ClimatePlan.ALARM_OWNER).remove(DeparturePlan.END).remove(DeparturePlan.TARGET).remove(DeparturePlan.OWNER)
        .putLong(START, at).putInt("boostLow", p.getInt("low", 50))
        .putInt("boostHigh", p.getInt("high", 75)).putInt("boostHeat", p.getInt("heat", 40))
        .remove(ANNOUNCED).remove(REACHED);
  }
  static SharedPreferences.Editor clear(SharedPreferences.Editor edit) {
    return edit.remove(ClimatePlan.ALARM_OWNER).remove(START).remove(DeparturePlan.END).remove(DeparturePlan.TARGET).remove(DeparturePlan.OWNER)
        .remove(WeeklyPlan.FROM_RULE).remove("boostLow").remove("boostHigh").remove("boostHeat")
        .remove(ANNOUNCED).remove(REACHED);
  }
}
