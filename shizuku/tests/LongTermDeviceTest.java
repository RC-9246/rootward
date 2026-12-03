package io.local.rootward.shizuku;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import io.local.rootward.analysis.WakeStats;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/**
 * Run through app_process on a test emulator. Uses an isolated, in-memory Android SQLite database.
 */
public final class LongTermDeviceTest {
  private static void check(boolean valid) {
    if (!valid) throw new AssertionError();
  }

  private static void append(SQLiteDatabase db, long day, int capacity) {
    long start = day * 86400000L;
    for (int i = 0; i <= 50; i++) {
      int pct = 50 + i / 2;
      int uah = capacity * 10 * pct + (i % 2 == 0 ? 0 : capacity * 5);
      db.execSQL(
          "INSERT INTO samples(ts,session,pct,charge_uah,plugged,status) VALUES(?,?,?,?,1,2)",
          new Object[] {start + i * 60000L, day, pct, uah});
    }
    db.execSQL(
        "INSERT INTO samples(ts,session,pct,plugged,status) VALUES(?,?,75,0,3)",
        new Object[] {start + 51 * 60000, day});
  }

  public static void main(String[] args) throws Exception {
    try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
      db.execSQL(
          "CREATE TABLE samples(id INTEGER PRIMARY KEY,ts INTEGER,session INTEGER,pct"
              + " INTEGER,charge_uah INTEGER,plugged INTEGER,status INTEGER)");
      for (int day : new int[] {3, 4, 5}) append(db, day, 4000);
      LongTerm.create(db); // Backfill on upgrade.
      String initial = LongTerm.report(db);
      check(initial.contains("4000 mAh") && initial.contains("3/3"));
      LongTerm.consume(db);
      check(initial.equals(LongTerm.report(db)));
      // A retained newest sample mirrors pruning in Archive.record(). SQLite row ids stay
      // monotonic.
      db.execSQL("DELETE FROM samples WHERE id < (SELECT MAX(id) FROM samples)");
      for (int day : new int[] {36, 37, 38}) append(db, day, 3800);
      LongTerm.consume(db);
      String next = LongTerm.report(db);
      check(next.contains("4000 mAh") && next.contains("3800 mAh"));
      LongTerm.replace(db, 39L * 86400000);
      check(LongTerm.report(db).contains("电池 2"));
      ByteArrayOutputStream csv = new ByteArrayOutputStream();
      LongTerm.exportCsv(db, csv);
      String exported = csv.toString("UTF-8");
      check(exported.split("\n").length == 8 && exported.contains("1,,"));
      check(exported.endsWith("2," + (39L * 86400000) + ",,,\n"));
      check(exported.contains("4000") && exported.contains("3800"));
      try {
        LongTerm.exportCsv(
            db,
            new OutputStream() {
              @Override
              public void write(int value) throws IOException {
                throw new IOException("test full");
              }
            });
        throw new AssertionError("File provider failure was lost");
      } catch (IOException expected) {
        check("test full".equals(expected.getMessage()));
      }
      for (int day : new int[] {40, 41, 42}) append(db, day, 4800);
      LongTerm.consume(db);
      check(LongTerm.report(db).contains("4800 mAh"));
      try (Cursor c =
          db.rawQuery("SELECT COUNT(*) FROM capacity_history WHERE generation=2", null)) {
        check(c.moveToFirst() && c.getInt(0) == 3);
      }
    }
    String stats =
        "9,0,l,bt,1,1000,1000,2000,2000,1700000000000,0\n"
            + "9,10100,l,awl,2000,1000\n"
            + "9,10100,l,wua,test,2\n"
            + "9,10100,l,wua,another,4\n"
            + "9,110101,l,wua,another,100\n";
    JSONObject wake =
        new JSONObject(
            WakeStats.read(
                new ByteArrayInputStream(stats.getBytes(StandardCharsets.UTF_8)), 10100));
    check(
        wake.getLong("epoch") == 1700000000000L
            && wake.getJSONObject("uids").length() == 1
            && wake.getJSONObject("uids").getJSONArray("10100").getLong(1) == 6);
    System.out.println(
        "Capacity DB migration, append, retention, monthly medians, replacement, UID epoch and user"
            + " filtering passed");
  }
}
