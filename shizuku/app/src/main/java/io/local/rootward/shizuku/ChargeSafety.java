package io.local.rootward.shizuku;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.BatteryManager;

/** Recheck live inputs after asynchronous work. A previous allow is never a standing order. */
final class ChargeSafety {
  private ChargeSafety() {}
  private static final String REACHED = "upperSeenBetweenSamples";

  static ResumeGuard check(SharedPreferences p, Reading reading) {
    int temperature = reading == null ? Integer.MIN_VALUE : reading.temp;
    int heat = p.getInt("heat", 40);
    int lo = p.getInt("low", 50), hi = p.getInt("high", 75);
    boolean valid = 0 <= lo && lo < hi && hi <= 100 && heat >= 20 && heat <= 65;
    return ResumeGuard.evaluate(
        reading == null ? -1 : reading.level, temperature,
        reading != null && reading.health == BatteryManager.BATTERY_HEALTH_GOOD,
        reading == null ? p.getBoolean(Reading.HEALTH_HOLD, false) : reading.healthHold(p),
        ClimatePlan.cold(p, temperature), p.getBoolean("thermal", false), heat)
        .withConfiguration(valid && ClimatePlan.compatible(p, heat));
  }

  // An enabled preference does not imply a running service. A manual attempt may
  // also see a new fault before the next tick. Latch it immediately, but leave
  // clearing to the service while it is actively monitoring.
  static synchronized ResumeGuard checkForAction(SharedPreferences p, Reading reading) {
    ResumeGuard guard = check(p, reading);
    if (reading == null) return guard;
    boolean monitoring = WatchService.running && p.getBoolean("watch", false);
    boolean wasHot = p.getBoolean("thermal", false);
    boolean hot = HardwareCruise.hot(wasHot, reading.temp, p.getInt("heat", 40));
    boolean cold = ClimatePlan.cold(p, reading.temp);
    boolean fault = reading.healthHold(p);
    boolean writeHot = hot != wasHot && (hot || !monitoring);
    boolean writeCold = cold != p.getBoolean("coldHeld", false) && (cold || !monitoring);
    boolean writeFault = fault != p.getBoolean(Reading.HEALTH_HOLD, false) && (fault || !monitoring);
    // A short-lived upper-limit sample may be observed only while rechecking
    // an asynchronous request. Do not let the subsequent bounce clear the hold.
    int hi = p.getInt("high", 75);
    boolean reached = monitoring && reading.level >= hi && hi > 0
        && p.getInt("phase", 0) != ChargePhase.WAIT && p.getInt(REACHED, -1) != hi;
    long appointment = BoostPlan.start(p);
    boolean done = monitoring && appointment > 0 && reading.level >= BoostPlan.target(p)
        && p.getLong(BoostPlan.REACHED, 0) != appointment;
    if (!writeHot && !writeCold && !writeFault && !reached && !done) return guard;
    SharedPreferences.Editor changes = p.edit();
    if (writeHot) changes.putBoolean("thermal", hot);
    if (writeCold) changes.putBoolean("coldHeld", cold);
    if (writeFault) changes.putBoolean(Reading.HEALTH_HOLD, fault);
    if (reached) changes.putInt(REACHED, hi);
    if (done) changes.putLong(BoostPlan.REACHED, appointment);
    changes.apply();
    return guard;
  }

  static int phase(SharedPreferences p, Reading reading) {
    int high = p.getInt("high", 75);
    int previous = p.getInt(REACHED, -1) == high ? ChargePhase.WAIT : p.getInt("phase", ChargePhase.FILL);
    return ChargePhase.sample(previous, reading == null ? -1 : reading.level, p.getInt("low", 50), high);
  }

  static synchronized int recordPhase(SharedPreferences p, Reading reading) {
    int current = phase(p, reading);
    if (p.contains(REACHED) || current != p.getInt("phase", ChargePhase.FILL))
      p.edit().putInt("phase", current).remove(REACHED).apply();
    return current;
  }

  static String recheckAllow(Context c, SharedPreferences p, Reading reading, boolean appointment) {
    ResumeGuard guard = checkForAction(p, reading);
    if (!guard.allowed()) return guard.request(false);
    int phase = phase(p, reading);
    if (appointment) {
      if (ClimatePlan.validAlarm(c, p)
          && BoostPlan.permits(p, System.currentTimeMillis(), phase, reading.level, reading.temp, false))
        return "allow";
      return phase == ChargePhase.WAIT ? "pause" : "unknown";
    }
    return guard.request(phase == ChargePhase.WAIT);
  }
}
