package io.local.rootward.shizuku;

import java.time.Instant;
import java.util.TimeZone;

public final class CareForecastTest {
  private static final long NOW = Instant.parse("2026-11-22T13:00:30Z").toEpochMilli();
  private static final long MINUTE = 60_000L;
  private static final long START = NOW - 7 * 86_400_000L;

  private static void check(boolean ok, String message) {
    if (!ok) throw new AssertionError(message);
  }

  private static void run(CareForecast data, int session, int source, int low, int high, long rate) {
    long start = START + 3 * 60 * MINUTE * session;
    for (int i = low; i <= high; i++) {
      data.add(start + (i - low) * rate, session, i, 300, source, 2, true);
    }
  }

  private static void bandsAndSources() {
    CareForecast data = new CareForecast(NOW, 400);
    for (int i = 0; i < 3; i++) {
      run(data, i, 1, 40, 60, (i + 2) * 30_000L);
      run(data, i + 4, 4, 60, 80, MINUTE);
    }
    data.finishConnection();
    CareForecast.Estimate complete = data.estimate(45, 60, 0);
    check(complete.ready() && complete.source == 1, "best covered source");
    check(complete.fast == 15 * MINUTE && complete.slow == 30 * MINUTE, "partial first band");
    check(complete.observations[4] == 3 && complete.observations[5] == 3, "once per band per run");
    check(data.estimate(60, 80, 0).source == 4, "different coverage chooses wireless");
    check(!data.estimate(45, 75, 0).ready(), "never pool across source types");
    check(!data.estimate(45, 55, 4).ready(), "respect connected source");
    check(data.estimate(45, 55, -1) == null, "unknown source");
    check(data.estimate(55, 55, 0) == null, "already full enough");
    check(data.estimate(-1, 55, 0) == null, "missing battery");
    check(data.estimate(75, 101, 1) == null, "invalid target");
    for (int i = 10; i < 13; i++) run(data, i, 2, 90, 100, MINUTE);
    data.finishConnection();
    check(data.estimate(99, 100, 2).slow == MINUTE, "100% terminal boundary");
  }

  private static void interrupted() {
    CareForecast data = new CareForecast(NOW, 400);
    for (int session = 0; session < 3; session++) {
      long t = START + session * 60 * MINUTE;
      for (int i = 0; i <= 9; i++) {
        data.add(t + i * MINUTE, session, 60 + i, 305, 1, 2, i != 4);
        data.add(t + i * MINUTE + 2000, session, 60 + i, 305, 1, 2, i != 4);
      }
    }
    data.finishConnection();
    check(data.estimate(60, 70, 1).observations[6] == 3, "a hold cannot multiply observations");
    CareForecast repeated = new CareForecast(NOW, 400);
    for (int i = 0; i <= 9; i++) {
      repeated.add(START + (i % 5) * MINUTE, 3, 40 + i, 300, 2, 2, true);
    }
    repeated.finishConnection();
    CareForecast.Estimate partial = repeated.estimate(40, 65, 0);
    check(partial.source == 2 && partial.observations[4] == 1,
        "clock rollback cannot multiply observations or hide partial evidence");
    for (int reason = 0; reason < 10; reason++) {
      CareForecast broken = new CareForecast(NOW, 400);
      for (int session = 0; session < 3; session++) {
        long t = START + session * 60 * MINUTE;
        for (int i = 0; i < 5; i++) {
          long time = t + i * MINUTE;
          if (reason == 0 && i >= 2) time += 3 * MINUTE;
          if (reason == 1) time -= CareForecast.HISTORY;
          if (reason == 2) time += CareForecast.HISTORY;
          boolean mid = i == 2;
          broken.add(time, session, 50 + i + (reason == 3 && mid ? 4 : 0),
              reason == 4 && mid ? 400 : reason == 5 && mid ? Integer.MIN_VALUE : 300,
              reason == 6 && mid ? 4 : reason == 7 && mid ? 0 : 1,
              reason == 8 && mid ? 4 : 2, reason != 9 || !mid);
        }
      }
      broken.finishConnection();
      CareForecast.Estimate fit = broken.estimate(50, 54, 1);
      check(!fit.ready() && fit.fast == 0 && fit.slow == 0, "exclude invalid evidence " + reason);
    }
  }

  private static void bounds() {
    CareForecast data = new CareForecast(NOW, 400);
    run(data, 0, 1, 10, 20, 15_000);
    run(data, 1, 1, 10, 20, MINUTE);
    data.finishConnection();
    check(!data.estimate(10, 20, 1).ready(), "need 3 separate connections");
    run(data, 2, 1, 10, 20, 90_000);
    data.finishConnection();
    CareForecast.Estimate unstable = data.estimate(12, 19, 1);
    check(!unstable.ready() && unstable.unstable && unstable.slow == 0, "rates over 3x apart");
    for (int i = 3; i <= 23; i++) run(data, i, 1, 10, 20, MINUTE);
    data.finishConnection();
    CareForecast.Estimate recent = data.estimate(12, 19, 1);
    check(recent.ready() && recent.weakest == 21 && recent.fast == 7 * MINUTE
        && recent.slow == recent.fast, "bounded recent data replaces older values");
  }

  private static void datesAndExpiry() {
    TimeZone utc = TimeZone.getTimeZone("UTC");
    check(CareForecast.departure(NOW, 13, 1, utc) == Instant.parse("2026-11-22T13:01:00Z").toEpochMilli(),
        "today to nearest minute");
    check(CareForecast.departure(NOW, 13, 0, utc) == Instant.parse("2026-11-23T13:00:00Z").toEpochMilli(),
        "same wall minute rolls to tomorrow");
    TimeZone zone = TimeZone.getTimeZone("America/New_York");
    check(CareForecast.departure(Instant.parse("2026-11-01T04:30:00Z").toEpochMilli(), 1, 20, zone)
        == Instant.parse("2026-11-01T05:20:00Z").toEpochMilli(), "first future occurrence on fall-back");
    check(CareForecast.departure(Instant.parse("2026-11-01T05:40:00Z").toEpochMilli(), 1, 20, zone)
        == Instant.parse("2026-11-01T06:20:00Z").toEpochMilli(), "remaining occurrence on fall-back");
    check(CareForecast.departure(Instant.parse("2026-11-01T06:40:00Z").toEpochMilli(), 1, 20, zone)
        == Instant.parse("2026-11-02T06:20:00Z").toEpochMilli(), "both instances have passed");
    check(CareForecast.departure(Instant.parse("2026-04-04T14:52:00Z").toEpochMilli(), 1, 45,
            TimeZone.getTimeZone("Australia/Lord_Howe"))
        == Instant.parse("2026-04-04T15:15:00Z").toEpochMilli(), "half-hour autumn change");
    long beforeGap = Instant.parse("2026-03-07T17:10:00Z").toEpochMilli();
    check(CareForecast.departure(beforeGap, 2, 30, zone) < 0, "reject missing wall time");
    check(CareForecast.departure(beforeGap, 3, 30, zone) == Instant.parse("2026-03-08T07:30:00Z").toEpochMilli(),
        "honor spring offset");
    check(CareForecast.validDraft(NOW, NOW, NOW + MINUTE, 75), "saved plan still current");
    check(!CareForecast.validDraft(NOW + MINUTE, NOW, NOW + MINUTE, 75), "expiry is exclusive");
    check(!CareForecast.validDraft(NOW - 1, NOW, NOW + MINUTE, 75), "clock rollback");
    check(!CareForecast.validDraft(NOW, NOW, NOW + MINUTE, 101), "corrupt goal");
  }

  public static void main(String[] args) {
    for (int kind = 0; kind < 4; kind++) {
      CareForecast data = new CareForecast(NOW, -1);
      for (int j = 0; j < 3; j++) {
        long base = START + j * (kind == 1 ? 10 : 6) * MINUTE;
        for (int i = 0; i <= 4; i++)
          data.add(base + i * MINUTE, kind == 0 ? j : 1, 51 + i, kind == 3 ? 9999 : 300, 1, 2, true);
        if (kind == 2) data.add(base + 5 * MINUTE, 1, 55, 300, -1, 2, true);
      }
      data.finishConnection();
      check(data.estimate(51, 55, 1).observations[5] == (kind == 3 ? 0 : 1),
          "one observation across restarts, gaps, missing source, or invalid temperature · " + kind);
    }
    bandsAndSources();
    interrupted();
    bounds();
    datesAndExpiry();
    System.out.println("CareForecast passed: band coverage, source isolation, quality, expiry and DST");
  }
}
