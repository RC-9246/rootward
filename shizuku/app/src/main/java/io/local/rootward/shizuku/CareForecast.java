package io.local.rootward.shizuku;

import io.local.rootward.analysis.TemperatureReading;
import java.util.Calendar;
import java.util.TimeZone;

/** An observation-only model. Each power connection contributes at most once to each 10% band. */
final class CareForecast {
  static final long MINUTE = 60_000L;
  static final long HISTORY = 30L * 24 * 60 * MINUTE;
  static final int REQUIRED = 3;
  private static final int[] SOURCES = {1, 2, 4, 8};
  private static final int BANDS = 10;
  private static final int KEEP = 21;

  private static final class Band {
    final long[] rates = new long[KEEP];
    int count, next;

    void record(long rate) {
      rates[next] = rate;
      next = (next + 1) % KEEP;
      count = Math.min(KEEP, count + 1);
    }

    long minimum() {
      long minimum = Long.MAX_VALUE;
      for (int i = 0; i < count; i++) minimum = Math.min(minimum, rates[i]);
      return minimum;
    }

    long maximum() {
      long maximum = 0;
      for (int i = 0; i < count; i++) maximum = Math.max(maximum, rates[i]);
      return maximum;
    }
  }

  static final class Estimate {
    final int source;
    final int[] observations = new int[BANDS];
    int covered, observationsTotal;
    int weakest = KEEP;
    boolean unstable;
    long fast, slow;

    Estimate(int source, Band[] bands, int from, int target) {
      this.source = source;
      for (int i = from / 10; i <= (target - 1) / 10; i++) {
        Band band = bands[i];
        observations[i] = band.count;
        observationsTotal += band.count;
        weakest = Math.min(weakest, band.count);
        if (band.count < REQUIRED) continue;
        covered++;
        int points = Math.min(target, (i + 1) * 10) - Math.max(from, i * 10);
        long min = band.minimum(), max = band.maximum();
        if (max > 3 * min) unstable = true;
        fast += min * points;
        slow += max * points;
      }
      if (!ready()) fast = slow = 0;
    }

    boolean ready() { return !unstable && weakest >= REQUIRED; }

    private boolean preferredTo(Estimate other) {
      if (other == null) return true;
      if (ready() != other.ready()) return ready();
      if (covered != other.covered) return covered > other.covered;
      if (weakest != other.weakest) return weakest > other.weakest;
      return observationsTotal > other.observationsTotal;
    }
  }

  private final Band[][] sources = new Band[SOURCES.length][BANDS];
  private final long[] bestRate = new long[BANDS];
  private final int[] widest = new int[BANDS];
  private final long now;
  private final int hotTenths;
  private long previousTime, previousSession, runStart;
  private int previousSource = -1, previousLevel, runLevel;

  CareForecast(long now, int hotTenths) {
    this.now = now;
    this.hotTenths = hotTenths;
    for (Band[] bands : sources) {
      for (int i = 0; i < bands.length; i++) bands[i] = new Band();
    }
  }

  private static int sourceIndex(int source) {
    for (int i = 0; i < SOURCES.length; i++) if (SOURCES[i] == source) return i;
    return -1;
  }

  void add(long time, long session, int level, int temperature, int plug, int status, boolean allowed) {
    int source = sourceIndex(plug);
    // Restarted recording, a short period of missing readings or a wall-clock
    // change must not count as a second independent observation of the same band.
    boolean gap = time - previousTime > 150_000L;
    if (plug == 0 || (source >= 0 && source != previousSource)
        || (session != previousSession && gap)) finishConnection();
    if (time <= previousTime || gap || session != previousSession) runStart = 0;
    previousTime = time;
    previousSession = session;
    if (source >= 0) previousSource = source;
    if (source < 0 || time <= 0 || time > now || time < now - HISTORY
        || !allowed || status != 2 || level < 0 || level > 100 || temperature <= 0
        || !TemperatureReading.valid(temperature)
        || (hotTenths > 0 && temperature >= hotTenths)) {
      runStart = 0;
      return;
    }

    // As in DeparturePace, a falling level, a large jump or a band boundary starts a fresh span.
    if (runStart == 0 || level < previousLevel || level - previousLevel > 2
        || level > (runLevel / 10 + 1) * 10) {
      runStart = time;
      runLevel = level;
    }
    previousLevel = level;
    int points = level - runLevel;
    long elapsed = time - runStart;
    if (points >= 3 && elapsed >= 2 * MINUTE) {
      long rate = elapsed / points;
      int band = runLevel / 10;
      if (rate >= 5_000 && rate <= 20 * MINUTE && points > widest[band]) {
        widest[band] = points;
        bestRate[band] = rate;
      }
    }
    // A sample exactly on the boundary ends this band and also anchors the next one.
    if (points > 0 && level % 10 == 0) {
      runStart = time;
      runLevel = level;
    }
  }

  void finishConnection() {
    if (previousSource >= 0) {
      for (int i = 0; i < BANDS; i++) {
        if (widest[i] > 0) sources[previousSource][i].record(bestRate[i]);
        widest[i] = 0;
      }
    }
    previousSource = -1;
    runStart = 0;
  }

  /** Use one source throughout. When unplugged, choose the one with the best coverage. */
  Estimate estimate(int from, int target, int plug) {
    if (from < 0 || target > 100 || from >= target) return null;
    Estimate best = null;
    for (int i = 0; i < SOURCES.length; i++) {
      if (plug != 0 && plug != SOURCES[i]) continue;
      Estimate next = new Estimate(SOURCES[i], sources[i], from, target);
      if (next.preferredTo(best)) best = next;
    }
    return best;
  }

  /** Select the next local occurrence and reject a wall time in a daylight-saving gap. */
  static long departure(long now, int hour, int minute, TimeZone zone) {
    if (hour < 0 || hour >= 24 || minute < 0 || minute >= 60) return -1;
    Calendar local = Calendar.getInstance(zone);
    local.setTimeInMillis(now);
    int current = local.get(Calendar.HOUR_OF_DAY) * 60 + local.get(Calendar.MINUTE);
    long candidate = occurrence(local, now, hour, minute);
    if (candidate > now || hour * 60 + minute > current) return candidate;
    local.add(Calendar.DAY_OF_MONTH, 1);
    return occurrence(local, now, hour, minute);
  }

  // Calendar normally chooses only the later instance of an ambiguous wall time.
  // Test nearby offsets as well; some zones have half-hour autumn transitions.
  private static long occurrence(Calendar day, long now, int hour, int minute) {
    Calendar local = (Calendar) day.clone();
    local.setLenient(false);
    local.set(Calendar.HOUR_OF_DAY, hour);
    local.set(Calendar.MINUTE, minute);
    local.set(Calendar.SECOND, 0);
    local.set(Calendar.MILLISECOND, 0);
    try {
      long nominal = local.getTimeInMillis();
      TimeZone zone = local.getTimeZone();
      int offset = zone.getOffset(nominal);
      long best = nominal > now ? nominal : -1;
      for (int direction = -1; direction <= 1; direction += 2) {
        int nearby = zone.getOffset(nominal + direction * 86400000L);
        if (nearby == offset) continue;
        long alternate = nominal + offset - nearby;
        if (alternate > now && (best < 0 || alternate < best) && zone.getOffset(alternate) == nearby)
          best = alternate;
      }
      return best;
    } catch (IllegalArgumentException skippedTime) {
      return -1;
    }
  }

  static boolean validDraft(long now, long savedAt, long deadline, int target) {
    return savedAt > 0 && savedAt <= now && now < deadline && target > 0 && target <= 100;
  }
}
