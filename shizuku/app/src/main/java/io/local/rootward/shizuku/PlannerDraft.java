package io.local.rootward.shizuku;

/** An alarm is an instant verified by Android. A manually chosen time is local to its zone. */
final class PlannerDraft {
  enum State { PICK, EXPIRED, CLOCK_CHANGED, ALARM_CHANGED, ZONE_CHANGED, READY }
  static State validate(long now, long chosen, long departure, boolean fromAlarm,
      long nextAlarm, String zone, String currentZone) {
    if (departure <= 0) return State.PICK;
    if (now < chosen) return State.CLOCK_CHANGED;
    if (departure <= now) return State.EXPIRED;
    if (fromAlarm && departure != nextAlarm) return State.ALARM_CHANGED;
    if (!fromAlarm && zone != null && !zone.equals(currentZone)) return State.ZONE_CHANGED;
    return State.READY;
  }
  private PlannerDraft() {}
}
