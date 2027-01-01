package io.local.rootward.shizuku;

/** Synthetic battery observations only. No Android service, driver or network calls. */
public final class ResumeGuardTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static void blocked(ResumeGuard expected, int level, int temp,
      boolean healthy, boolean fault, boolean cold, boolean held) {
    ResumeGuard guard = ResumeGuard.evaluate(level, temp, healthy, fault, cold, held, 40);
    check(guard == expected, expected + " reported as " + guard);
    check(!guard.allowed(), "unexpected resume " + guard);
    check(guard.canReleaseToSystem() == (guard == ResumeGuard.UNKNOWN_HEALTH),
        "manual release " + guard);
    check(!guard.label(true).isEmpty() && !guard.label(false).isEmpty()
        && !guard.message(true).isEmpty() && !guard.message(false).isEmpty(), "notice " + guard);
    check(guard.request(true).equals("pause"), "a strict wait must survive lost readings");
    check(guard.request(false).equals(guard.mustPause() ? "pause" : "unknown"),
        "no allow during " + guard);
    for (String request : new String[] {guard.request(false), guard.stopRequest()}) {
      check(OutletPolicy.decide(request, "off", "our-switch", "our-switch") == OutletPolicy.Step.NONE,
          "outlet wrongly powered on " + guard + " " + request);
      check(OutletPolicy.decide(request, "off", "someone-else", "our-switch") == OutletPolicy.Step.CLEAR,
          "stale claim " + guard + " " + request);
    }
  }

  public static void main(String[] args) {
    blocked(ResumeGuard.FAULT, 50, 300, false, true, false, false);
    blocked(ResumeGuard.FAULT, 50, 300, false, true, false, true);
    blocked(ResumeGuard.UNKNOWN_HEALTH, 50, 300, false, false, false, false);
    blocked(ResumeGuard.COLD, 50, 40, true, false, true, false);
    blocked(ResumeGuard.COLD, 50, 70, true, false, true, false);
    blocked(ResumeGuard.HOT, 50, 400, true, false, false, false);
    blocked(ResumeGuard.HOT, 50, 381, true, false, false, true);
    blocked(ResumeGuard.HOT, 50, Integer.MIN_VALUE, true, false, false, true);
    for (int missing : new int[]{Integer.MIN_VALUE, -9999, -601, 1501, Integer.MAX_VALUE})
      blocked(ResumeGuard.NO_TEMPERATURE, 50, missing, true, false, false, false);
    for (int invalid : new int[]{-1, 101})
      blocked(ResumeGuard.NO_LEVEL, invalid, 300, true, false, false, false);

    ResumeGuard conflict = ResumeGuard.evaluate(50, 180, true, false, false, false, 20)
        .withConfiguration(false);
    check(conflict == ResumeGuard.CONFIGURATION && !conflict.allowed()
        && conflict.canReleaseToSystem(), "legacy limit conflict");
    check(!"allow".equals(conflict.request(false))
        && OutletPolicy.decide(conflict.stopRequest(), "off", "own", "own") == OutletPolicy.Step.NONE,
        "conflicting limits cannot power an outlet");
    for (ResumeGuard held : new ResumeGuard[]{ResumeGuard.HOT, ResumeGuard.COLD, ResumeGuard.FAULT,
        ResumeGuard.NO_LEVEL, ResumeGuard.NO_TEMPERATURE})
      check(!held.withConfiguration(false).canReleaseToSystem(), "existing protection takes priority");

    for (int limit = 20; limit <= 65; limit++) {
      for (int temp = -600; temp <= 1500; temp++) {
        for (boolean held : new boolean[]{false, true}) {
          boolean hot = held ? temp > (limit - 2) * 10 : temp >= limit * 10;
          ResumeGuard guard = ResumeGuard.evaluate(50, temp, true, false, false, held, limit);
          check(guard == (hot ? ResumeGuard.HOT : ResumeGuard.READY), "heat hysteresis");
          check(!"allow".equals(guard.request(true)), "waiting at the upper limit");
          check(guard.request(false).equals(hot ? "pause" : "allow"), "status after cooling");
          check(OutletPolicy.decide(guard.stopRequest(), "off", "own", "own")
              == (hot ? OutletPolicy.Step.NONE : OutletPolicy.Step.ON), "safe stop");
        }
      }
    }
    check(OutletPolicy.decide(ResumeGuard.READY.stopRequest(), "off", "existing", "")
        == OutletPolicy.Step.NONE, "never restore someone else's switch");
    check(OutletPolicy.decide(ResumeGuard.READY.stopRequest(), "off", "pending", OutletPolicy.PENDING)
        == OutletPolicy.Step.UNCERTAIN, "leave unconfirmed actions for review");
    System.out.println("Charging guards passed: health, missing readings, outlet ownership and 193292 thermal cases");
  }
}
