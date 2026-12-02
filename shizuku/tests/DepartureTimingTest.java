package io.local.rootward.shizuku;

import java.time.*;

public final class DepartureTimingTest {
  static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
  static long at(String time) { return Instant.parse(time).toEpochMilli(); }

  public static void main(String[] args) {
    ZoneId ny = ZoneId.of("America/New_York");
    DepartureTiming spring = DepartureTiming.next(at("2026-03-07T12:00:00Z"), ny, 6, 150, Long.MIN_VALUE);
    check(spring.deadline == at("2026-03-15T06:30:00Z"), "missing 02:30 skipped");
    long start = at("2026-11-01T04:30:00Z");
    DepartureTiming fall = DepartureTiming.next(start, ny, 6, 90, Long.MIN_VALUE);
    check(fall.deadline == at("2026-11-01T05:30:00Z"), "first wall time");
    check(DepartureTiming.next(start, ny, 6, 90, fall.date).deadline == at("2026-11-08T06:30:00Z"),
        "skip/consumed occurrence survives rollback");
    check(DepartureTiming.next(at("2026-10-31T22:00:00Z"), ZoneId.of("UTC"), 6, 15, Long.MIN_VALUE)
        .deadline == at("2026-11-01T00:15:00Z"), "previous day's charge lead");
    check(DepartureTiming.open(start, fall.deadline, start, 90, 75, true), "passes regular upper");
    check(!DepartureTiming.open(start, fall.deadline, start, 90, 90, true), "stops at trip target");
    check(!DepartureTiming.open(start, fall.deadline, fall.deadline, 90, 80, true), "expires at departure");
    check(!DepartureTiming.open(start, fall.deadline, start-1, 90, 70, true), "rollback withdraws grant");
    check(!DepartureTiming.open(start, fall.deadline, start, 90, 70, false), "veto by changed profile");
    check(DepartureTiming.conservativePace(new long[]{4,2}) == 0, "needs three measurements");
    check(DepartureTiming.conservativePace(new long[]{30000,40000,120000,200000}) == 120000, "upper quartile");
    long[] bands = new long[10]; bands[7]=60000; bands[8]=120000;
    check(DepartureTiming.learnedLead(75, 90, bands) == 35*60000, "integrates different rates and margin");
    check(DepartureTiming.learnedLead(75, 91, bands) == 0, "missing upper band uses fallback");
    System.out.println("Departure timing: DST, distinct dates, target, rollback, expiry, rate and missing-band fallback passed");
  }
}
