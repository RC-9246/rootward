package io.local.rootward.shizuku;

public final class CareEventTest {
  static void check(boolean expected) {
    if (!expected) throw new AssertionError();
  }

  public static void main(String[] args) {
    CareEvent start =
        CareEvent.policy("pause", ChargePhase.WAIT, 75, 310, 50, 75, 40, false, false, 0);
    CareEvent later =
        CareEvent.policy("pause", ChargePhase.WAIT, 62, 330, 50, 75, 40, false, false, 0);
    check(start.key.equals(later.key) && !start.text.equals(later.text));
    check(
        start.text.contains("75%") && later.text.contains("62%") && later.text.contains("33.0°C"));
    check(
        !start.key.equals(
            CareEvent.policy("pause", ChargePhase.WAIT, 65, 420, 50, 75, 40, true, false, 0).key));
    check(
        !start.key.equals(
            CareEvent.policy("pause", ChargePhase.WAIT, 65, 310, 50, 75, 40, false, true, 0).key));
    check(
        !start.key.equals(
            CareEvent.policy("allow", ChargePhase.FILL, 50, 310, 50, 75, 40, false, false, 0).key));
    check(
        !start.key.equals(
            CareEvent.policy("allow", ChargePhase.WAIT, 62, 310, 50, 75, 40, false, false, 1).key));
    check(
        !start.key.equals(
            CareEvent.policy("pause", ChargePhase.WAIT, 75, 310, 45, 75, 40, false, false, 0).key));
    check(
        CareEvent.policy(
                "unknown", ChargePhase.FILL, -1, Integer.MIN_VALUE, 50, 75, 40, false, false, 0)
            .text
            .contains("温度 未知"));
    System.out.println(
        "Care history transition, threshold, thermal, fault and missing reading tests passed");
  }
}
