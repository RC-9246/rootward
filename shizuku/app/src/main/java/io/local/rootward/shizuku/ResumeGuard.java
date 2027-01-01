package io.local.rootward.shizuku;

import io.local.rootward.analysis.TemperatureReading;

/** Common decision for reminders and any request that could restart charging. */
enum ResumeGuard {
  READY("条件满足", "Ready", "", ""),
  FAULT("健康保护", "Battery fault",
      "等待系统报告电池健康正常。", "Wait for Android to report good battery health."),
  HOT("高温保护", "Heat guard",
      "等待电池温度降至高温线以下 2 °C。", "Wait until the battery cools to 2 °C below the heat limit."),
  COLD("低温保护", "Cold guard",
      "等待电池温度达到回温线。", "Wait for the battery to reach the warm-up threshold."),
  NO_TEMPERATURE("温度缺测", "No temperature",
      "等待有效的电池温度读数。", "Waiting for a valid battery temperature."),
  NO_LEVEL("电量缺测", "No level",
      "等待有效的电量读数。", "Waiting for a valid battery level."),
  CONFIGURATION("温控冲突或电量设置异常", "Limit conflict",
      "请核对电量上下限、低温暂停线、回温线和高温上限。", "Check the battery, cold, recovery and heat limits before resuming."),
  UNKNOWN_HEALTH("健康未知", "Health unknown",
      "等待系统提供电池健康状态。", "Waiting for Android to report battery health.");

  private final String labelZh, labelEn, detailZh, detailEn;

  ResumeGuard(String labelZh, String labelEn, String detailZh, String detailEn) {
    this.labelZh = labelZh;
    this.labelEn = labelEn;
    this.detailZh = detailZh;
    this.detailEn = detailEn;
  }

  static ResumeGuard evaluate(int level, int temperature, boolean healthy, boolean fault,
      boolean cold, boolean wasHot, int heatLimit) {
    if (fault) return FAULT;
    if (HardwareCruise.hot(wasHot, temperature, heatLimit)) return HOT;
    if (cold) return COLD;
    if (level < 0 || level > 100) return NO_LEVEL;
    if (!TemperatureReading.valid(temperature)) return NO_TEMPERATURE;
    return healthy ? READY : UNKNOWN_HEALTH;
  }

  boolean allowed() { return this == READY; }

  ResumeGuard withConfiguration(boolean compatible) {
    return !compatible && allowed() ? CONFIGURATION : this;
  }

  // The explicit driver action hands control back to Android, including on devices
  // that never report health or have conflicting app limits. A known fault stays
  // latched until Android reports GOOD.
  boolean canReleaseToSystem() { return allowed() || this == UNKNOWN_HEALTH || this == CONFIGURATION; }

  boolean mustPause() { return this == FAULT || this == HOT || this == COLD; }

  String request(boolean waiting) {
    if (waiting || mustPause()) return "pause";
    return allowed() ? "allow" : "unknown";
  }

  String stopRequest() { return allowed() ? "stop" : "stop_during_fault"; }

  String label(boolean english) { return english ? labelEn : labelZh; }
  String message(boolean english) { return english ? detailEn : detailZh; }
}
