package io.local.rootward.shizuku;

import io.local.rootward.analysis.TemperatureReading;

/** Selects a fixed driver operation for one observation. Cable state is deliberately absent. */
final class HardwareCruise {
  static final int NONE = -1;

  enum Hold {
    NONE,
    OWNED,
    UNCERTAIN;

    Hold reconcile(int observed, boolean sameBoot) {
      if (observed == ChargeBehaviour.AUTO || observed == ChargeBehaviour.EXTERNAL) return NONE;
      if (this == OWNED && !sameBoot) return UNCERTAIN;
      return this;
    }
  }

  static boolean hot(boolean previous, int temperature, int limit) {
    if (!TemperatureReading.valid(temperature)) return previous;
    if (temperature >= limit * 10) return true;
    if (temperature <= (limit - 2) * 10) return false;
    return previous;
  }

  static int operation(
      boolean enabled,
      int observed,
      Hold hold,
      int phase,
      int level,
      int temperature,
      boolean hot) {
    if (hold == Hold.UNCERTAIN
        || (observed != ChargeBehaviour.AUTO && observed != ChargeBehaviour.INHIBITED)) return NONE;
    if (enabled && (hot || phase == ChargePhase.WAIT))
      return observed == ChargeBehaviour.AUTO ? ChargeBehaviour.ACQUIRE : NONE;
    if (enabled && phase != ChargePhase.FILL && phase != ChargePhase.MANUAL) return NONE;
    if (hot || level < 0 || level > 100 || !TemperatureReading.valid(temperature)) return NONE;
    return hold == Hold.OWNED && observed == ChargeBehaviour.INHIBITED
        ? ChargeBehaviour.RESUME
        : NONE;
  }
}
