package io.local.rootward.shizuku;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Aggregates observed intervals. A power connection contributes at most one capacity estimate. */
final class BatteryAnalysis {
  private static final long MIN_RUN_MS = 5 * 60000L;
  private static final int MIN_SPAN = 20;

  static final class Discharge {
    long time, netDrop;

    void add(long dt, int drop) {
      time += dt;
      netDrop += drop;
    }

    String describe() {
      if (time == 0) return "无连续样本";
      String duration = UsageWindow.duration(time);
      String rate =
          time >= 30 * 60000L && netDrop >= 2
              ? String.format(Locale.CHINA, "，%.1f 个百分点/小时", netDrop * 3600000.0 / time)
              : "";
      return duration
          + "，净变化 "
          + (netDrop > 0 ? "−" : netDrop < 0 ? "+" : "")
          + Math.abs(netDrop)
          + " 个百分点"
          + rate;
    }
  }

  static final class Estimate {
    final int span;
    final double mah;
    final long start, end;

    Estimate(int span, double mah, long start, long end) {
      this.span = span;
      this.mah = mah;
      this.start = start;
      this.end = end;
    }
  }

  /** Fit a line to check that the two endpoint counters describe a sufficiently regular charge. */
  static final class Run {
    final long start;
    final int firstPct, firstUah;
    long end;
    int lastPct, lastUah, n, rises;
    double sumX, sumY, xx, xy, yy;
    boolean copiedLevel, unstable;
    private long largestCounterStep;
    private int stepPoints;

    Run(long time, int pct, int uah) {
      start = time;
      firstPct = lastPct = pct;
      firstUah = lastUah = uah;
    }

    void sample(long time, int pct, int uah) {
      if (pct > lastPct) rises++;
      long delta = uah - (long) lastUah;
      if (delta > largestCounterStep || (delta == largestCounterStep && pct - lastPct < stepPoints)) {
        largestCounterStep = delta;
        stepPoints = pct - lastPct;
      }
      double x = pct - firstPct, y = (uah - (long) firstUah) / 1000.0;
      n++;
      sumX += x;
      sumY += y;
      xx += x * x;
      xy += x * y;
      yy += y * y;
      end = time;
      lastPct = pct;
      lastUah = uah;
    }

    Estimate estimate() {
      copiedLevel = false;
      unstable = false;
      int span = lastPct - firstPct;
      if (span < MIN_SPAN || n < 6 || rises < 5 || end - start < MIN_RUN_MS) return null;
      double xVar = xx - sumX * sumX / n,
          yVar = yy - sumY * sumY / n,
          covariance = xy - sumX * sumY / n;
      if (xVar <= 0 || yVar <= 0 || covariance <= 0) return null;
      double explained = covariance * covariance / xVar;
      double mah = (lastUah - (long) firstUah) / (10.0 * span);
      // Reject noisy resets, gross unit mismatches, and counters indistinguishable from
      // a linear copy of the integer percentage. Neither a design table nor a single current is
      // used.
      if (explained / yVar < .95 || mah < 100 || mah > 100000) return null;
      // R² can be excellent even if just the first or last counter sample jumps.
      // Compare the two endpoints and the largest one-sample gain with the trend,
      // allowing 2.5 percentage points for integer rounding and sensor asynchrony.
      double slope = covariance / xVar; // mAh per percentage point
      double intercept = (sumY - slope * sumX) / n;
      double tolerance = 2.5 * slope;
      unstable = Math.abs(intercept) > tolerance
          || Math.abs((lastUah - (long) firstUah) / 1000d - (intercept + slope * span)) > tolerance
          || largestCounterStep / 1000d - slope * stepPoints > tolerance;
      if (unstable) return null;
      copiedLevel = Math.sqrt(Math.max(0, yVar - explained) / n) < mah * .0001;
      if (copiedLevel) return null;
      return new Estimate(span, mah, start, end);
    }
  }

  private static final long WEEK = 7L * 86400000;
  private final long now;
  final ThresholdPace pace = new ThresholdPace();
  final Discharge currentWeek = new Discharge(), previousWeek = new Discharge();

  BatteryAnalysis(long now) {
    this.now = now;
  }

  final Discharge unplugged = new Discharge(),
      interactive = new Discharge(),
      inactive = new Discharge();
  private final List<Estimate> candidates = new ArrayList<>();
  // A service restart, power-source change or data gap can split a single physical charge.
  // For the interval, count one observation until Android actually reports disconnection.
  private final List<Estimate> separateCharges = new ArrayList<>();
  private boolean unpluggedSinceEstimate = true;
  private Run run;
  private Estimate best;
  private int copiedRuns, unstableRuns;
  private boolean powered;
  int samples, poweredSegments, counterSamples;
  private long previousTime = -1, previousSession;
  private int previousPct, previousPlug, previousInteractive;

  void add(long time, long session, int pct, int uah, int plug, int status, int screen) {
    if (time >= now - ThresholdPace.WINDOW) pace.add(time, session, pct, plug, status);
    boolean continuous =
        previousTime >= 0
            && session == previousSession
            && time > previousTime
            && time - previousTime <= UsageWindow.MAX_GAP;
    if (!continuous || plug != previousPlug) closeConnection();
    if (plug == 0) unpluggedSinceEstimate = true;
    boolean knownPct = pct >= 0 && pct <= 100;
    if (continuous
        && plug == 0
        && previousPlug == 0
        && knownPct
        && previousPct >= 0
        && previousPct <= 100
        && Math.abs(pct - previousPct) <= 5) {
      int drop = previousPct - pct;
      long dt = time - previousTime;
      unplugged.add(dt, drop);
      if (previousTime >= now - WEEK) currentWeek.add(dt, drop);
      else if (previousTime >= now - 2 * WEEK && time <= now - WEEK) previousWeek.add(dt, drop);
      if (previousInteractive == 1) interactive.add(dt, drop);
      if (previousInteractive == 0) inactive.add(dt, drop);
    }
    samples++;
    if (uah > 0) counterSamples++;
    if (plug > 0) {
      powered = true;
      boolean valid = status == 2 && pct >= 5 && pct <= 95 && uah > 0;
      if (!valid || (run != null && (pct < run.lastPct || uah < run.lastUah))) closeRun();
      if (valid) {
        if (run == null) run = new Run(time, pct, uah);
        run.sample(time, pct, uah);
      }
    }
    previousTime = time;
    previousSession = session;
    previousPct = pct;
    previousPlug = plug;
    previousInteractive = screen;
  }

  private void closeRun() {
    if (run == null) return;
    Estimate next = run.estimate();
    if (run.copiedLevel) copiedRuns++;
    if (run.unstable) unstableRuns++;
    if (next != null && (best == null || next.span > best.span)) best = next;
    run = null;
  }

  void closeConnection() {
    closeRun();
    if (powered) poweredSegments++;
    if (best != null) {
      candidates.add(best);
      if (unpluggedSinceEstimate) separateCharges.add(best);
      else {
        int last = separateCharges.size() - 1;
        if (best.span > separateCharges.get(last).span) separateCharges.set(last, best);
      }
      unpluggedSinceEstimate = false;
    }
    powered = false;
    best = null;
  }

  static double median(List<Double> sorted) {
    int n = sorted.size();
    return (sorted.get((n - 1) / 2) + sorted.get(n / 2)) / 2;
  }

  String describe() {
    StringBuilder out =
        new StringBuilder("近 30 天 · ")
            .append(samples)
            .append(" 个样本")
            .append("\n\n离电用量\n全部离电　")
            .append(unplugged.describe())
            .append("\n设备可交互　")
            .append(interactive.describe())
            .append("\n设备非交互　")
            .append(inactive.describe())
            .append("\n最近 7 天　")
            .append(currentWeek.describe())
            .append("\n此前 7 天　")
            .append(previousWeek.describe())
            .append("\n\n容量估算\n")
            .append(capacityDescription());
    return out.toString();
  }

  String capacityDescription() {
    return evidence().describe(false);
  }

  Evidence evidence() {
    return new Evidence(this);
  }

  /**
   * One-based lower endpoint for a two-sided 95% sign-test interval for the median.
   * For X ~ Binomial(n, 1/2) choose the greatest k with P(k <= X <= n-k) >= 0.95.
   * Scale by the modal mass, then recurse outwards. Unlike starting from 2^-n this
   * also works when the individual tail probabilities would underflow.
   */
  static int medianRank(int n) {
    if (n < 6) return 0;
    int middle = n / 2;
    double center = n % 2 == 0 ? 1 : 2;
    double total = center, mass = 1;
    for (int i = middle; i > 0; i--) {
      mass *= i / (double) (n - i + 1);
      total += 2 * mass;
    }
    double covered = center;
    mass = 1;
    int rank = middle;
    while (covered < .95 * total && rank > 0) {
      mass *= rank / (double) (n - rank + 1);
      covered += 2 * mass;
      rank--;
    }
    return rank;
  }

  /** Immutable snapshot for the readout, plot and detailed evidence. */
  static final class Evidence {
    final List<Estimate> runs;
    final int samples, counters, segments, separate, retained, minSpan, maxSpan, copiedRuns, unstableRuns;
    final long first, last;
    final double center, estimate, minimum, maximum, low, high;

    Evidence(BatteryAnalysis report) {
      samples = report.samples;
      counters = report.counterSamples;
      copiedRuns = report.copiedRuns;
      unstableRuns = report.unstableRuns;
      segments = report.poweredSegments;
      runs = Collections.unmodifiableList(new ArrayList<>(report.candidates));
      List<Double> values = new ArrayList<>();
      long earliest = Long.MAX_VALUE, latest = Long.MIN_VALUE;
      for (Estimate run : runs) {
        values.add(run.mah);
        earliest = Math.min(run.start, earliest);
        latest = Math.max(run.end, latest);
      }
      first = runs.isEmpty() ? -1 : earliest;
      last = runs.isEmpty() ? -1 : latest;
      Collections.sort(values);
      center = values.isEmpty() ? Double.NaN : median(values);
      int shortest = 100, longest = 0;
      values.clear();
      for (Estimate run : runs) {
        if (!agrees(run)) continue;
        values.add(run.mah);
        shortest = Math.min(shortest, run.span);
        longest = Math.max(longest, run.span);
      }
      minSpan = shortest;
      maxSpan = longest;
      retained = values.size();
      if (retained >= 3 && retained * 3 >= runs.size() * 2) {
        Collections.sort(values);
        estimate = median(values);
        minimum = values.get(0);
        maximum = values.get(retained - 1);
      } else {
        estimate = minimum = maximum = Double.NaN;
      }

      // Keep all separately observed, quality-qualified charges for the sign test.
      // Trimming them around the fitted median first would narrow the interval.
      separate = report.separateCharges.size();
      int rank = medianRank(separate);
      if (rank > 0 && available()) {
        values.clear();
        for (Estimate run : report.separateCharges) values.add(run.mah);
        Collections.sort(values);
        low = values.get(rank - 1);
        high = values.get(separate - rank);
      } else {
        low = high = Double.NaN;
      }
    }

    boolean agrees(Estimate run) {
      return Math.abs(run.mah - center) <= .15 * center;
    }

    boolean available() { return !Double.isNaN(estimate); }

    boolean hasInterval() { return !Double.isNaN(low); }

    String interval(boolean english) {
      if (!available()) return "";
      if (!hasInterval()) {
        return english ? "95% interval needs 6 separate charges · " + separate + " seen"
            : "95% 置信区间需 6 次独立接电，已观测到 " + separate + " 次。";
      }
      // Round outwards to avoid artificially shortening the reported interval.
      long lower = (long) Math.floor(low), upper = (long) Math.ceil(high);
      String bounds = lower + "–" + upper + " mAh";
      if (lower == upper) {
        return english ? "95% median interval · both bounds " + lower + " mAh. Meter precision limits this result."
            : "中位数 95% 置信区间两端均为 " + lower + " mAh，仍受计量精度限制。";
      }
      return (english ? "95% median confidence interval · " : "中位数 95% 置信区间　") + bounds;
    }

    String describe(boolean english) {
      StringBuilder text = new StringBuilder();
      if (english) text.append(runs.size()).append(" of ").append(segments)
          .append(" powered segments passed quality checks.");
      else text.append("观察到 ").append(segments).append(" 段接电，").append(runs.size())
          .append(" 段通过单段质量筛查。");
      if (unstableRuns != 0) text.append(english ? "\nCounter jumps excluded · " : "\n因电荷计数跳变剔除的片段数　")
          .append(unstableRuns);
      if (counters == 0) return text.append(english
          ? "\nNo usable charge-counter readings." : "\n记录尚无有效的剩余电荷计数。").toString();
      if (runs.size() < 3) return text.append(english
          ? "\nAt least 3 qualifying charges are needed." : "\n至少需要 3 段符合条件的充电，目前样本不足。").toString();
      if (english) text.append("\nConsistency check · ").append(retained).append(" kept, ")
          .append(runs.size() - retained).append(" excluded.");
      else text.append("\n一致性筛查保留 ").append(retained).append(" 段，剔除 ")
          .append(runs.size() - retained).append(" 段。");
      if (!available()) return text.append(english
          ? " Readings vary too widely for an estimate." : " 各段差异较大，暂缓估算。").toString();
      text.append(english ? "\nCounter estimate ≈ " : "\n按系统计数折算约 ")
          .append(Math.round(estimate)).append(" mAh")
          .append(english ? "\nRetained range " : "\n纳入样本范围 ")
          .append(Math.round(minimum)).append("–").append(Math.round(maximum))
          .append(english ? " mAh · level gain " : " mAh，单段跨度 ")
          .append(minSpan).append("–").append(maxSpan)
          .append(english ? " percentage points." : " 个百分点。")
          .append("\n").append(interval(english));
      if (hasInterval()) text.append(english
          ? " Based on all " + separate + " separate qualifying charges before outlier removal."
          : " 依据剔除离群值前的 " + separate + " 次独立合格接电。");
      return text.append(english
          ? "\nCompare trends on this phone only. Dual-cell reporting varies by model."
          : "\n双电芯沿用手机上报口径。此值用于跟踪同一设备，不能换算为寿命或健康度。").toString();
    }
  }
}
