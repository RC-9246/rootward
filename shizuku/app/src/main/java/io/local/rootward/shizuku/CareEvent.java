package io.local.rootward.shizuku;

import java.util.Locale;

/** Stable keys describe transitions; changing measurements only annotate a transition. */
final class CareEvent {
  final String key, text;

  CareEvent(String key, String text) {
    this.key = key;
    this.text = text;
  }

  static CareEvent policy(
      String request,
      int phase,
      int level,
      int temp,
      int lo,
      int hi,
      int heat,
      boolean hot,
      boolean fault,
      long appointment) {
    String decision =
        "allow".equals(request) ? "允许补电" : "pause".equals(request) ? "暂停补电" : "读数不足，等待确认";
    String cycle =
        appointment > 0
            ? "预约补电窗口"
            : phase == ChargePhase.MANUAL
                ? "手动提前一轮"
                : phase == ChargePhase.WAIT ? "等待自然回落" : "常规补至上限";
    String description =
        decision
            + " · "
            + cycle
            + (hot ? " · 高温保护" : "")
            + (fault ? " · 系统电池健康异常保护" : "")
            + "。设定 "
            + lo
            + "–"
            + hi
            + "%，高温阈值 "
            + heat
            + "°C。";
    // Keep the identity of a specific scheduled window, including across process restarts.
    String key = description + "|" + appointment;
    return new CareEvent(key, description + readings(level, temp));
  }

  static String readings(int level, int temp) {
    String pct = level >= 0 && level <= 100 ? level + "%" : "未知";
    String thermal =
        temp == Integer.MIN_VALUE ? "未知" : String.format(Locale.CHINA, "%.1f°C", temp / 10.0);
    return " 观测电量 " + pct + "，温度 " + thermal + "。";
  }
}
