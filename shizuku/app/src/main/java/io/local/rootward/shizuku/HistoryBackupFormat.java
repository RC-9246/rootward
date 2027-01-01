package io.local.rootward.shizuku;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Versioned portable data only. No SQL, paths, control state, permissions or event text. */
final class HistoryBackupFormat {
  static final int MAX_BYTES = 24 * 1024 * 1024;
  static final int MAX_SAMPLES = 200000, MAX_CAPACITIES = 50000, MAX_GROUPS = 4096;
  static final int MISSING = Integer.MIN_VALUE;
  private static final int MAGIC = 0x52574842, VERSION = 1;
  private static final long LAST_TIME = 253402300799999L, MAX_ID = 1000000000000L;
  private static final int[] MIN = {-1, -600, 1, -2147483647, -1, 0, 1, 0, 0};
  private static final int[] MAX = {100, 1500, 100000, Integer.MAX_VALUE, 255, 255, Integer.MAX_VALUE, 1, 1};
  private static final String SAMPLES = "unix_millis,sampling_segment,battery_percent,temperature_deci_c,"
      + "battery_mV,battery_current_uA,android_plugged,android_status";
  private static final String CAPACITY = "battery_generation,replacement_unix_millis,segment_end_unix_millis,"
      + "charge_level_span_pct,estimated_capacity_mAh";

  static class Invalid extends IOException {}
  static final class TooLarge extends Invalid {}
  static final class Summary {
    int samples, groups, capacities, labels;
    long lastId;
    boolean csv;
    byte[] digest;
    boolean empty() { return samples == 0 && groups < 2 && capacities == 0; }
  }

  // Numeric fields in one sample are pct, temp, mV, uA, plugged, status, uAh, interactive, policy.
  // The scratch array is reused. A sink must consume a row before this method returns.
  interface Sink {
    void battery(int generation, long started, long first);
    void capacity(long connection, int generation, long time, int span, double mah);
    void sample(long id, long time, long session, int[] values, String label);
  }

  private static MessageDigest sha() {
    try { return MessageDigest.getInstance("SHA-256"); }
    catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
  }

  static final class Writer {
    private final DigestOutputStream digest;
    private final DataOutputStream out;
    Writer(OutputStream target, int batteries, int capacities, int samples) throws IOException {
      checkCounts(batteries, capacities, samples);
      digest = new DigestOutputStream(new BufferedOutputStream(target, 32768), sha());
      out = new DataOutputStream(digest);
      out.writeInt(MAGIC);
      out.writeInt(VERSION);
      out.writeInt(batteries);
      out.writeInt(capacities);
      out.writeInt(samples);
    }
    void battery(int generation, long started, long first) throws IOException {
      out.writeInt(generation);
      out.writeLong(started);
      out.writeLong(first);
    }
    void capacity(long connection, int generation, long time, int span, double mah) throws IOException {
      out.writeLong(connection);
      out.writeInt(generation);
      out.writeLong(time);
      out.writeInt(span);
      out.writeDouble(mah);
    }
    void sample(long id, long time, long session, int[] values, String label) throws IOException {
      out.writeLong(id);
      out.writeLong(time);
      out.writeLong(session);
      for (int value : values) out.writeInt(value);
      validateLabel(label);
      out.writeUTF(label);
    }
    void finish() throws IOException {
      digest.on(false);
      out.write(digest.getMessageDigest().digest());
      out.flush();
    }
  }

  private static void checkCounts(int batteries, int capacities, int samples) throws Invalid {
    if (batteries > MAX_GROUPS || capacities > MAX_CAPACITIES || samples > MAX_SAMPLES)
      throw new TooLarge();
    require(batteries > 0 && samples >= 0 && capacities >= 0);
  }

  private static void require(boolean ok) throws Invalid { if (!ok) throw new Invalid(); }
  private static void validateLabel(String name) throws Invalid {
    require(name.length() <= 60);
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      require(!Character.isISOControl(c) && !(c >= 0x2028 && c <= 0x202e) && !(c >= 0x2066 && c <= 0x2069));
      if (Character.isHighSurrogate(c)) require(++i < name.length() && Character.isLowSurrogate(name.charAt(i)));
      else require(!Character.isLowSurrogate(c));
    }
  }
  private static void value(int index, long value) throws Invalid {
    require(value >= MIN[index] && value <= MAX[index]);
  }

  static Summary read(InputStream source, Sink sink) throws IOException {
    // Buffer below the digest so no bytes from the trailer are digested on read-ahead.
    BufferedInputStream bytes = new BufferedInputStream(new FilterInputStream(source) {
      int remaining = MAX_BYTES;
      @Override public int read(byte[] buf, int off, int len) throws IOException {
        int n = super.read(buf, off, Math.min(len, remaining + 1));
        if (n > 0 && (remaining -= n) < 0) throw new TooLarge();
        return n;
      }
    }, 32768);
    bytes.mark(8);
    int first = new DataInputStream(bytes).readInt();
    bytes.reset();
    if (first != MAGIC) {
      require(sink == null);
      return inspectCsv(bytes);
    }
    DigestInputStream digest = new DigestInputStream(bytes, sha());
    DataInputStream in = new DataInputStream(digest);
    require(in.readInt() == MAGIC && in.readInt() == VERSION);
    Summary s = new Summary();
    s.groups = in.readInt();
    s.capacities = in.readInt();
    s.samples = in.readInt();
    checkCounts(s.groups, s.capacities, s.samples);
    long[] starts = new long[s.groups + 1];
    for (int i = 1; i <= s.groups; i++) {
      int generation = in.readInt();
      long started = in.readLong(), id = in.readLong();
      require(generation == i && id >= starts[i - 1] && id <= MAX_ID && started >= 0 && started <= LAST_TIME);
      require(i == 1 ? started == 0 && id == 0 : started > 0 && id > 0);
      starts[i] = id;
      if (sink != null) sink.battery(i, started, id);
    }
    long lastConnection = 0;
    for (int i = 0; i < s.capacities; i++) {
      long connection = in.readLong();
      int generation = in.readInt();
      long time = in.readLong();
      int span = in.readInt();
      double mah = in.readDouble();
      require(connection > lastConnection && generation >= 1 && generation <= s.groups);
      require(connection >= starts[generation] && (generation == s.groups || connection < starts[generation + 1]));
      require(time > 0 && time <= LAST_TIME && span >= 20 && span <= 90 && mah >= 100 && mah <= 100000);
      lastConnection = connection;
      if (sink != null) sink.capacity(connection, generation, time, span, mah);
    }
    int[] row = new int[9];
    for (int i = 0; i < s.samples; i++) {
      long id = in.readLong(), time = in.readLong(), segment = in.readLong();
      require(id > s.lastId && id <= MAX_ID && time > 0 && time <= LAST_TIME && segment >= 0 && segment <= LAST_TIME);
      for (int j = 0; j < row.length; j++) {
        row[j] = in.readInt();
        if (row[j] != MISSING) value(j, row[j]);
      }
      String label = in.readUTF();
      validateLabel(label);
      if (!label.isEmpty()) s.labels++;
      if (sink != null) sink.sample(id, time, segment, row, label);
      s.lastId = id;
    }
    // A retained sample may have gaps in its IDs after the 30-day cleanup, and the wall
    // clock may have moved backwards. Generation boundaries refer to IDs, never timestamps.
    require(lastConnection <= s.lastId && starts[s.groups] <= s.lastId + 1);
    digest.on(false);
    s.digest = digest.getMessageDigest().digest();
    byte[] checksum = new byte[32];
    in.readFully(checksum);
    require(MessageDigest.isEqual(s.digest, checksum) && in.read() == -1);
    return s;
  }

  private static String line(InputStream in) throws IOException {
    StringBuilder b = new StringBuilder();
    int next;
    while ((next = in.read()) != -1 && next != '\n') {
      require(b.length() < 512 && (next == '\r' || next >= 32 && next < 127));
      b.append((char)next);
    }
    if (next == -1 && b.length() == 0) return null;
    if (b.length() > 0 && b.charAt(b.length()-1) == '\r') b.setLength(b.length()-1);
    return b.toString();
  }

  private static long number(String text, long min, long max) throws Invalid {
    long n = Long.parseLong(text);
    require(n >= min && n <= max);
    return n;
  }

  private static double decimal(String text) throws Invalid {
    require(text.length() <= 36 && text.matches("-?[0-9]+([.][0-9]+)?([eE][+-]?[0-9]+)?"));
    double n = Double.parseDouble(text);
    require(!Double.isInfinite(n) && !Double.isNaN(n));
    return n;
  }

  // Old CSV files lack sample IDs and reliable generation boundaries. Never write from them.
  private static Summary inspectCsv(InputStream in) throws IOException {
    in.mark(4);
    if (in.read() != 239 || in.read() != 187 || in.read() != 191) in.reset();
    String header = line(in);
    String nine = SAMPLES + ",remaining_charge_uAh";
    String ten = nine + ",android_interactive";
    boolean capacity = CAPACITY.equals(header);
    require(capacity || SAMPLES.equals(header) || nine.equals(header) || ten.equals(header)
        || (ten + ",policy_allow,estimated_battery_W").equals(header));
    int columns = header.split(",", -1).length;
    Summary s = new Summary();
    s.csv = true;
    int count = 0;
    try {
      for (String row; (row = line(in)) != null;) {
        if (++count > MAX_SAMPLES) throw new TooLarge();
        String[] fields = row.split(",", -1);
        require(fields.length == columns);
        if (capacity) {
          int generation = (int)number(fields[0], 1, MAX_GROUPS);
          require(generation == s.groups || generation == s.groups + 1);
          s.groups = generation;
          if (!fields[1].isEmpty()) number(fields[1], 1, LAST_TIME);
          if (fields[2].isEmpty()) require(fields[3].isEmpty() && fields[4].isEmpty());
          else {
            number(fields[2], 1, LAST_TIME);
            number(fields[3], 20, 90);
            double mah = decimal(fields[4]);
            require(mah >= 100 && mah <= 100000);
            s.capacities++;
          }
        } else {
          number(fields[0], 1, LAST_TIME);
          if (!fields[1].isEmpty()) number(fields[1], 0, LAST_TIME);
          for (int i = 2; i < Math.min(columns, 11); i++)
            if (!fields[i].isEmpty()) value(i - 2, Long.parseLong(fields[i]));
          if (columns == 12 && !fields[11].isEmpty()) decimal(fields[11]);
          s.samples++;
        }
      }
    } catch (NumberFormatException bad) { throw new Invalid(); }
    return s;
  }
  private HistoryBackupFormat() {}
}
