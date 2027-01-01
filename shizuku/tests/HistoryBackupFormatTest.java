package io.local.rootward.shizuku;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.util.Arrays;

public final class HistoryBackupFormatTest {
  private static int rejected;
  static byte[] sample(int percent, String label) throws IOException {
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    HistoryBackupFormat.Writer w=new HistoryBackupFormat.Writer(out,2,1,3);
    w.battery(1,0,0); w.battery(2,501,7);
    w.capacity(3,1,500,23,4000.75);
    int[] v={percent,286,4010,-225000,1,2,1500000,HistoryBackupFormat.MISSING,1};
    w.sample(3,500,400,v,label); w.sample(7,502,450,v,""); w.sample(8,495,450,v,"");
    w.finish();
    return out.toByteArray();
  }
  static HistoryBackupFormat.Summary read(byte[] bytes) throws IOException {
    return HistoryBackupFormat.read(new ByteArrayInputStream(bytes),null);
  }
  static void check(boolean ok){if(!ok)throw new AssertionError();}
  static void reject(byte[] b) {
    try {read(b);throw new AssertionError("bad input accepted");}catch(IOException expected){rejected++;}
  }
  public static void main(String[] args) throws Exception {
    byte[] raw=sample(58,"线材, Cable · ①");
    HistoryBackupFormat.Summary s=read(raw);
    check(!s.csv && s.groups==2 && s.labels==1 && s.samples==3 && s.capacities==1 && s.lastId==8);
    for(int k=0;k<raw.length;k++) {byte[] bad=raw.clone();bad[k]^=1;reject(bad);}
    for(int k=0;k<raw.length;k++) reject(Arrays.copyOf(raw,k));
    reject(Arrays.copyOf(raw,raw.length+1));reject(sample(101,""));
    try {sample(50,"test\nspoof");throw new AssertionError();}catch(HistoryBackupFormat.Invalid expected){}
    byte[] huge=raw.clone();ByteBuffer.wrap(huge).putInt(16,Integer.MAX_VALUE);reject(huge);
    String head="unix_millis,sampling_segment,battery_percent,temperature_deci_c,battery_mV,battery_current_uA,android_plugged,android_status";
    String v="12345678,12345678,58,300,4201,-520000,2,2";
    String ext=head+",remaining_charge_uAh,android_interactive,policy_allow,estimated_battery_W\n";
    String csv=ext+v+",3500000,0,1,-2.18452\n";
    check(read(csv.getBytes("UTF-8")).csv);
    check(read(("\ufeff"+head+"\r\n"+v+"\r\n").getBytes("UTF-8")).samples==1);
    check(read((head+",remaining_charge_uAh,android_interactive\n"+v+",,1\n").getBytes("UTF-8")).samples==1);
    String capacity="battery_generation,replacement_unix_millis,segment_end_unix_millis,charge_level_span_pct,estimated_capacity_mAh\n1,,300,25,4021\n2,400,,,\n";
    check(read(capacity.getBytes("UTF-8")).capacities==1);
    for(String bad:new String[]{csv+"\n",csv.replace("58,","110,"),csv.replace("520000","bogus"),
        csv.replace("-2.18452","NaN"),capacity.replace("4021","Infinity"),head+"\n"+v+",42",head+"\n=wrong",head+"\n"+new String(new char[513]).replace('\0','9')})
      reject(bad.getBytes(StandardCharsets.UTF_8));
    System.out.println("PASS portable backup and CSV preview, "+rejected+" corrupt/truncated/malformed inputs rejected");
  }
}
