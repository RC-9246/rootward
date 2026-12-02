package io.local.rootward.shizuku;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public final class WeeklyWindowTest {
  static final ZoneId UTC = ZoneId.of("UTC");
  static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  static long at(String iso) { return Instant.parse(iso).toEpochMilli(); }
  static void check(boolean ok) { if (!ok) throw new AssertionError(); }
  static WeeklyWindow open(String time, ZoneId zone, int days, int minute) {
    return WeeklyWindow.current(at(time), zone, days, minute, 0, Long.MIN_VALUE);
  }
  public static void main(String[] args) {
    int saturday = 1 << 5, sunday = 1 << 6, clock = 7 * 60;
    check(open("2026-11-28T06:59:59Z", UTC, saturday, clock) == null);
    WeeklyWindow first = open("2026-11-28T07:00:00Z", UTC, saturday, clock);
    check(first != null && first.start == at("2026-11-28T07:00:00Z"));
    check(open("2026-11-28T07:59:59Z", UTC, saturday, clock).day == first.day);
    check(open("2026-11-28T08:00:00Z", UTC, saturday, clock) == null);
    check(open("2026-11-28T07:10:00Z", UTC, sunday, clock) == null);
    check(WeeklyWindow.current(first.start + 60000L, UTC, saturday, clock, first.start, -1) == null);
    check(WeeklyWindow.current(first.start, UTC, saturday, clock, 0, first.day) == null);
    check(WeeklyWindow.current(first.start, UTC, saturday, clock, 0, first.day + 1) == null);
    check(WeeklyWindow.current(first.start + 7 * 86400000L, UTC, saturday, clock, 0, first.day) != null);
    WeeklyWindow midnight = open("2026-11-29T00:29:59Z", UTC, saturday, 23 * 60 + 30);
    check(midnight != null && midnight.day == LocalDate.of(2026,11,28).toEpochDay());
    check(open("2026-11-29T00:30:00Z", UTC, saturday, 23 * 60 + 30) == null);
    check(open("2026-03-08T07:40:00Z", NEW_YORK, sunday, 150) == null);
    check(open("2026-11-01T05:30:00Z", NEW_YORK, sunday, 90).start == at("2026-11-01T05:30:00Z"));
    check(open("2026-11-01T06:30:00Z", NEW_YORK, sunday, 90) == null);
    check(open("2026-11-28T07:15:00Z", UTC, 0, clock) == null);
    check(open("2026-11-28T07:15:00Z", UTC, 127, 1440) == null);
    System.out.println("Weekly windows: weekdays, boundaries, restart deduplication, midnight, clock rollback, DST gaps and overlaps passed");
  }
}
