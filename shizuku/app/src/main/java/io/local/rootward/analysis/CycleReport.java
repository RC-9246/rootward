package io.local.rootward.analysis;

import java.text.DateFormat;
import java.util.Date;
import java.util.LinkedHashSet;

/** Interprets only chronological observations. A sampling break starts a new evidence chain. */
public final class CycleReport {
  public static String describe(String rows, String supplyName) {
    String upper = "", unplug = "", replug = "", confirm = "", lower = "", resumed = "";
    String last = "", problem = "";
    long previousTime = 0, replugTime = 0;
    int previousPower = -1, previousLevel = -1, low = -1, high = -1, gaps = 0, count = 0;
    boolean reconnected = false;
    LinkedHashSet<String> overrides = new LinkedHashSet<>();
    for (String line : rows.split("\n")) {
      String[] v = line.trim().split(" +");
      if (v.length != 9) continue;
      try {
        long time = Long.parseLong(v[0]);
        int level = integer(v[1]), power = integer(v[2]), lo = integer(v[6]), hi = integer(v[7]);
        boolean restart =
            "gap".equals(v[8])
                || time < previousTime
                || time - previousTime > 610
                || lo != low
                || hi != high;
        if (restart) {
          if (count > 0) gaps++;
          upper = unplug = replug = confirm = lower = resumed = problem = "";
          reconnected = false;
          previousPower = previousLevel = -1;
          overrides.clear();
        }
        previousTime = time;
        low = lo;
        high = hi;
        String phase = v[5];
        boolean paused = v[3].equals("Idle") || v[3].equals("Full") || v[3].equals("Discharging");
        String state =
            paused
                ? v[3].equals("Discharging") ? "放电" : "未充电"
                : v[3].equals("Charging") ? "充电中" : "电池状态缺测";
        String amps;
        try {
          amps = " · " + Math.round(Integer.parseInt(v[4]) / 1000d) + " mA";
        } catch (NumberFormatException e) {
          amps = " · 电流缺测";
        }
        last =
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
                    .format(new Date(time * 1000))
                + " · "
                + (level < 0 ? "电量缺测" : level + "%")
                + " · "
                + supplyName
                + (power == 1 ? "接入" : power == 0 ? "断开" : "缺测")
                + " · "
                + state
                + amps;
        count++;
        if (!phase.equals("fill") && !phase.equals("wait")) {
          overrides.add(phase.equals("cold") ? "温度或健康保护" : "临时授权或预约");
          previousLevel = level;
          previousPower = power;
          continue;
        }
        if (upper.isEmpty() && level >= hi && power == 1 && phase.equals("wait") && paused)
          upper = last;
        if (!upper.isEmpty() && level > lo && level <= hi && phase.equals("wait")) {
          if (previousPower == 1 && power == 0 && unplug.isEmpty()) unplug = last;
          if (!unplug.isEmpty() && previousPower == 0 && power == 1 && level < hi) {
            if (replug.isEmpty()) replug = last;
            reconnected = true;
            replugTime = time;
          }
          if (power != 1) reconnected = false;
          if (reconnected && time - replugTime >= 60 && paused && confirm.isEmpty()) confirm = last;
          if (power == 1 && level < hi && v[3].equals("Charging")) problem = last;
        }
        if (!upper.isEmpty()
            && level >= 0
            && level <= lo
            && phase.equals("fill")
            && previousLevel > lo
            && lower.isEmpty()) lower = last;
        if (!upper.isEmpty() && level < hi && level > lo && phase.equals("fill") && lower.isEmpty())
          problem = last + " · 回落阶段已提前结束";
        if (!lower.isEmpty() && power == 1 && v[3].equals("Charging") && phase.equals("fill"))
          resumed = last;
        previousPower = power;
        previousLevel = level;
        if (!resumed.isEmpty()) break;
      } catch (NumberFormatException ignored) {
        previousPower = previousLevel = -1;
      }
    }
    if (count == 0) return "尚无采样。开始记录后，请按日常方式使用手机。";
    boolean full =
        !upper.isEmpty()
            && !unplug.isEmpty()
            && !replug.isEmpty()
            && !confirm.isEmpty()
            && !resumed.isEmpty()
            && overrides.isEmpty()
            && problem.isEmpty();
    String title = !problem.isEmpty() ? "观察到与等待回落不一致的状态，请核对" : full ? "已观测到一次完整跨插拔巡航" : "本轮证据尚未齐全";
    return title
        + "（"
        + low
        + "%–"
        + high
        + "%）"
        + entry("上限停充", upper)
        + entry("回落中断线", unplug)
        + entry("区间内重接", replug)
        + entry("重接至少一分钟后的停充读数", confirm)
        + entry("首次回到恢复线并放行", lower)
        + entry("到线后已接电并实际充电", resumed)
        + (problem.isEmpty() ? "" : entry("不一致读数", problem))
        + (overrides.isEmpty() ? "" : "\n介入记录：" + overrides)
        + (gaps == 0 ? "" : "\n观察中断或配置切换 " + gaps + " 次，已从中断后重新核对。")
        + entry("最近一次用于判定的样本", last)
        + "\n电流为设备上报的带符号电池端读数。两次采样之间的瞬态无法复原。";
  }

  private static int integer(String value) {
    return "-".equals(value) ? -1 : Integer.parseInt(value);
  }

  private static String entry(String what, String value) {
    return "\n" + what + "　" + (value.isEmpty() ? "尚未观测" : value);
  }

  private CycleReport() {}
}
