package io.local.rootward.shizuku;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

/** Wall-clock departures have one identity per local calendar date, independent of cable state. */
final class DepartureTiming {
  static final long MINUTE = 60000L;
  final long date, deadline;

  DepartureTiming(LocalDate day, long deadline) {
    this.date = day.toEpochDay();
    this.deadline = deadline;
  }

  static DepartureTiming next(long now, ZoneId zone, int weekday, int minute, long lastDate) {
    if (weekday < 0 || weekday > 6 || minute < 0 || minute >= 1440) return null;
    LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
    int ahead = (weekday + 8 - today.getDayOfWeek().getValue()) % 7;
    // A skipped or already consumed occurrence may be followed by next week's departure.
    for (int weeks = 0; weeks <= 2; weeks++) {
      LocalDate day = today.plusDays(ahead + weeks * 7L);
      if (day.toEpochDay() <= lastDate) continue;
      LocalDateTime local = day.atTime(minute / 60, minute % 60);
      List<ZoneOffset> valid = zone.getRules().getValidOffsets(local);
      if (valid.isEmpty()) continue;
      long end = local.toInstant(valid.get(0)).toEpochMilli();
      if (end > now) return new DepartureTiming(day, end);
    }
    return null;
  }

  static boolean open(long start, long end, long now, int target, int level, boolean compatible) {
    return compatible && end > start && now >= start && now < end
        && (level < 0 || level > 100 || level < target);
  }

  // Each observation is milliseconds per percentage point over at least three points.
  static long conservativePace(long[] observations) {
    if (observations.length < 3) return 0;
    long[] sorted = observations.clone();
    Arrays.sort(sorted);
    return sorted[(sorted.length * 3 - 1) / 4];
  }

  static long learnedLead(int level, int target, long[] byBand) {
    if (level < 0 || target > 100 || target <= level || byBand.length != 10) return 0;
    long ms = 0;
    for (int point = level; point < target; point++) {
      long pace = byBand[point / 10];
      if (pace <= 0 || pace > 20 * MINUTE) return 0;
      ms += pace;
    }
    return Math.max(10 * MINUTE, Math.min(6 * 60 * MINUTE, ms + ms / 5 + 5 * MINUTE));
  }

}
