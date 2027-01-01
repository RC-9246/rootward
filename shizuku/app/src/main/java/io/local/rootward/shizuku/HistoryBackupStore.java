package io.local.rootward.shizuku;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;

/** Everything outside the four read-only data sets stays on the originating install. */
final class HistoryBackupStore {
  static final class Occupied extends IOException {}

  static boolean vacant(SQLiteDatabase db) {
    return DatabaseUtils.longForQuery(db, "SELECT NOT EXISTS(SELECT 1 FROM samples)"
        + " AND NOT EXISTS(SELECT 1 FROM capacity_history) AND NOT EXISTS(SELECT 1 FROM accessories)"
        + " AND (SELECT COUNT(*) FROM batteries)=1"
        + " AND EXISTS(SELECT 1 FROM batteries WHERE generation=1 AND started=0 AND first_sample=0)"
        + " AND EXISTS(SELECT 1 FROM capacity_state WHERE k=1 AND generation=1 AND seen=0 AND run=0 AND connection=0)",
        null) == 1;
  }

  // Only app-private staging IO is allowed during a transaction. Never access the document provider here.
  static void exportTo(SQLiteDatabase db, OutputStream out) throws IOException {
    db.beginTransactionNonExclusive();
    try {
      HistoryBackupFormat.Writer writer = new HistoryBackupFormat.Writer(out,
          (int)DatabaseUtils.queryNumEntries(db,"batteries"),
          (int)DatabaseUtils.queryNumEntries(db,"capacity_history"),
          (int)DatabaseUtils.queryNumEntries(db,"samples"));
      try (Cursor c = db.rawQuery("SELECT generation,started,first_sample FROM batteries ORDER BY generation",null)) {
        while (c.moveToNext()) writer.battery(c.getInt(0), c.getLong(1), c.getLong(2));
      }
      try (Cursor c = db.rawQuery("SELECT connection,generation,ts,span,mah FROM capacity_history ORDER BY connection",null)) {
        while (c.moveToNext()) writer.capacity(c.getLong(0), c.getInt(1), c.getLong(2), c.getInt(3), c.getDouble(4));
      }
      try (Cursor c = db.rawQuery("SELECT s.id,s.ts,s.session,s.pct,s.temp,s.mv,s.ua,s.plugged,s.status,"
          + "s.charge_uah,s.interactive,s.policy_allow,a.label FROM samples s LEFT JOIN accessories a "
          + "ON s.id=a.first_id AND s.ts=a.first_ts ORDER BY s.id",null)) {
        int[] row = new int[9];
        while (c.moveToNext()) {
          if (c.isNull(1) || c.isNull(2)) throw new HistoryBackupFormat.Invalid();
          for (int j=0; j<9; j++) row[j] = c.isNull(j+3) ? HistoryBackupFormat.MISSING : c.getInt(j+3);
          writer.sample(c.getLong(0), c.getLong(1), c.getLong(2), row, c.isNull(12) ? "" : c.getString(12));
        }
      }
      writer.finish();
      db.setTransactionSuccessful();
    } finally { db.endTransaction(); }
  }

  static void restore(SQLiteDatabase db, InputStream in, byte[] approved, boolean newBattery, long now)
      throws IOException {
    db.beginTransaction();
    try {
      if (!vacant(db)) throw new Occupied();
      try (SQLiteStatement insert = db.compileStatement(
          "INSERT INTO samples(id,ts,session,pct,temp,mv,ua,plugged,status,charge_uah,interactive,policy_allow)"
          + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?)")) {
        HistoryBackupFormat.Summary s = HistoryBackupFormat.read(in, new HistoryBackupFormat.Sink() {
          @Override public void battery(int gen, long start, long first) {
            if (gen > 1) db.execSQL("INSERT INTO batteries(generation,started,first_sample) VALUES(?,?,?)",
                new Object[]{gen,start,first});
          }
          @Override public void capacity(long connection, int gen, long time, int span, double mah) {
            db.execSQL("INSERT INTO capacity_history(connection,generation,ts,span,mah) VALUES(?,?,?,?,?)",
                new Object[]{connection,gen,time,span,mah});
          }
          @Override public void sample(long id, long time, long session, int[] fields, String label) {
            insert.clearBindings();
            insert.bindLong(1,id);
            insert.bindLong(2,time);
            insert.bindLong(3,session);
            for (int i=0; i<fields.length; i++)
              if (fields[i] != HistoryBackupFormat.MISSING) insert.bindLong(i+4,fields[i]);
            insert.executeInsert();
            if (!label.isEmpty()) db.execSQL("INSERT INTO accessories(first_id,first_ts,label) VALUES(?,?,?)",
                new Object[]{id,time,label});
          }
        });
        if (s.empty() || approved == null || !MessageDigest.isEqual(approved, s.digest))
          throw new HistoryBackupFormat.Invalid();
        if (newBattery) {
          if (s.groups >= HistoryBackupFormat.MAX_GROUPS) throw new HistoryBackupFormat.TooLarge();
          db.execSQL("INSERT INTO batteries(generation,started,first_sample) VALUES(?,?,?)",
              new Object[]{++s.groups, now, s.lastId + 1});
        }
        // No interrupted charging run, pending command, ownership or lease crosses an install.
        db.execSQL("UPDATE capacity_state SET generation=?,seen=?,previous_time=-1,segment=0,plug=-1,"
            + "connection=0,run=0,run_time=0 WHERE k=1",new Object[]{s.groups,s.lastId});
      }
      db.setTransactionSuccessful();
    } finally { db.endTransaction(); }
  }

  private HistoryBackupStore() {}
}
