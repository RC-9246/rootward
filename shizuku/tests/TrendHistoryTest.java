package io.local.rootward.shizuku;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class TrendHistoryTest {
  private static final int UNKNOWN = SessionSeries.UNKNOWN;

  private static TrendHistory.Row row(int id, long time, long segment, int pct, int temp,
      int current, int mv, int plug, int policy) {
    return new TrendHistory.Row(new SessionSeries.Sample(id, time, segment, pct, temp, current,
        plug, plug > 0 ? 2 : 3, UNKNOWN, 0, mv), policy, null);
  }

  private static void check(boolean value, String name) {
    if (!value) throw new AssertionError(name);
  }

  private static void near(double actual, double expected) {
    check(Math.abs(actual - expected) < 1e-8, "Expected " + expected + ", got " + actual);
  }

  private static void statistics() {
    TrendHistory h = new TrendHistory(Arrays.asList(
        row(1,      0, 0, 40, 390, 1_000_000, 4000, 1, 1),
        row(2,  30000, 0, 40, 400, 2_000_000, 4000, 1, 1),
        row(3, 120000, 0, 41, 405, 2_000_000, 4000, 1, 1),
        row(4, 180000, 0, 42, UNKNOWN, UNKNOWN, 4000, 1, 1),
        row(5, 240000, 0, 42, 398, -500_000, 4000, 0, 0),
        row(6, 300000, 0, 41, 397, -500_000, 4000, 0, 0)), false);
    check(h.overall.duration == 240000 && h.charging.duration == 180000, "source boundary");
    check(h.charging.powerTime == 120000 && h.temperatureTime == 180000, "missing endpoints");
    check(h.warmTime == 90000, "both endpoints must reach thermal reference");
    check(h.unplugged.noninteractive.netPct == -1, "screen-off change while unplugged");
    near(h.charging.powerArea / h.charging.powerTime, 7.5);
    near(h.range(TrendHistory.Metric.POWER).low, -2);
    near(h.range(TrendHistory.Metric.POWER).high, 8);
    check(h.range(TrendHistory.Metric.TEMP).peakIndex == 2, "inspect peak temperature");
    check(h.range(TrendHistory.Metric.POWER).count == 5, "valid power count");
    check(h.nearest(160000) == 3, "inspection preserves missing point");
    check(h.nearest(180001) == 3, "time-based hit testing");
    check(h.nearest(270000) == 5, "use newer sample on equal distance");
  }

  private static void boundaries() {
    TrendHistory h = new TrendHistory(Arrays.asList(
        row(1, 10000, 2, 10, 300, 100000, 4000, 1, 1),
        row(2, 15000, 3, 10, 300, 100000, 4000, 1, 1),
        row(4, 20000, 3, 10, 300, 100000, 4000, 1, 1),
        row(5, 19000, 3, 10, 300, 100000, 4000, 1, 1),
        row(6, 19000, 3, 10, 300, 100000, 4000, 1, 1),
        row(7, 220000, 3, 10, 300, 100000, 4000, 1, 1),
        row(8, 230000, 3, 10, 300, 100000, 4000, -1, 1),
        row(9, 240000, 3, 10, 300, 100000, 4000, -1, 1)), false);
    check(h.overall.duration == 0 && h.breaks == 7 && h.clockChanges == 2,
        "session, row gaps, reversed and repeated clocks, long gaps and missing plug split curves");
    check(h.trials.isEmpty(), "singletons are not full sessions");
    check(h.start == 10000 && h.end == 240000, "actual observed time bounds");
    TrendHistory empty = new TrendHistory(Collections.emptyList(), false);
    check(Double.isNaN(empty.range(TrendHistory.Metric.LEVEL).high), "no fabricated zero");
  }

  private static void accessories() {
    List<TrendHistory.Row> rows = new ArrayList<>();
    int id = 0;
    for (int i = 0; i < 4; i++) {
      for (int j = 0; j < 5; j++) {
        int temp = i == 2 ? 305 : 293;
        rows.add(row(++id, id * 60000L, i, 50, temp, (i + 1) * 500000, 4000, 1,
            i == 3 ? UNKNOWN : 1));
      }
    }
    TrendHistory h = new TrendHistory(rows, false);
    check(h.suggestedA == 2 && h.suggestedB == 3, "preselect sessions with the longest coverage");
    TrendHistory.Trial first = h.trials.get(3), second = h.trials.get(2);
    TrendHistory.Comparison pair = new TrendHistory.Comparison(first, second);
    check(pair.duration == 240000 && pair.bins == 1, "matched time");
    near(pair.firstMa, 500);
    near(pair.secondMa, 1000);
    check(first.data.compare(second.data, "A", "B").contains("4.0 分钟"), "old workflow parity");
    check(Double.isNaN(new TrendHistory.Comparison(first, h.trials.get(1)).firstMa),
        "mismatched temperatures");
    check(Double.isNaN(new TrendHistory.Comparison(first, h.trials.get(0)).firstMa),
        "missing policy");
    check(Double.isNaN(new TrendHistory.Comparison(first, first).firstMa), "same session");
    TrendHistory few = new TrendHistory(rows.subList(0, 8), false);
    TrendHistory.Comparison shortPair = new TrendHistory.Comparison(few.trials.get(0), few.trials.get(1));
    check(Double.isNaN(shortPair.firstMa) && shortPair.duration == 120000, "under 3 minutes");
  }

  private static void csv() throws Exception {
    TrendHistory.Row first = row(1, 123, 12, -1, UNKNOWN, UNKNOWN, UNKNOWN, 1, UNKNOWN);
    TrendHistory h = new TrendHistory(Arrays.asList(
        new TrendHistory.Row(first.point, UNKNOWN, "private accessory"),
        row(2, 456, 12, 43, 303, -500000, 4100, 0, 0)), false);
    StringWriter out = new StringWriter();
    h.writeCsv(out);
    String[] lines = out.toString().split("\n");
    check(lines.length == 3 && lines[0].split(",").length == 12, "one row per sample");
    check(lines[1].equals("123,12,,,,,1,2,,0,,"), "absent metrics stay blank");
    check(lines[2].equals("456,12,43,303,4100,-500000,0,3,,0,0,-2.05"), "signed battery watts");
    check(!out.toString().contains("private"), "no accessory labels in CSV");
  }

  public static void main(String[] args) throws Exception {
    TrendHistory bad = new TrendHistory(Arrays.asList(
        row(1, 0, 1, 40, 299, 100000, 4000, 1, 1),
        row(2, 60000, 1, 41, -9999, Integer.MAX_VALUE, 4100000, 1, 1),
        row(3, 120000, 1, 42, 9999, 1200000, 4100000, 1, 1)), false);
    check(bad.temperatureTime == 0 && bad.range(TrendHistory.Metric.TEMP).count == 1
        && bad.range(TrendHistory.Metric.POWER).count == 1, "invalid legacy readings do not create peaks");
    List<TrendHistory.Row> dense = new ArrayList<>();
    for (int i = 0; i < 60000; i++)
      dense.add(row(i, i * 1000L, 1, 50, i == 501 ? 680 : i == 502 ? 120 :
          i == 503 ? UNKNOWN : 310 + (i % 7), 1000000, 4100, 1, 1));
    TrendHistory h = new TrendHistory(dense, false);
    List<Integer> starts = new ArrayList<>(), vertices = new ArrayList<>();
    h.plot(TrendHistory.Metric.TEMP, 360, (i, start) -> {
      vertices.add(i);
      if (start) starts.add(i);
    });
    check(starts.equals(Arrays.asList(0, 504)), "no bridge over missing data");
    check(vertices.contains(501) && vertices.contains(502) && !vertices.contains(503)
        && vertices.contains(59999) && vertices.size() <= 4 * 362, "pixel buckets preserve both spikes and endpoints");
    for (int i = 1; i < vertices.size(); i++)
      check(vertices.get(i - 1) < vertices.get(i), "peak and trough stay in sample order");
    for (int i = 0; i < 60000; i++)
      check(h.nearest(i * 1000L) == i, "all 60000 samples remain addressable");
    check(h.nearest(0) == 0 && h.nearest(65_000_000L) == 59999, "endpoint selection");
    TrendHistory rollback = new TrendHistory(Arrays.asList(dense.get(13), dense.get(8),
        dense.get(14), dense.get(8)), false);
    check(rollback.nearest(8000) == 3 && rollback.nearest(13500) == 2, "rollback and duplicate ties");
    System.out.println("Dense trend · " + vertices.size() + " vertices at 360 px, 60000/60000 points selectable");
    statistics();
    boundaries();
    accessories();
    csv();
    System.out.println("Trend history: coverage, signed power, gaps, thermal time, accessory matching and CSV passed");
  }
}
