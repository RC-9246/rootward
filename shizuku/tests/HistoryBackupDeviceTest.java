package io.local.rootward.shizuku;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import java.io.*;

public final class HistoryBackupDeviceTest {
  static SQLiteDatabase fresh(){
    SQLiteDatabase db=SQLiteDatabase.create(null);
    db.execSQL("CREATE TABLE samples(id INTEGER PRIMARY KEY,ts INTEGER,session INTEGER,pct INTEGER,temp INTEGER,mv INTEGER,ua INTEGER,plugged INTEGER,status INTEGER,charge_uah INTEGER,interactive INTEGER)");
    LongTerm.create(db);
    return db;
  }
  static long count(SQLiteDatabase db,String sql){return DatabaseUtils.longForQuery(db,sql,null);}
  static void restore(SQLiteDatabase db,byte[] b,byte[] sig,boolean changed)throws Exception{
    HistoryBackupStore.restore(db,new ByteArrayInputStream(b),sig,changed,3000);
  }
  static void check(boolean ok){if(!ok)throw new AssertionError();}
  static byte[] export(SQLiteDatabase db)throws Exception{
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    HistoryBackupStore.exportTo(db,out);
    return out.toByteArray();
  }
  public static void main(String[] args)throws Exception{
    byte[] sample=HistoryBackupFormatTest.sample(58,"USB-C • 线材 A");
    byte[] sig=HistoryBackupFormatTest.read(sample).digest;
    try(SQLiteDatabase db=fresh()){
      for(byte[] bad:new byte[][]{HistoryBackupFormatTest.sample(59,"changed"),java.util.Arrays.copyOf(sample,sample.length-1)}) {
        try{restore(db,bad,sig,false);throw new AssertionError();}catch(IOException expected){}
        check(HistoryBackupStore.vacant(db));
      }
      restore(db,sample,sig,false);
      check(java.util.Arrays.equals(sample,export(db)));
      check(count(db,"SELECT count(*) FROM samples WHERE interactive IS NULL")==3);
      check(count(db,"SELECT generation FROM capacity_state")==2);
      try{restore(db,sample,sig,false);throw new AssertionError();}catch(HistoryBackupStore.Occupied expected){}
      check(java.util.Arrays.equals(sample,export(db)));
    }
    try(SQLiteDatabase db=fresh()){
      restore(db,sample,sig,true);
      check(count(db,"SELECT generation FROM capacity_state")==3);
      check(count(db,"SELECT first_sample FROM batteries WHERE generation=3")==9);
      db.execSQL("INSERT INTO samples(ts,session,pct,temp,plugged,status) VALUES(3100,3100,60,288,2,2)");
      LongTerm.consume(db);
      check(count(db,"SELECT seen FROM capacity_state")==9);
      check(count(db,"SELECT count(*) FROM capacity_history")==1);
    }
    try(SQLiteDatabase db=fresh()){
      db.execSQL("CREATE TRIGGER broken BEFORE INSERT ON samples WHEN NEW.id=8 BEGIN SELECT RAISE(ABORT,'synthetic write failure'); END");
      try {restore(db,sample,sig,false);throw new AssertionError();}catch(android.database.sqlite.SQLiteException expected){}
      check(HistoryBackupStore.vacant(db));
    }
    System.out.println("PASS Android SQLite backup byte round trip, generation split, missing screen state, duplicate refusal, TOCTOU and transaction rollback");
  }
}
