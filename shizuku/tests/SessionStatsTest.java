package io.local.rootward.shizuku;

public class SessionStatsTest {
  static final int U = SessionSeries.UNKNOWN;
  static SessionSeries.Sample sample(long id, long millis, int level, int ua, int mv, int interactive) {
    return new SessionSeries.Sample(id, millis, 18, level, 320, ua, 2, 2, U, interactive, mv);
  }
  static void check(boolean pass,String name) { if (!pass) throw new AssertionError(name); }
  public static void main(String[] args) {
    SessionSeries.Sample a = sample(1, 1000, 55, 100000, 4000, 1);
    SessionSeries.Sample b = sample(2, 11000, 57, 300000, 4000, 1);
    SessionSeries.Sample c = sample(3, 31000, 56, -100000, 4000, 0);
    SessionSeries.Sample d = sample(4, 41000, 54, U, U, 0);
    SessionSeries.Span span = new SessionSeries.Span(d);
    span.prepend(c); span.prepend(b); span.prepend(a);
    SessionStats stats = span.stats;
    check(stats.duration == 40000 && stats.currentTime == 30000 && stats.powerTime == 30000, "coverage omits missing endpoint");
    check(Math.abs(stats.currentArea / stats.currentTime - 400d / 3) < 1e-6, "unequal durations and signed current");
    check(Math.abs(stats.powerArea / stats.powerTime - (1.6 / 3)) < 1e-9, "signed endpoint voltage times current");
    check(stats.interactive.netPct == 2 && stats.interactive.duration == 10000
        && stats.noninteractive.netPct == -2 && stats.noninteractive.duration == 10000, "separate stable interactive intervals");
    check(stats.minPct == 54 && stats.maxPct == 57, "interior extreme");
    SessionSeries.Sample unknown = sample(5, 51000, -1, -200000, -1, U);
    stats.interval(unknown, sample(6, 61000, 59, -100000, 0, U));
    check(stats.powerTime == 30000 && stats.currentTime == 40000, "valid current when power lacks voltage");
    stats.interval(d, sample(6, 51000, 59, 0, 4100, 1));
    stats.interval(d, sample(5, 35000, 59, 0, 4100, 1));
    stats.interval(d, sample(5, 41001+UsageWindow.MAX_GAP, 59, 0, 4100, 1));
    check(stats.duration == 50000, "ID holes, reverse time and timeouts excluded");
    SessionStats empty = new SessionSeries.Span(unknown).stats;
    SessionStats correction = new SessionStats();
    correction.interval(a, sample(2, 61000, 97, 100000, 4100, 1));
    check(correction.duration == 60000 && correction.interactive.duration == 0,
        "a gauge reset cannot be interpreted as a screen-on rate");
    check(empty.duration == 0 && empty.range().equals("未上报") && empty.current().equals("无有效区间"), "single missing record");
    System.out.println("Session comparison: weighted signed power/current, thermal and level coverage, interactive bins, missing and discontinuous inputs passed");
  }
}
