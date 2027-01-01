package io.local.rootward.shizuku;

import java.util.Locale;

/** Accumulates only consecutive, observed intervals of one session. */
final class SessionStats {
  int minPct = 101, maxPct = -1;
  long duration, currentTime, powerTime;
  double currentArea, powerArea;
  final Rate interactive = new Rate(), noninteractive = new Rate();

  static final class Rate {
    long duration;
    long netPct;
    void add(long dt, int change) { duration += dt; netPct += change; }
    String describe() {
      return duration == 0 ? "无有效区间" : String.format(Locale.CHINA, "%+.1f 个百分点/小时 · 覆盖 %s",
          netPct * 3600000d / duration, elapsed(duration));
    }
  }

  void point(SessionSeries.Sample s) {
    if (s.percent != SessionSeries.UNKNOWN) {
      minPct = Math.min(minPct, s.percent);
      maxPct = Math.max(maxPct, s.percent);
    }
  }

  void interval(SessionSeries.Sample older, SessionSeries.Sample newer) {
    if (!newer.follows(older)) return;
    long dt = newer.time - older.time;
    duration += dt;
    if (older.current != SessionSeries.UNKNOWN && newer.current != SessionSeries.UNKNOWN) {
      currentArea += (older.current + (double)newer.current) * .5e-3 * dt;
      currentTime += dt;
      if (older.mv > 0 && newer.mv > 0) {
        double first = older.current * (double)older.mv * 1e-9;
        double last = newer.current * (double)newer.mv * 1e-9;
        powerArea += (first + last) * .5 * dt;
        powerTime += dt;
      }
    }
    if (older.percent != SessionSeries.UNKNOWN && newer.percent != SessionSeries.UNKNOWN
        && Math.abs(newer.percent - older.percent) <= 5
        && older.interactive == newer.interactive) {
      int net = newer.percent - older.percent;
      if (older.interactive == 1) interactive.add(dt, net);
      if (older.interactive == 0) noninteractive.add(dt, net);
    }
  }

  String range() { return maxPct < 0 ? "未上报" : minPct + "% 至 " + maxPct + "%"; }
  String current() { return weighted(currentArea, currentTime, "%+.1f mA"); }
  String power() { return weighted(powerArea, powerTime, "%+.3f W"); }
  private static String weighted(double area, long time, String format) {
    return time == 0 ? "无有效区间" : String.format(Locale.CHINA, format, area / time) + " · 覆盖 " + elapsed(time);
  }
  static String elapsed(long millis) {
    if (millis == 0) return "0 秒";
    if (millis < 1000) return millis + " 毫秒";
    long sec = millis / 1000;
    return (sec >= 3600 ? sec / 3600 + " 小时 " : "")
        + (sec >= 60 ? sec % 3600 / 60 + " 分 " : "") + sec % 60 + " 秒";
  }
}
