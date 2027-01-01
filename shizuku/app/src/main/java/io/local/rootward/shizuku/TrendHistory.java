package io.local.rootward.shizuku;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A bounded snapshot shared by the plot, the measurements and the selected-range export. */
final class TrendHistory {
  static final int MAX_ROWS = 60000;
  static final int MAX_TRIALS = 24;
  static final int REFERENCE_C = 40;

  enum Metric {
    LEVEL("%", "%.0f"), TEMP("°C", "%.1f"), POWER("W", "%.2f"), CURRENT("mA", "%.1f");

    final String unit, format;
    Metric(String unit, String format) {
      this.unit = unit;
      this.format = format;
    }

    double value(SessionSeries.Sample p) {
      switch (this) {
        case LEVEL: return SessionSeries.Metric.LEVEL.value(p);
        case TEMP: return SessionSeries.Metric.TEMP.value(p);
        case CURRENT: return SessionSeries.Metric.CURRENT.value(p);
        default:
          return p.mv > 0 && p.current != SessionSeries.UNKNOWN
              ? p.mv * (double) p.current / 1e9 : Double.NaN;
      }
    }

    String display(double value) {
      if (Double.isNaN(value)) return "—";
      return String.format(Locale.ROOT, format, value) + (this == LEVEL ? "" : " ") + unit;
    }
  }

  static final class Row {
    final SessionSeries.Sample point;
    final int policy;
    final String label;

    Row(SessionSeries.Sample point, int policy, String label) {
      this.point = point;
      this.policy = policy;
      this.label = label;
    }
  }

  static final class Range {
    int count, peakIndex = -1;
    double low = Double.NaN, high = Double.NaN;

    void add(double value, int index) {
      if (Double.isNaN(value)) return;
      low = count == 0 ? value : Math.min(low, value);
      if (count == 0 || value >= high) {
        high = value;
        peakIndex = index;
      }
      count++;
    }
  }

  static final class Trial {
    final SessionSeries.Sample first;
    final String label;
    SessionSeries.Sample last;
    final AccessoryTrial data = new AccessoryTrial();

    Trial(Row start) {
      first = last = start.point;
      label = start.label;
    }
  }

  /** The same common-duration weighting as AccessoryTrial.compare, with numeric results for both locales. */
  static final class Comparison {
    long duration;
    int bins;
    double firstMa = Double.NaN, secondMa = Double.NaN;

    Comparison(Trial first, Trial second) {
      if (first == second) return;
      double one = 0, two = 0;
      for (Map.Entry<Integer, AccessoryTrial.Bin> entry : first.data.bins.entrySet()) {
        AccessoryTrial.Bin a = entry.getValue(), b = second.data.bins.get(entry.getKey());
        if (b == null) continue;
        long weight = Math.min(a.duration, b.duration);
        duration += weight;
        one += weight * (a.currentTime / a.duration);
        two += weight * (b.currentTime / b.duration);
        bins++;
      }
      if (duration >= 180000) {
        firstMa = one / duration;
        secondMa = two / duration;
      }
    }
  }

  final List<Row> rows;
  final boolean clipped;
  final List<Trial> trials = new ArrayList<>();
  final SessionStats overall = new SessionStats(), charging = new SessionStats(), unplugged = new SessionStats();
  private final Range[] ranges = new Range[Metric.values().length];
  long start = Long.MAX_VALUE, end = Long.MIN_VALUE;
  long warmTime, temperatureTime, connectedTime;
  int breaks, clockChanges;
  int suggestedA, suggestedB = 1;

  TrendHistory(List<Row> rows, boolean clipped) {
    this.rows = Collections.unmodifiableList(rows);
    this.clipped = clipped;
    Metric[] metrics = Metric.values();
    for (Metric metric : metrics) ranges[metric.ordinal()] = new Range();
    Row previous = null;
    Trial trial = null;
    for (int index = 0; index < rows.size(); index++) {
      Row row = rows.get(index);
      SessionSeries.Sample p = row.point;
      start = Math.min(start, p.time);
      end = Math.max(end, p.time);
      for (Metric metric : metrics) range(metric).add(metric.value(p), index);
      boolean continuous = previous != null && follows(previous.point, p);
      if (!continuous) {
        if (previous != null) {
          breaks++;
          if (p.time <= previous.point.time) clockChanges++;
        }
        trial = p.plug > 0 ? new Trial(row) : null;
      } else {
        SessionSeries.Sample a = previous.point;
        long dt = p.time - a.time;
        overall.interval(a, p);
        if (a.temp != SessionSeries.UNKNOWN && p.temp != SessionSeries.UNKNOWN) {
          temperatureTime += dt;
          if (Math.min(a.temp, p.temp) >= REFERENCE_C * 10) warmTime += dt;
        }
        if (p.plug == 0) unplugged.interval(a, p);
        if (trial != null) {
          connectedTime += dt;
          if (a.status == 2 && p.status == 2) charging.interval(a, p);
          if (trial.first == trial.last) {
            if (trials.size() == MAX_TRIALS) trials.remove(0);
            trials.add(trial);
          }
          trial.last = p;
          trial.data.interval(a, p, previous.policy == 1 && row.policy == 1);
        }
      }
      previous = row;
    }
    Collections.reverse(trials);
    // Preselect by support only, independently of which session was faster.
    long longestOverlap = 0;
    for (int a = 0; a < trials.size(); a++) {
      for (int b = a + 1; b < trials.size(); b++) {
        long overlap = new Comparison(trials.get(a), trials.get(b)).duration;
        if (overlap > longestOverlap) {
          longestOverlap = overlap;
          suggestedA = a;
          suggestedB = b;
        }
      }
    }
  }

  static boolean follows(SessionSeries.Sample a, SessionSeries.Sample b) {
    return b.segment != Long.MIN_VALUE && b.plug >= 0 && b.follows(a);
  }

  Range range(Metric metric) { return ranges[metric.ordinal()]; }

  SessionSeries.Sample point(int index) { return rows.get(index).point; }

  int nearest(long time) {
    if (clockChanges == 0 && !rows.isEmpty()) {
      int low = 0, high = rows.size() - 1;
      while (low < high) {
        int mid = (low + high) >>> 1;
        if (point(mid).time < time) low = mid + 1;
        else high = mid;
      }
      if (low == 0 || time >= point(low).time) return low;
      return time - point(low - 1).time < point(low).time - time ? low - 1 : low;
    }
    // A clock change can place the same wall time in more than one trace.
    // In that case preserve recording order and prefer the latest equal match.
    int nearest = 0;
    for (int i = 1; i < rows.size(); i++) {
      if (Math.abs(point(i).time - time) <= Math.abs(point(nearest).time - time)) nearest = i;
    }
    return nearest;
  }

  interface PlotSink {
    void vertex(int index, boolean startsLine);
  }

  /** Keep the first, lowest, highest and last sample of every horizontal pixel
   * in recording order. Never join across missing readings, gaps or a source change.
   * Analysis, CSV and marker lookup always use the original rows.
   */
  void plot(Metric metric, int columns, PlotSink out) {
    int first = -1, min = -1, max = -1, column = -1;
    boolean startsLine = true;
    double minimum = 0, maximum = 0;
    double scale = Math.max(1, columns) / (double) Math.max(1L, end - start);
    for (int i = 0; i < rows.size(); i++) {
      SessionSeries.Sample sample = point(i);
      double value = metric.value(sample);
      boolean valid = !Double.isNaN(value);
      int x = (int) ((sample.time - start) * scale);
      boolean cut = !valid || (first >= 0 && !follows(point(i - 1), sample));
      if (first >= 0 && (cut || x != column)) {
        emit(out, startsLine, first, min, max, i - 1);
        startsLine = cut;
        first = -1;
      }
      if (!valid) continue;
      if (first < 0) {
        first = min = max = i;
        minimum = maximum = value;
        column = x;
      } else if (value < minimum) {
        minimum = value; min = i;
      } else if (value > maximum) {
        maximum = value; max = i;
      }
    }
    if (first >= 0) emit(out, startsLine, first, min, max, rows.size() - 1);
  }

  private static void emit(PlotSink out, boolean starts, int first, int a, int b, int last) {
    out.vertex(first, starts);
    int earlier = Math.min(a, b), later = Math.max(a, b);
    if (earlier > first && earlier < last) out.vertex(earlier, false);
    if (later > first && later < last && later != earlier) out.vertex(later, false);
    if (last != first) out.vertex(last, false);
  }

  void writeCsv(Writer out) throws IOException {
    out.write("unix_millis,sampling_segment,battery_percent,temperature_deci_c,battery_mV,"
        + "battery_current_uA,android_plugged,android_status,remaining_charge_uAh,"
        + "android_interactive,policy_allow,estimated_battery_W\n");
    for (Row row : rows) {
      SessionSeries.Sample p = row.point;
      out.write(Long.toString(p.time));
      out.write(',');
      if (p.segment != Long.MIN_VALUE) out.write(Long.toString(p.segment));
      for (int value : new int[]{p.percent, p.temp, p.mv, p.current, p.plug, p.status,
          p.charge, p.interactive, row.policy}) {
        out.write(',');
        if (value != SessionSeries.UNKNOWN) out.write(Integer.toString(value));
      }
      out.write(',');
      double power = Metric.POWER.value(p);
      if (!Double.isNaN(power)) out.write(Double.toString(power));
      out.write('\n');
    }
  }
}
