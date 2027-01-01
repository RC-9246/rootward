package io.local.rootward.shizuku;

import static io.local.rootward.shizuku.PlannerDraft.State.*;

/** Pure tests for invalidating planner advice, with no alarm, clock, or device changes. */
public final class PlannerDraftTest {
  private static int tests;
  private static void check(PlannerDraft.State expected, long now, long departure, boolean alarm, long next,
      String zone, String current) {
    PlannerDraft.State actual = PlannerDraft.validate(now, 1000L, departure, alarm, next, zone, current);
    if (actual != expected) throw new AssertionError(expected + " instead of " + actual);
    tests++;
  }
  public static void main(String[] args) {
    String home = "Asia/Shanghai", away = "Asia/Tokyo";
    check(PICK, 1100, 0, false, 0, home, home);
    check(CLOCK_CHANGED, 999, 1200, false, 0, home, home);
    check(EXPIRED, 1200, 1200, false, 0, home, home);
    check(EXPIRED, 1201, 1200, true, 0, home, away);
    check(READY, 1000, 1200, false, 0, home, home);
    check(READY, 1199, 1200, false, 6000, home, home);
    check(READY, 1100, 1200, false, 0, null, away); // Old draft with no saved zone.
    check(ZONE_CHANGED, 1100, 1200, false, 0, home, away);
    check(READY, 1100, 1200, true, 1200, home, away); // Absolute alarm remains valid.
    check(ALARM_CHANGED, 1100, 1200, true, 0, home, home);
    check(ALARM_CHANGED, 1100, 1200, true, 1290, home, home);
    check(ALARM_CHANGED, 1100, 1200, true, 1120, home, away);
    check(CLOCK_CHANGED, 650, 1200, true, 1200, home, home);
    System.out.println("PASS " + tests + " planner deadline, rollback, zone, legacy and alarm checks");
  }
}
