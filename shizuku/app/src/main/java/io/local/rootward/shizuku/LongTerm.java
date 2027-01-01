package io.local.rootward.shizuku;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Keeps one qualified estimate per connection. The cursor and sample are committed together. */
final class LongTerm {
  static void create(SQLiteDatabase db) {
    db.execSQL("ALTER TABLE samples ADD COLUMN policy_allow INTEGER");
    db.execSQL(
        "CREATE TABLE capacity_state (k INTEGER PRIMARY KEY, seen INTEGER, previous_time INTEGER,"
            + " segment INTEGER, plug INTEGER, connection INTEGER, run INTEGER, run_time INTEGER,"
            + " generation INTEGER)");
    db.execSQL("INSERT INTO capacity_state VALUES (1,0,-1,0,-1,0,0,0,1)");
    db.execSQL(
        "CREATE TABLE capacity_history (connection INTEGER PRIMARY KEY, generation INTEGER NOT"
            + " NULL, ts INTEGER NOT NULL, span INTEGER NOT NULL, mah REAL NOT NULL)");
    db.execSQL(
        "CREATE TABLE accessories (first_id INTEGER PRIMARY KEY, first_ts INTEGER NOT NULL, label"
            + " TEXT NOT NULL)");
    db.execSQL(
        "CREATE TABLE batteries (generation INTEGER PRIMARY KEY, started INTEGER NOT NULL,"
            + " first_sample INTEGER NOT NULL)");
    db.execSQL("INSERT INTO batteries VALUES (1,0,0)");
    consume(db);
  }

  static void consume(SQLiteDatabase db) {
    long seen, previousTime, segment, connection, run, runTime;
    int plug, generation;
    try (Cursor state =
        db.rawQuery(
            "SELECT seen,previous_time,segment,plug,connection,run,run_time,generation"
                + " FROM capacity_state WHERE k=1",
            null)) {
      if (!state.moveToFirst()) throw new IllegalStateException("capacity cursor missing");
      seen = state.getLong(0);
      previousTime = state.getLong(1);
      segment = state.getLong(2);
      plug = state.getInt(3);
      connection = state.getLong(4);
      run = state.getLong(5);
      runTime = state.getLong(6);
      generation = state.getInt(7);
    }
    try (Cursor c =
        db.rawQuery(
            "SELECT id,ts,session,plugged,status,pct,charge_uah FROM samples WHERE id>? ORDER BY"
                + " id",
            new String[] {Long.toString(seen)})) {
      while (c.moveToNext()) {
        long id = c.getLong(0), ts = c.getLong(1), session = c.getLong(2);
        int power = c.getInt(3), pct = c.getInt(5);
        boolean connect =
            session == segment
                && power == plug
                && ts > previousTime
                && ts - previousTime <= UsageWindow.MAX_GAP;
        boolean valid = power > 0 && c.getInt(4) == 2 && pct >= 5 && pct <= 95 && c.getInt(6) > 0;
        // Bound the scan for a device that reports charging continuously for weeks.
        if (run != 0 && (!valid || !connect || ts - runTime > 7 * 86400000L)) {
          finish(db, generation, connection, run, seen);
          run = 0;
        }
        if (!connect || connection == 0) connection = power > 0 ? id : 0;
        if (run == 0 && valid) {
          run = id;
          runTime = ts;
        }
        seen = id;
        segment = session;
        previousTime = ts;
        plug = power;
      }
    }
    db.execSQL(
        "UPDATE capacity_state SET"
            + " seen=?,previous_time=?,segment=?,plug=?,connection=?,run=?,run_time=? WHERE k=1",
        new Object[] {seen, previousTime, segment, plug, connection, run, runTime});
  }

  private static void finish(SQLiteDatabase db, int gen, long connection, long first, long last) {
    BatteryAnalysis.Run run = null;
    try (Cursor c =
        db.rawQuery(
            "SELECT ts,pct,charge_uah FROM samples WHERE id BETWEEN ? AND ? ORDER BY id",
            new String[] {Long.toString(first), Long.toString(last)})) {
      while (c.moveToNext()) {
        long time = c.getLong(0);
        int pct = c.getInt(1), charge = c.getInt(2);
        if (run == null || pct < run.lastPct || charge < run.lastUah) {
          if (run != null) save(db, gen, connection, run);
          run = new BatteryAnalysis.Run(time, pct, charge);
        }
        run.sample(time, pct, charge);
      }
      if (run != null) save(db, gen, connection, run);
    }
  }

  private static void save(SQLiteDatabase db, int gen, long connection, BatteryAnalysis.Run run) {
    BatteryAnalysis.Estimate fit = run.estimate();
    if (fit == null) return;
    // Older Android SQLite versions don't have ON CONFLICT DO UPDATE.
    db.execSQL(
        "INSERT OR IGNORE INTO capacity_history VALUES (?,?,?,?,?)",
        new Object[] {connection, gen, run.end, fit.span, fit.mah});
    db.execSQL(
        "UPDATE capacity_history SET ts=?, span=?, mah=? WHERE connection=? AND span<?",
        new Object[] {run.end, fit.span, fit.mah, connection, fit.span});
  }

  static void replace(SQLiteDatabase db, long now) {
    db.beginTransaction();
    try {
      consume(db);
      try (Cursor s =
          db.rawQuery(
              "SELECT generation,connection,run,seen FROM capacity_state WHERE k=1", null)) {
        s.moveToFirst();
        if (s.getLong(2) > 0) finish(db, s.getInt(0), s.getLong(1), s.getLong(2), s.getLong(3));
      }
      db.execSQL(
          "UPDATE capacity_state SET generation=generation+1, connection=0, run=0, plug=-1 WHERE"
              + " k=1");
      db.execSQL(
          "INSERT INTO batteries SELECT generation,?,seen+1 FROM capacity_state WHERE k=1",
          new Object[] {now});
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  static void exportCsv(SQLiteDatabase db, OutputStream stream) throws IOException {
    if (stream == null) throw new IOException("文件不可写");
    OutputStreamWriter out = new OutputStreamWriter(stream, StandardCharsets.UTF_8);
    out.write(
        "battery_generation,replacement_unix_millis,segment_end_unix_millis,"
            + "charge_level_span_pct,estimated_capacity_mAh\n");
    try (Cursor c =
        db.rawQuery(
            "SELECT b.generation,NULLIF(b.started,0),h.ts,h.span,h.mah FROM batteries b"
                + " LEFT JOIN capacity_history h ON h.generation=b.generation"
                + " ORDER BY b.generation,h.ts,h.connection",
            null)) {
      while (c.moveToNext()) {
        for (int col = 0; col < c.getColumnCount(); col++) {
          if (col > 0) out.write(',');
          if (!c.isNull(col)) out.write(c.getString(col));
        }
        out.write('\n');
      }
    }
    out.flush();
  }

  static String report(SQLiteDatabase db) {
    return report(db, false);
  }

  static String report(SQLiteDatabase db, boolean english) {
    SimpleDateFormat month = new SimpleDateFormat("yyyy-MM", Locale.ROOT);
    SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
    StringBuilder out =
        new StringBuilder(english
            ? "One completed segment per continuous connection. A monthly estimate needs at least"
                + " three matching segments and at least two thirds within 15% of the median."
            : "按已结束的合格充电片段统计，每次连续接电最多计一段。每月至少三段，且至少三分之二在中位数 ±15% 内才显示估值。");
    try (Cursor c =
        db.rawQuery(
            "SELECT b.generation,b.started,h.ts,h.span,h.mah FROM batteries b LEFT JOIN"
                + " capacity_history h ON b.generation=h.generation ORDER BY b.generation DESC,h.ts"
                + " DESC",
            null)) {
      String previous = "";
      List<Double> values = new ArrayList<>();
      int gen = -1, minSpan = 100, maxSpan = 0;
      while (c.moveToNext()) {
        int nextGen = c.getInt(0);
        String bucket = c.isNull(2) ? "" : month.format(new Date(c.getLong(2)));
        if (gen != nextGen || !previous.equals(bucket)) {
          appendMonth(out, previous, values, minSpan, maxSpan, english);
          values.clear();
          minSpan = 100;
          maxSpan = 0;
          if (gen != nextGen) {
            out.append(english ? "\n\nBattery " : "\n\n电池 ").append(nextGen);
            if (c.getLong(1) > 0)
              out.append(" · ").append(day.format(new Date(c.getLong(1))))
                  .append(english ? " replacement logged" : " 标记更换");
            if (c.isNull(2)) out.append(english ? "\nNo qualifying segments yet" : "\n暂无合格片段");
          }
          gen = nextGen;
          previous = bucket;
        }
        if (!c.isNull(4)) {
          values.add(c.getDouble(4));
          minSpan = Math.min(minSpan, c.getInt(3));
          maxSpan = Math.max(maxSpan, c.getInt(3));
        }
      }
      appendMonth(out, previous, values, minSpan, maxSpan, english);
    }
    return out.toString();
  }

  private static void appendMonth(
      StringBuilder out, String month, List<Double> values, int minSpan, int maxSpan,
      boolean english) {
    if (values.isEmpty()) return;
    Collections.sort(values);
    double center = BatteryAnalysis.median(values);
    List<Double> good = new ArrayList<>();
    for (double v : values) if (Math.abs(v - center) <= center * .15) good.add(v);
    out.append("\n")
        .append(month)
        .append(" · ")
        .append(good.size())
        .append('/')
        .append(values.size())
        .append(english ? " matching · level gain " : " 段一致，观测跨度 ")
        .append(minSpan)
        .append("–")
        .append(maxSpan)
        .append(english ? " pp · " : "% · ");
    if (good.size() < 3 || good.size() * 3 < values.size() * 2)
      out.append(english ? "Insufficient or inconsistent data" : "样本不足或分歧较大");
    else out.append(Math.round(BatteryAnalysis.median(good))).append(" mAh");
  }
}
