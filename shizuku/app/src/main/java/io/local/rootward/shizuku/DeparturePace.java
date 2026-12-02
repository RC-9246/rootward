package io.local.rootward.shizuku;

import android.content.SharedPreferences;

/** Learns charging pace only from continuous, healthy observations within the same ten-point band. */
final class DeparturePace {
  private long begin, previous;
  private int first, last, source;

  void sample(SharedPreferences p, long time, int level, int plugged, boolean charging) {
    if (!charging || plugged <= 0 || level < 0 || level > 100) {
      begin = 0;
      return;
    }
    if (begin == 0 || time <= previous || time - previous > 150000 || source != plugged
        || level < last || level - last > 2 || (level - 1) / 10 > first / 10) {
      begin = time;
      first = level;
    } else if (level - first >= 3 && time - begin >= 120000) {
      long pace = (time - begin) / (level - first);
      if (pace >= 5000 && pace <= 20 * DepartureTiming.MINUTE) add(p, first / 10, pace, time);
      begin = time;
      first = level;
    }
    previous = time;
    last = level;
    source = plugged;
  }

  private static String key(int band) { return "departurePaceBand" + band; }
  private static final long MAX_AGE = 30L * 86400000;

  private static void add(SharedPreferences p, int band, long pace, long time) {
    String[] old = p.getString(key(band), "").split(",");
    StringBuilder values = new StringBuilder();
    for (int i = Math.max(0, old.length - 6); i < old.length; i++) {
      if (parse(old[i], time) > 0) values.append(old[i]).append(',');
    }
    p.edit().putString(key(band), values.append(time).append('/').append(pace).toString()).apply();
  }

  private static long parse(String value, long now) {
    int separator = value.indexOf('/');
    if (separator < 1) return 0;
    try {
      long at = Long.parseLong(value.substring(0, separator));
      long pace = Long.parseLong(value.substring(separator + 1));
      if (at <= now && now - at <= MAX_AGE && pace >= 5000 && pace <= 20 * DepartureTiming.MINUTE)
        return pace;
    } catch (NumberFormatException invalid) { /* Discard malformed old estimates. */ }
    return 0;
  }

  static long lead(SharedPreferences p, int level, int target, long now) {
    long[] bands = new long[10];
    for (int i = Math.max(0, level / 10); i <= (target - 1) / 10 && i < 10; i++) {
      String[] entries = p.getString(key(i), "").split(",");
      long[] rates = new long[entries.length];
      int count = 0;
      for (String entry : entries) {
        long pace = parse(entry, now);
        if (pace > 0) rates[count++] = pace;
      }
      bands[i] = DepartureTiming.conservativePace(java.util.Arrays.copyOf(rates, count));
    }
    return DepartureTiming.learnedLead(level, target, bands);
  }
}
