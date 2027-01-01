package io.local.rootward.shizuku;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.PointF;
import android.os.CancellationSignal;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

final class Archive extends SQLiteOpenHelper {
  Archive(Context c) {
    super(c, "history.sqlite", null, 5);
  }

  @Override
  public void onCreate(SQLiteDatabase db) {
    db.execSQL(
        "CREATE TABLE IF NOT EXISTS samples (id INTEGER PRIMARY KEY, ts INTEGER, session INTEGER, pct INTEGER,"
            + " temp INTEGER, mv INTEGER, ua INTEGER, plugged INTEGER, status INTEGER, charge_uah INTEGER, interactive INTEGER)");
    db.execSQL("CREATE INDEX IF NOT EXISTS by_time ON samples(ts)");
    createEvents(db);
    LongTerm.create(db);
  }

  @Override
  public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
    if (oldV < 2 && !hasSampleColumn(db, "charge_uah")) db.execSQL("ALTER TABLE samples ADD COLUMN charge_uah INTEGER");
    if (oldV < 3 && !hasSampleColumn(db, "interactive")) db.execSQL("ALTER TABLE samples ADD COLUMN interactive INTEGER");
    if (oldV < 4) createEvents(db);
    if (oldV < 5) LongTerm.create(db);
  }

  private static boolean hasSampleColumn(SQLiteDatabase db, String name) {
    try (Cursor columns = db.rawQuery("PRAGMA table_info(samples)", null)) {
      int index = columns.getColumnIndexOrThrow("name");
      while (columns.moveToNext()) if (name.equals(columns.getString(index))) return true;
    }
    return false;
  }

  private static void createEvents(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE IF NOT EXISTS care_events (id INTEGER PRIMARY KEY, ts INTEGER NOT NULL,"
        + " source TEXT NOT NULL, state_key TEXT NOT NULL, detail TEXT NOT NULL)");
    db.execSQL("CREATE INDEX IF NOT EXISTS by_event_source ON care_events(source,id)");
  }

  private static void expireEvents(SQLiteDatabase db, long now) {
    db.delete("care_events", "ts < ?", new String[]{Long.toString(now - 30L * 86400000)});
  }

  void appendEvent(long time, String source, CareEvent event) {
    SQLiteDatabase db = getWritableDatabase();
    db.beginTransaction();
    try {
      expireEvents(db, time);
      boolean duplicate;
      try (Cursor previous = db.rawQuery(
          "SELECT state_key FROM care_events WHERE source=? ORDER BY id DESC LIMIT 1",
          new String[]{source})) {
        duplicate = previous.moveToFirst() && event.key.equals(previous.getString(0));
      }
      if (!duplicate) {
        ContentValues row = new ContentValues();
        row.put("ts", time);
        row.put("source", source);
        row.put("state_key", event.key);
        row.put("detail", event.text);
        db.insertOrThrow("care_events", null, row);
        db.execSQL("DELETE FROM care_events WHERE id <= "
            + "(SELECT id FROM care_events ORDER BY id DESC LIMIT 1 OFFSET 500)");
      }
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  static final class EventPage {
    final String message;
    final long olderThan;
    EventPage(String message, long olderThan) { this.message = message; this.olderThan = olderThan; }
  }

  String latestThemeEvent() {
    long cutoff = System.currentTimeMillis() - 30L * 86400000;
    try (Cursor row = getReadableDatabase().rawQuery(
        "SELECT ts,source,detail FROM care_events WHERE ts>=? ORDER BY id DESC LIMIT 1",
        new String[]{Long.toString(cutoff)})) {
      if (!row.moveToFirst()) return "尚无养护事件";
      return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
          .format(new java.util.Date(row.getLong(0))) + "  " + row.getString(1) + "\n" + row.getString(2);
    }
  }

  EventPage eventPage(long now, long beforeId) {
    SQLiteDatabase db = getWritableDatabase();
    expireEvents(db, now);
    StringBuilder text = new StringBuilder("按记录先后倒序，保留近 30 天最多 500 条。策略表示归根的判断，"
        + "驱动及插座回执表示各自报告的状态。Android 充放电状态来自系统。");
    java.text.DateFormat format = new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.CHINA);
    try (Cursor rows = db.rawQuery("SELECT id,ts,source,detail FROM care_events WHERE id < ? ORDER BY id DESC LIMIT 26",
        new String[]{Long.toString(beforeId)})) {
      int count = 0;
      long last = 0;
      while (rows.moveToNext()) {
        if (++count > 25) return new EventPage(text.toString(), last);
        last = rows.getLong(0);
        text.append("\n\n").append(format.format(new java.util.Date(rows.getLong(1))))
            .append(" · ").append(rows.getString(2)).append("\n").append(rows.getString(3));
      }
      if (count == 0) text.append("\n\n暂无记录。开始记录后可查看新发生的变化。");
      return new EventPage(text.toString(), 0);
    }
  }

  void record(Reading r, long session, boolean policyAllows) {
    ContentValues v = new ContentValues();
    v.put("ts", r.time);
    v.put("session", session);
    v.put("pct", r.level);
    if (r.temp != Integer.MIN_VALUE) v.put("temp", r.temp);
    if (r.mv > 0) v.put("mv", r.mv);
    v.put("ua", r.current);
    v.put("plugged", r.plug);
    v.put("status", r.status);
    v.put("policy_allow", policyAllows ? 1 : 0);
    if (r.interactiveKnown) v.put("interactive", r.interactive ? 1 : 0);
    if (r.chargeUah > 0) v.put("charge_uah", r.chargeUah);
    SQLiteDatabase db = getWritableDatabase();
    db.beginTransaction();
    try {
      db.insertOrThrow("samples", null, v);
      LongTerm.consume(db);
      db.delete("samples", "ts < ?", new String[] {String.valueOf(r.time - 30L * 86400000)});
      db.execSQL("DELETE FROM accessories WHERE first_id < (SELECT MIN(id) FROM samples)");
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  UsageWindow window(int days, int high, int hot) {
    long now = System.currentTimeMillis();
    long from = now - days * 86400000L;
    UsageWindow report = new UsageWindow(from, high, hot);
    try (Cursor c = getReadableDatabase().rawQuery(
        "SELECT ts,session,pct,temp,plugged,status,charge_uah FROM samples WHERE ts>=? AND ts<=? ORDER BY id",
        new String[] {String.valueOf(from - UsageWindow.MAX_GAP), String.valueOf(now)})) {
      while (c.moveToNext())
        report.add(c.getLong(0), c.getLong(1), c.getInt(2),
            c.isNull(3) ? Integer.MIN_VALUE : c.getInt(3), c.getInt(4), c.getInt(5), c.isNull(6) ? 0 : c.getInt(6));
    }
    return report;
  }

  BatteryAnalysis analysis() {
    long now = System.currentTimeMillis();
    BatteryAnalysis result = new BatteryAnalysis(now);
    try (Cursor c = getReadableDatabase().rawQuery(
        "SELECT ts,session,pct,charge_uah,plugged,status,interactive FROM samples"
            + " WHERE id >= (SELECT first_sample FROM batteries ORDER BY generation DESC LIMIT 1) AND ts>=? AND ts<=? ORDER BY id",
        new String[] {String.valueOf(now - 30L * 86400000), String.valueOf(now)})) {
      while (c.moveToNext()) {
        result.add(c.getLong(0), c.getLong(1), c.getInt(2), c.isNull(3) ? 0 : c.getInt(3),
            c.getInt(4), c.getInt(5), c.isNull(6) ? -1 : c.getInt(6));
      }
    }
    result.closeConnection();
    return result;
  }

  ArrayList<PointF> recentLevels() {
    ArrayList<PointF> out = new ArrayList<>();
    long now = System.currentTimeMillis();
    try (Cursor c =
        getReadableDatabase()
            .rawQuery(
                "SELECT ts,pct,session FROM samples WHERE ts>=? ORDER BY id",
                new String[] {String.valueOf(now - 3600000)})) {
      long last = 0, session = -1;
      while (c.moveToNext()) {
        long ts = c.getLong(0);
        long s = c.getLong(2);
        if (ts < last || ts - last > UsageWindow.MAX_GAP || s != session || c.getInt(1) < 0) out.add(null);
        if (c.getInt(1) >= 0)
          out.add(new PointF((float) ((ts - now + 3600000) / 3600000d), c.getInt(1) / 100f));
        last = ts;
        session = s;
      }
    }
    return out;
  }

  void exportCsv(OutputStream stream) throws IOException {
    if (stream == null) throw new IOException("文件不可写");
    try (OutputStreamWriter out = new OutputStreamWriter(stream, StandardCharsets.UTF_8);
        Cursor c =
            getReadableDatabase()
                .rawQuery(
                    "SELECT ts,session,pct,temp,mv,ua,plugged,status,charge_uah,interactive FROM samples WHERE ts>=? ORDER"
                        + " BY id",
                    new String[] {String.valueOf(System.currentTimeMillis() - 30L * 86400000)})) {
      out.write(
          "unix_millis,sampling_segment,battery_percent,temperature_deci_c,battery_mV,battery_current_uA,android_plugged,android_status,remaining_charge_uAh,android_interactive\n");
      while (c.moveToNext()) {
        for (int i = 0; i < 10; i++) {
          if (i > 0) out.write(',');
          if (!c.isNull(i)) out.write(c.getString(i));
        }
        out.write('\n');
      }
    }
  }

  private static final String SESSION_COLUMNS =
      "id,ts,session,pct,temp,ua,plugged,status,charge_uah,interactive,mv";

  private static int reported(Cursor c, int column) {
    return c.isNull(column) ? SessionSeries.UNKNOWN : c.getInt(column);
  }

  private static SessionSeries.Sample sessionSample(Cursor c) {
    return new SessionSeries.Sample(c.getLong(0), c.getLong(1), c.getLong(2),
        reported(c, 3), reported(c, 4), reported(c, 5), reported(c, 6),
        reported(c, 7), reported(c, 8), reported(c, 9), reported(c, 10));
  }

  String accessory(SessionSeries.Span span) {
    try (Cursor c = getReadableDatabase().rawQuery("SELECT label FROM accessories WHERE first_id=? AND first_ts=?",
        new String[]{String.valueOf(span.first.id),String.valueOf(span.first.time)})) {
      return c.moveToFirst() ? c.getString(0) : "";
    }
  }

  void labelAccessory(SessionSeries.Span span, String label) {
    SQLiteDatabase db = getWritableDatabase();
    db.beginTransaction();
    try {
      db.delete("accessories","first_id=?",new String[]{Long.toString(span.first.id)});
      if (!label.isEmpty()) db.execSQL("INSERT INTO accessories(first_id,first_ts,label)"
          + " SELECT id,ts,? FROM samples WHERE id=? AND ts=?",new Object[]{label,span.first.id,span.first.time});
      db.setTransactionSuccessful();
    } finally { db.endTransaction(); }
  }

  AccessoryTrial trial(SessionSeries.Span span) {
    AccessoryTrial trial = new AccessoryTrial();
    try (Cursor c = getReadableDatabase().rawQuery("SELECT " + SESSION_COLUMNS + ",policy_allow"
        + " FROM samples WHERE id BETWEEN ? AND ? ORDER BY id",
        new String[]{String.valueOf(span.first.id),String.valueOf(span.last.id)})) {
      SessionSeries.Sample previous = null;
      boolean allowed = false;
      while (c.moveToNext()) {
        SessionSeries.Sample s = sessionSample(c);
        boolean nextAllowed = !c.isNull(11) && c.getInt(11)==1;
        if (previous!=null) trial.interval(previous,s,allowed && nextAllowed);
        previous=s;
        allowed=nextAllowed;
      }
    }
    try (Cursor c = getReadableDatabase().rawQuery("SELECT ts,plugged,policy_allow FROM samples"
        + " WHERE session=? AND ts BETWEEN ? AND ? ORDER BY id",
        new String[]{String.valueOf(span.first.segment),String.valueOf(span.first.time-120000),
            String.valueOf(span.last.time+120000)})) {
      while (c.moveToNext()) trial.powerEvent(c.getLong(0),c.getInt(1),!c.isNull(2) && c.getInt(2)==1);
    }
    return trial;
  }

  SessionSeries.Page sessionPage(long until, long beforeId, SessionSeries.Filter filter, CancellationSignal signal) {
    SessionSeries.Page page = new SessionSeries.Page(filter, 10);
    // Keep insertion order so an adjusted wall clock cannot connect separate intervals.
    try (Cursor c = getReadableDatabase().rawQuery("SELECT " + SESSION_COLUMNS
        + " FROM samples WHERE id<? AND ts BETWEEN ? AND ? ORDER BY id DESC",
        new String[]{String.valueOf(beforeId), String.valueOf(until - 30L * 86400000), String.valueOf(until)}, signal)) {
      while (c.moveToNext()) {
        signal.throwIfCanceled();
        if (!page.addDescending(sessionSample(c))) break;
      }
    }
    return page;
  }

  ArrayList<SessionSeries.Sample> sessionSamples(SessionSeries.Span span, long fromId, CancellationSignal signal) {
    ArrayList<SessionSeries.Sample> out = new ArrayList<>();
    try (Cursor c = getReadableDatabase().rawQuery("SELECT " + SESSION_COLUMNS
        + " FROM samples WHERE id BETWEEN ? AND ? ORDER BY id LIMIT ?",
        new String[]{String.valueOf(Math.max(span.first.id, fromId)), String.valueOf(span.last.id),
            String.valueOf(SessionSeries.BATCH)}, signal)) {
      while (c.moveToNext()) out.add(sessionSample(c));
    }
    return out;
  }
}
