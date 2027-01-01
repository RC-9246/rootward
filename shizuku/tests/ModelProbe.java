package io.local.rootward.shizuku;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Standalone JVM probe. Compile against either version's model sources without
 * Android stubs. Timings are for lookup only, never a display frame estimate.
 */
public final class ModelProbe {
  static final long NOW = 20 * 86400000L;
  static final int N = 60_000;
  static final int QUERIES = 512;

  static void capacity() {
    BatteryAnalysis report = new BatteryAnalysis(NOW);
    for (int j = 1; j <= 3; j++) {
      long epoch = j * 86400000L;
      for (int i = 0; i <= 50; i++) {
        report.add(epoch + i * 60000L, j, 50 + i / 2,
            2_000_000 + i * 20_000 + (i == 50 ? 140_000 : 0), 1, 2, 0);
      }
      report.add(epoch + 51 * 60000L, j, 75, 0, 0, 3, 0);
    }
    BatteryAnalysis.Evidence result = report.evidence();
    System.out.println("Endpoint counter jumps · 4000 mAh fixture +140000 µAh at each final point · "
        + (result.available() ? result.estimate + " mAh" : "withheld"));
  }

  static void forecast() {
    long date = Instant.parse("2026-11-01T05:40:00Z").toEpochMilli();
    long destination = CareForecast.departure(date, 1, 20, TimeZone.getTimeZone("America/New_York"));
    System.out.println("Next 01:20 on fall-back from 01:40 EDT · minutes ahead "
        + (destination - date) / 60_000);
    CareForecast data = new CareForecast(NOW, 400);
    for (int j = 0; j < 3; j++) for (int i = 0; i <= 4; i++) {
      data.add(NOW - 3600000 + (j * 5 + i) * 60_000, j, 50 + 2 * j + i, 300, 1, 2, true);
    }
    data.finishConnection();
    CareForecast.Estimate estimate = data.estimate(50, 55, 1);
    System.out.println("Recording restarted twice with no cable break · observations "
        + estimate.observations[5] + ", ready " + estimate.ready());
  }

  static void trends() {
    List<TrendHistory.Row> rows = new ArrayList<>();
    for (int i = 0; i < N; i++) {
      int temp = i == 501 ? 680 : i == 502 ? 120 : i == 503 ? SessionSeries.UNKNOWN : 310 + i % 7;
      rows.add(new TrendHistory.Row(new SessionSeries.Sample(i, i * 1000L, 1,
          50, temp, 1000000, 1, 2, 1_500_000, 0, 4100), 1, null));
    }
    TrendHistory h = new TrendHistory(rows, false);
    long[] timings = new long[QUERIES];
    int hash = 0;
    for (int round = 0; round < 3; round++) {
      for (int i = 0; i < QUERIES; i++) {
        int expected = (i * 11369) % N;
        long time = expected * 1000L + 426;
        long start = System.nanoTime();
        int selected = h.nearest(time);
        timings[i] = System.nanoTime() - start;
        if (selected != expected) throw new AssertionError("incorrect sample " + selected);
        hash = 31 * hash + selected;
      }
    }
    Arrays.sort(timings);
    System.out.printf(Locale.ROOT,
        "Lookup only · %d rows, %d queries after two warm-ups · p50/p95/p99 %.3f/%.3f/%.3f µs · checksum %d%n",
        N, QUERIES, timings[255] / 1000d, timings[486] / 1000d, timings[506] / 1000d, hash);
    SessionSeries.Sample broken = new SessionSeries.Sample(0, 0, 1, 50, 9999,
        1_000_000, 1, 2, 1_500_000, 0, 4_100_000);
    System.out.println("Invalid legacy sensor units · " + TrendHistory.Metric.TEMP.display(
        TrendHistory.Metric.TEMP.value(broken)) + ", "
        + TrendHistory.Metric.POWER.display(TrendHistory.Metric.POWER.value(broken)));
  }

  public static void main(String[] args) {
    capacity();
    forecast();
    trends();
  }
}
