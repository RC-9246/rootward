package io.local.rootward.shizuku;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

/** One elapsed hour from a selected wall-clock start in the user's chosen zone. */
final class WeeklyWindow {
  final long start, day;

  private WeeklyWindow(long start, long day) {
    this.start = start;
    this.day = day;
  }

  static WeeklyWindow current(long now, ZoneId zone, int days, int minutes, long savedAt, long lastDay) {
    if (days <= 0 || days > 127 || minutes < 0 || minutes >= 1440) return null;
    LocalDate date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
    // A late-night window may continue on the following calendar day.
    for (int back = 0; back <= 1; back++) {
      LocalDate candidate = date.minusDays(back);
      if (candidate.toEpochDay() <= lastDay
          || (days & (1 << (candidate.getDayOfWeek().getValue() - 1))) == 0) continue;
      LocalDateTime time = candidate.atTime(minutes / 60, minutes % 60);
      List<ZoneOffset> offsets = zone.getRules().getValidOffsets(time);
      if (offsets.isEmpty()) continue;
      // At a backwards clock change the first occurrence owns this date.
      long at = time.toInstant(offsets.get(0)).toEpochMilli();
      if (at > savedAt && at <= now && now - at < BoostWindow.HOUR)
        return new WeeklyWindow(at, candidate.toEpochDay());
    }
    return null;
  }

}
