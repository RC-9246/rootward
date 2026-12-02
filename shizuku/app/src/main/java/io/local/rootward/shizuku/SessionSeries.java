package io.local.rootward.shizuku;

import java.util.ArrayList;
import java.util.Locale;

/** Groups real stored samples in recording order. Clock changes and missing intervals end a group. */
final class SessionSeries {
  static final int UNKNOWN = Integer.MIN_VALUE;
  static final int BATCH = 240;

  enum Filter {
    ALL("全部电源"), CONNECTED("仅接电"), BATTERY("仅离电");
    final String label;
    Filter(String label) { this.label = label; }
    boolean accepts(int plug) {
      return this == ALL || (this == CONNECTED && plug > 0) || (this == BATTERY && plug == 0);
    }
  }

  static final class Sample {
    final long id, time, segment;
    final int percent, temp, current, plug, status, charge, interactive, mv;
    Sample(long id, long time, long segment, int percent, int temp, int current,
        int plug, int status, int charge, int interactive, int mv) {
      this.id = id;
      this.time = time;
      this.segment = segment;
      this.percent = percent >= 0 && percent <= 100 ? percent : UNKNOWN;
      this.temp = temp;
      this.current = current;
      this.plug = plug;
      this.status = status;
      this.charge = charge;
      this.interactive = interactive;
      this.mv = mv;
    }

    boolean follows(Sample older) {
      return id == older.id + 1 && segment == older.segment && plug == older.plug
          && time > older.time && time - older.time <= UsageWindow.MAX_GAP;
    }

    String source() {
      switch (plug) {
        case 0: return "离电";
        case 1: return "接电 · 适配器";
        case 2: return "接电 · USB";
        case 4: return "接电 · 无线";
        case 8: return "接电 · 底座";
        default: return plug > 0 ? "接电" : "电源未知";
      }
    }

    String state() {
      switch (status) {
        case 2: return "正在充电";
        case 3: return "正在放电";
        case 4: return "未充电";
        case 5: return "已充满";
        default: return "状态未知";
      }
    }
  }

  enum Metric {
    LEVEL("电量", "%"), TEMP("温度", "°C"), CURRENT("电池端电流", "mA");
    final String label, unit;
    Metric(String label, String unit) { this.label = label; this.unit = unit; }
    double value(Sample p) {
      int raw = this == LEVEL ? p.percent : this == TEMP ? p.temp : p.current;
      if (raw == UNKNOWN) return Double.NaN;
      return this == LEVEL ? raw : this == TEMP ? raw / 10d : raw / 1000d;
    }
    String display(double v) {
      return Double.isNaN(v) ? "未上报" : String.format(Locale.CHINA, this == LEVEL ? "%.0f%s" : "%.1f %s", v, unit);
    }
  }

  static final class Span {
    Sample first;
    final Sample last;
    int count = 1;
    final SessionStats stats = new SessionStats();
    int peak;
    Span(Sample s) { first = last = s; peak = s.temp; stats.point(s); }
    void prepend(Sample s) {
      stats.point(s);
      stats.interval(s, first);
      first = s;
      count++;
      peak = Math.max(peak, s.temp);
    }
    String levels() {
      return Metric.LEVEL.display(Metric.LEVEL.value(first)) + " → " + Metric.LEVEL.display(Metric.LEVEL.value(last));
    }
  }

  static final class Page {
    final ArrayList<Span> spans = new ArrayList<>();
    private final Filter filter;
    private final int limit;
    private Span span;
    boolean hasOlder;
    Page(Filter filter, int limit) { this.filter = filter; this.limit = limit; }

    boolean addDescending(Sample s) {
      if (span != null && span.first.follows(s)) {
        span.prepend(s);
        return true;
      }
      span = null;
      if (!filter.accepts(s.plug)) return true;
      if (spans.size() == limit) {
        hasOlder = true;
        return false;
      }
      span = new Span(s);
      spans.add(span);
      return true;
    }
  }
  private SessionSeries() {}
}
