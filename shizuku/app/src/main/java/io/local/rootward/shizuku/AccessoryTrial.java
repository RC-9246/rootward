package io.local.rootward.shizuku;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Match intervals by charge level (5-point buckets) and battery temperature (2°C buckets). Both
 * endpoints must be charging, noninteractive and allowed by policy.
 */
final class AccessoryTrial {
  final Map<Integer, Bin> bins = new HashMap<>();
  int briefReconnects, rejected;
  private long disconnected = -1, lastTime = -1;
  private boolean lastAllowed;
  private int lastPlug = -1;

  void powerEvent(long time, int plug, boolean allowed) {
    if (time <= lastTime || time - lastTime > UsageWindow.MAX_GAP || !allowed || !lastAllowed)
      disconnected = -1;
    else if (lastPlug > 0 && plug == 0) disconnected = time;
    else if (lastPlug == 0 && plug > 0 && disconnected >= 0) {
      if (time - disconnected <= 120000) briefReconnects++;
      disconnected = -1;
    }
    if (plug < 0) disconnected = -1;
    lastTime = time;
    lastPlug = plug;
    lastAllowed = allowed;
  }

  static final class Bin {
    long duration;
    double currentTime;
  }

  void interval(SessionSeries.Sample a, SessionSeries.Sample b, boolean allowed) {
    if (!b.follows(a)
        || !allowed
        || a.plug <= 0
        || a.status != 2
        || b.status != 2
        || a.interactive != 0
        || b.interactive != 0
        || a.temp < -400
        || b.temp < -400
        || a.temp > 800
        || b.temp > 800
        || a.percent < 0
        || b.percent < a.percent
        || b.percent - a.percent > 2
        || a.percent / 5 != b.percent / 5
        || (a.temp + 400) / 20 != (b.temp + 400) / 20
        || a.current <= 0
        || b.current <= 0) {
      rejected++;
      return;
    }
    int key = a.percent / 5 * 100 + (a.temp + 400) / 20;
    Bin bin = bins.get(key);
    if (bin == null) {
      bin = new Bin();
      bins.put(key, bin);
    }
    long dt = b.time - a.time;
    bin.duration += dt;
    bin.currentTime += ((double) a.current + b.current) / 2000 * dt;
  }

  String compare(AccessoryTrial other, String first, String second) {
    long weight = 0;
    double one = 0, two = 0;
    TreeSet<Integer> levels = new TreeSet<>();
    for (Map.Entry<Integer, Bin> e : bins.entrySet()) {
      Bin a = e.getValue(), b = other.bins.get(e.getKey());
      if (b == null) continue;
      long dt = Math.min(a.duration, b.duration);
      weight += dt;
      one += dt * (a.currentTime / a.duration);
      two += dt * (b.currentTime / b.duration);
      levels.add((e.getKey() / 100) * 5);
    }
    String counts =
        "\n两段分别排除了 "
            + rejected
            + "、"
            + other.rejected
            + " 个缺测或条件不符的间隔。"
            + "\n各段及其前后 2 分钟内，记录到 "
            + briefReconnects
            + "、"
            + other.briefReconnects
            + " 次短时断电后再接入（仅计策略允许、连续采样且 2 分钟内恢复的事件）。";
    if (weight < 180000) return "相同条件的有效观测少于 3 分钟，暂不能比较。需要在记录开启后各采集一段息屏充电。" + counts;
    return String.format(
            Locale.CHINA,
            "%s　约 %.0f mA\n%s　约 %.0f mA\n\n可比时长 %.1f 分钟，匹配的 5%% 电量档起点 %s。"
                + "\n数值为电池端净充电电流。按相同电量档和 2°C 温度档等权时长比较，同一现象可用替换线材再测。",
            first,
            one / weight,
            second,
            two / weight,
            weight / 60000d,
            levels)
        + counts;
  }
}
