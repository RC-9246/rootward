#!/usr/bin/env python3
"""Runs real service and control entry points against isolated, in-memory Android test doubles.
No device, shell commands, application data or hardware are used. Requires JDK 17.
"""
import subprocess, tempfile
from pathlib import Path
import shutil, argparse
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--against", type=Path, default=Path(__file__).resolve().parents[1],
                    help="Use this shizuku source directory to compare substitutions across versions.")
options=parser.parse_args()
src = options.against / 'app/src/main/java/io/local/rootward/shizuku'
temporary = tempfile.TemporaryDirectory(prefix="rootward-guard-")
out = Path(temporary.name)
pkg = "io.local.rootward.shizuku"
def add(name, text):
    name = name.split('.')
    f=out.joinpath(*name).with_suffix('.java')
    f.parent.mkdir(parents=True,exist_ok=True)
    f.write_text('package '+'.'.join(name[:-1])+';\n'+text)
def source(name):
    f=src/(name+'.java')
    t=out/'io/local/rootward/shizuku'/(name+'.java')
    t.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(str(f),str(t))
for item in ('ShellLink WatchService RestoreWatch SmartOutlet ChargeSafety ResumeGuard ChargePhase HardwareCruise OutletPolicy BoostPlan BoostWindow DepartureTiming Reading AutomationSignal CareTile CruiseDriver ChargeBehaviour SystemBattery').split():
    source(item)
for item in ('BatteryProperties','TemperatureReading'):
    t=out/'io/local/rootward/analysis'/(item+'.java')
    t.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(str(src.parent/'analysis'/(item+'.java')),str(t))
climate=(src/'ClimatePlan.java').read_text()
cold=climate[climate.index('  private static int maximumWarm('):climate.index('  static String temperatureRange(')]+climate[climate.index('  static boolean cold('):climate.index('  static boolean coldNow(')]
alarm=climate[climate.index('  static long next('):climate.index('  static void show(')]
add(pkg+'.ClimatePlan','''import android.content.*; import android.app.AlarmManager;
final class ClimatePlan {
    static final String ALARM_OWNER="alarmOwnedUntil",ALARM_ENABLED="followSystemAlarm", USED="usedSystemAlarm";
'''+cold+alarm+'}')
add("android.content.SharedPreferences",'''import java.util.concurrent.*;
public class SharedPreferences {
    ConcurrentMap<String,Object> p=new ConcurrentHashMap<>();
    public int getInt(String k,int d){return (int)p.getOrDefault(k,d);}
    public boolean getBoolean(String k,boolean d){return (boolean)p.getOrDefault(k,d);}
    public long getLong(String k,long d){return (long)p.getOrDefault(k,d);}
    public String getString(String k,String d){return (String)p.getOrDefault(k,d);}
    public boolean contains(String k){return p.containsKey(k);}
    public Editor edit(){return new Editor();}
    public class Editor {
        public Editor putInt(String k,int v){p.put(k,v);return this;}
        public Editor putBoolean(String k,boolean v){p.put(k,v);return this;}
        public Editor putLong(String k,long v){p.put(k,v);return this;}
        public Editor putString(String k,String v){p.put(k,v);return this;}
        public Editor remove(String k){p.remove(k);return this;}
        public Editor clear(){p.clear();return this;}
        public boolean commit(){return true;}
        public void apply(){}
    }
}''')
add('android.content.Context','''import android.app.*;
import android.os.*;
public class Context {
    public static SharedPreferences policy = new SharedPreferences(),outlet=new SharedPreferences();
    public static NotificationManager nm = new NotificationManager();
    public static Intent battery; public static boolean deniedBattery;
    public static java.util.function.Supplier<Intent> next;
    public static final String BATTERY_SERVICE="battery";
    public static final int RECEIVER_EXPORTED=1,RECEIVER_NOT_EXPORTED=2;
    public SharedPreferences getSharedPreferences(String name,int flags){return name.equals("home_assistant")?outlet:policy;}
    public Object getSystemService(String s){return new BatteryManager();}
    public <T>T getSystemService(Class<T> token){if(token==AlarmManager.class)return token.cast(AlarmManager.available?new AlarmManager():null);return token.cast(token==PowerManager.class?new PowerManager():nm);}
    public Context getApplicationContext(){return this;}
    public Object getContentResolver(){return null;}
    public static String applicationId="io.local.rootward.shizuku";
    public String getPackageName(){return applicationId;}
    public void sendBroadcast(Intent intent){}
    public void unregisterReceiver(BroadcastReceiver r){}
    public Intent registerReceiver(BroadcastReceiver r,IntentFilter f){if(deniedBattery)throw new SecurityException();return next==null?battery:next.get();}
    public Intent registerReceiver(BroadcastReceiver r,IntentFilter f,int flags){return battery;}
}''')
add('android.content.Intent','''import java.util.*;
public class Intent {
    public String action;
    public static final String ACTION_BOOT_COMPLETED="boot",ACTION_MY_PACKAGE_REPLACED="upgrade";
    public static final String ACTION_TIME_CHANGED="clock", ACTION_TIMEZONE_CHANGED="zone", ACTION_DATE_CHANGED="date";
    public static final String ACTION_BATTERY_CHANGED="battery",ACTION_SCREEN_ON="on",ACTION_SCREEN_OFF="off";
    public static final int FLAG_ACTIVITY_NEW_TASK=1,FLAG_ACTIVITY_CLEAR_TOP=2,FLAG_ACTIVITY_SINGLE_TOP=4;
    Map<String,Object> extras=new HashMap<>();
    public Intent(String action){this.action=action;}
    public Intent(Context c,Class<?> t){}
    public Intent setAction(String a){action=a;return this;}
    public String getAction(){return action;}
    public Intent setPackage(String p){return this;}
    public Intent addFlags(int f){return this;}
    public Intent put(String k,Object v){extras.put(k,v);return this;}
    public int getIntExtra(String k,int d){return (int)extras.getOrDefault(k,d);}
    public boolean getBooleanExtra(String k,boolean d){return (boolean)extras.getOrDefault(k,d);}
}''')
add('android.content.IntentFilter','public class IntentFilter { public IntentFilter(String s){} public void addAction(String s){} }')
add('android.content.BroadcastReceiver','public abstract class BroadcastReceiver { public abstract void onReceive(Context c,Intent i); }')
add('android.content.ContentProvider','''import android.database.*;import android.net.Uri;
public abstract class ContentProvider {
    public static String caller="tester";
    public String getCallingPackage(){return caller;}
    public Context getContext(){return new Context();}
    public abstract Cursor query(Uri u,String[] p,String s,String[] a,String o);
    public abstract boolean onCreate();
    public abstract String getType(Uri u);
    public abstract Uri insert(Uri u,ContentValues v);
    public abstract int update(Uri u,ContentValues v,String w,String[] args);
    public abstract int delete(Uri u,String w,String[] args);
}''')
add('android.content.ContentValues','public class ContentValues{}')
add('android.database.sqlite.SQLiteException','public class SQLiteException extends RuntimeException {}')
add('android.database.Cursor','public interface Cursor{}')
add('android.database.MatrixCursor','''import java.util.*;
public class MatrixCursor implements Cursor {
    public List<Object> values=new ArrayList<>();
    public MatrixCursor(String[] c,int rows){}
    public RowBuilder newRow(){return new RowBuilder();}
    public class RowBuilder{ public void add(Object value){values.add(value);} }
}''')
add('android.net.Uri','''public final class Uri {
    private final String value;
    private Uri(String v){value=v;}
    public static Uri parse(String v){return new Uri(v);}
    public boolean equals(Object o){return o instanceof Uri && value.equals(((Uri)o).value);}
    public int hashCode(){return value.hashCode();}
}''')
add('android.content.ComponentName','public class ComponentName { public ComponentName(Context c, Class<?> k){} }')
add('android.content.ServiceConnection','public interface ServiceConnection {void onServiceConnected(ComponentName name,android.os.IBinder binder);void onServiceDisconnected(ComponentName name);}')
add('android.app.Notification','''public class Notification {
    public String title="",text="";
    public static class BigTextStyle {public BigTextStyle bigText(String text){return this;}}
    public static class Builder {
        Notification n=new Notification();
        public Builder setContentTitle(String t){n.title=t;return this;}
        public Builder setContentText(String t){n.text=t;return this;}
        public Builder setSmallIcon(int i){return this;}
        public Builder setOngoing(boolean b){return this;}
        public Builder setOnlyAlertOnce(boolean b){return this;}
        public Builder setAutoCancel(boolean b){return this;}
        public Builder setStyle(BigTextStyle s){return this;}
        public Builder setContentIntent(PendingIntent i){return this;}
        public Builder addAction(int i,String s,PendingIntent p){return this;}
        public Notification build(){return n;}
    }
}''')
add('android.app.NotificationManager','''public class NotificationManager {
    public java.util.Map<Integer,Notification> posted=new java.util.concurrent.ConcurrentHashMap<>();
    public boolean denied;public void notify(int id, Notification n){if(denied)throw new SecurityException();posted.put(id,n);}
    public void cancel(int id){posted.remove(id);}
    public boolean areNotificationsEnabled(){return true;}
    public Object getNotificationChannel(String key){return this;}
}''')
add('android.app.Service','''import android.content.*;
public abstract class Service extends Context {
    public static int START_NOT_STICKY=0,START_STICKY=1,STOP_FOREGROUND_REMOVE=2;
    public void onCreate(){}
    public void onDestroy(){}
    public abstract int onStartCommand(Intent i,int flags,int id);
    public abstract android.os.IBinder onBind(Intent i);
    public void stopSelf(int id){}
    public void startForeground(int id, Notification n){nm.notify(id,n);}
    public void stopForeground(int x){}
}''')
add('android.app.PendingIntent','''public class PendingIntent {
    public static int FLAG_UPDATE_CURRENT=1,FLAG_IMMUTABLE=2;
    public static PendingIntent getActivity(Object...args){return new PendingIntent();}
    public static PendingIntent getService(Object...args){return new PendingIntent();}
}''')
add('android.app.AlarmManager','''public class AlarmManager {
    public static final String ACTION_NEXT_ALARM_CLOCK_CHANGED="alarm";
    public static boolean available=true, denied=false;
    public static long trigger;
    public static class AlarmClockInfo { public long getTriggerTime(){return trigger;} }
    public AlarmClockInfo getNextAlarmClock(){
        if (denied) throw new SecurityException("synthetic alarm access denied");
        return trigger==0 ? null : new AlarmClockInfo();
    }
}''')
add('android.util.Log','public class Log { public static int w(String tag,String message,Throwable error){return 0;} }')
add('android.R','public class R { public static class drawable {public static final int ic_lock_idle_charging=1,ic_menu_close_clear_cancel=2;} }')
add('android.os.Looper','public class Looper { public static Looper getMainLooper(){return new Looper();}}')
add('android.os.Handler','''public class Handler {
    public Handler(Looper l){}
    public boolean post(Runnable r){r.run();return true;}
    public void postDelayed(Runnable r,long delay){}
    public void removeCallbacks(Runnable r){}
}''')
add('android.os.Build','public class Build {public static class VERSION{public static int SDK_INT=36;}}')
add('android.os.HandlerThread','public class HandlerThread {public HandlerThread(String s){} public void start(){} public Looper getLooper(){return new Looper();} public void quitSafely(){} }')
add('android.os.SystemClock','public class SystemClock {public static long elapsed=100000;public static long elapsedRealtime(){return elapsed;}}')
add('android.os.IBinder','public class IBinder {public boolean pingBinder(){return true;}}')
add('android.os.RemoteException','public class RemoteException extends Exception {}')
add('android.os.Bundle','''public class Bundle {
    public void putInt(String name,int value){}
    public String id;public int mode;
    public int getInt(String key,int def){return mode;}
    public String getString(String key,String def){return id;}
    public String getString(String key){return id;}
    public Bundle getBundle(String key){return null;}
}''')
add('android.provider.Settings','public class Settings {public static class Global {public static String BOOT_COUNT="count"; public static int getInt(Object c,String s,int d){return 8;}}}')
add('android.os.PowerManager','public class PowerManager {public static boolean denied;public boolean isInteractive(){if(denied)throw new SecurityException();return false;}}')
add('android.os.BatteryManager','''public class BatteryManager {
    public static final String EXTRA_TEMPERATURE="temperature",EXTRA_HEALTH="health",EXTRA_CYCLE_COUNT="cycles",EXTRA_PRESENT="present";
    public static final int BATTERY_STATUS_CHARGING=2,BATTERY_HEALTH_UNKNOWN=1,BATTERY_HEALTH_GOOD=2,BATTERY_HEALTH_OVERHEAT=3,
        BATTERY_HEALTH_DEAD=4,BATTERY_HEALTH_OVER_VOLTAGE=5,BATTERY_HEALTH_UNSPECIFIED_FAILURE=6,BATTERY_HEALTH_COLD=7,
        BATTERY_PROPERTY_CHARGE_COUNTER=1,BATTERY_PROPERTY_CURRENT_NOW=2;
    public static boolean deniedProperty, deniedEta; public long getLongProperty(int p){if(deniedProperty)throw new SecurityException();return Long.MIN_VALUE;}
    public long computeChargeTimeRemaining(){if(deniedEta)throw new SecurityException();return -1;}
}''')
add('android.service.quicksettings.Tile','''public class Tile {
    public static int STATE_ACTIVE=1,STATE_INACTIVE=0;
    public String label,subtitle,description;
    public void setState(int s){}
    public void setLabel(String s){label=s;}
    public void setSubtitle(String s){subtitle=s;}
    public void setContentDescription(String s){description=s;}
    public void updateTile(){}
}''')
add('android.service.quicksettings.TileService','''public class TileService extends android.content.Context {
    public Tile tile=new Tile();
    public Tile getQsTile(){return tile;}
    public void onStartListening(){}
    public void onStopListening(){}
    public void onClick(){}
    public boolean isLocked(){return false;}
    public void unlockAndRun(Runnable r){r.run();}
    public void startActivityAndCollapse(Object o){}
}''')
add("io.github.rootleaf.ui.CareLanguage",'''import android.content.*;
public class CareLanguage {
    public static boolean en=false;
    public static boolean english(Context c){return en;}
    public static String text(Context c,String zh,String english){return en?english:zh;}
}''')
add("io.github.rootleaf.ui.ThemePack",'public class ThemePack {public static final String APPEARANCE_CHANGED="style";}')
add('rikka.shizuku.Shizuku','''import android.os.*;
import android.content.*;
public class Shizuku {
    public interface OnBinderReceivedListener {void received();}
    public interface OnBinderDeadListener {void dead();}
    public interface OnRequestPermissionResultListener {void result(int i,int v);}
    public static int getVersion(){return 14;}
    public static void requestPermission(int code){}
    public static void addBinderReceivedListenerSticky(OnBinderReceivedListener l,Handler h){}
    public static void addBinderDeadListener(OnBinderDeadListener l,Handler h){}
    public static void addRequestPermissionResultListener(OnRequestPermissionResultListener l){}
    public static void removeBinderReceivedListener(OnBinderReceivedListener l){}
    public static void removeBinderDeadListener(OnBinderDeadListener l){}
    public static void removeRequestPermissionResultListener(OnRequestPermissionResultListener l){}
    public static IBinder server=new IBinder();
    public static int uid=2000;
    public static int getUid(){return uid;}
    public static IBinder getBinder(){return server;}
    public static boolean pingBinder(){return server!=null&&server.pingBinder();}
    public static class UserServiceArgs{
        public UserServiceArgs(ComponentName n){}
        public UserServiceArgs tag(String s){return this;}
        public UserServiceArgs version(int i){return this;}
        public UserServiceArgs daemon(boolean b){return this;}
        public UserServiceArgs processNameSuffix(String s){return this;}
    }
    public static void bindUserService(UserServiceArgs a, ServiceConnection s){s.onServiceConnected(null,new IBinder());}
    public static void unbindUserService(UserServiceArgs a, ServiceConnection s,boolean b){}
}''')
add(pkg+'.Dependencies','''import android.app.*;
import android.content.*;
import android.os.*;
import rikka.shizuku.Shizuku;
class ObserverApp {
    static boolean authorized=true;
    static SharedPreferences prefs(Context c){return Context.policy;}
    static boolean shellPermission(){return authorized;}
}
class BatteryReader{}
class NativeLimits {static final int READ=0;}
class NativeLimitJournal {
    interface Driver {Bundle call(int side,int value)throws RemoteException;}
    static Bundle transact(Context c,Bundle b,int side,int value,boolean undo,Driver driver)throws RemoteException{return null;}
}
class IBatteryReader {
    static Runnable diagnosticHook;
    Bundle readDiagnostics()throws RemoteException{if(diagnosticHook!=null)diagnosticHook.run();Bundle b=new Bundle();b.id="health report";return b;}
    String nightWakeStats()throws RemoteException{return "";}
    String appBatteryUsage()throws RemoteException{return "";}
    Bundle oemPolicy(Object...params)throws RemoteException{return null;}
    Bundle nativeLimit(Object...params)throws RemoteException{return null;}
    static String id="battery0";
    static int mode=2,writes=0;
    static boolean unconfirmed=false, swapOnRead=false, swapAfterWrite=false, differentId=false;
    IBinder asBinder(){return new IBinder();}
    static class Stub {static IBatteryReader asInterface(IBinder value){return new IBatteryReader();}}
    Bundle chargeMode(String expected,int action) {
        if(action!=0) {
            if(!id.equals(expected)||expected.isEmpty())throw new AssertionError("battery mismatch");
            writes++;
            mode=unconfirmed?5:(action==2?1:2);
            if(swapAfterWrite) Shizuku.server=new IBinder();
        } else if(swapOnRead) Shizuku.server=new IBinder();
        Bundle b=new Bundle();b.mode=mode;b.id=action!=0&&differentId?"battery9":id;return b;
    }
}
class WatchNotices {
    static Notification.Builder builder(Context c,String s){return new Notification.Builder();}
    static int started;
    static boolean restricted;
    static void start(Context c,Intent i){started++; if(restricted) throw new SecurityException();}
    static void ensureChannels(Context c){}
}

class MainActivity{}
class DeparturePace {static long lead(SharedPreferences p,int level,int target,long now){return 0;}void sample(SharedPreferences p,long t,int l,int plug,boolean a){}}
class Archive {
    static boolean failed;
    static int recorded;
    Archive(Context c){}
    void record(Reading r,long segment,boolean allowed){
        if (failed) throw new android.database.sqlite.SQLiteException();
        recorded++;
    }
    void close(){}
}
class CareEvents {
    static void action(Context c,String k,String text){}
    static void system(Context c,long segment,Reading r){}
    static void record(Object...args){}
}
class CareEvent {static Object policy(Object...args){return null;}}
class CareWidget {static void refresh(Context c){}static int samples;static void refreshSampled(Context c,Reading r){samples++;}}
class WeeklyPlan {static String FROM_RULE="fromRule"; static SharedPreferences.Editor disable(SharedPreferences.Editor e){return e;}static void observe(Object... args){}}
class DeparturePlan {static String END="departureEnd",TARGET="target",OWNER="owner";static void observe(Object... args){}}
class ObservedCycle {static void sample(Object... args){}}
class OutletSecret {static String open(String s){return s;}static String seal(String s){return s;}}
class OutletNetwork {static boolean missing(Context c){return false;}}
interface OutletClient {HaSwitch.State read(); void set(boolean on); boolean confirms(HaSwitch.State a,HaSwitch.State b,boolean on);}
class HaSwitch implements OutletClient {
    static String mode="off",changed="ours";
    static boolean confirm=true, drop=false;
    static int writes,requestedOn;
    static Runnable readHook;
    String origin="",entity="";
    HaSwitch(String a,String b,String c){}
    public State read(){if(readHook!=null)readHook.run();return new State(mode,changed);}
    public void set(boolean on){writes++;if(on)requestedOn++;if(drop)return;mode=on?"on":"off";changed="after"+writes;}
    public boolean confirms(State first,State last,boolean on){return confirm&&last.mode.equals(on?"on":"off")&&!first.changed.equals(last.changed);}
    static class State {
        String mode,changed,meter="";
        State(String s,String c){mode=s;changed=c;}
        boolean known(){return mode.equals("on")||mode.equals("off");}
    }
}
class ShellyPlug extends HaSwitch {ShellyPlug(String a,String b,String c){super(a,b,c);}String verify(){return "switch";}}
''')

add('android.app.Activity','public class Activity extends android.content.Context{}')
add('android.content.pm.PackageManager','public class PackageManager {public static int PERMISSION_GRANTED=0;}')
add('io.local.rootward.analysis.DeviceDiagnostics','public class DeviceDiagnostics {public interface Result {void accept(String s);}}')

add(pkg+'.SafetyHarness','''import android.app.*;
import android.content.*;
import android.os.*;
import android.database.*;
import io.github.rootleaf.ui.CareLanguage;
import rikka.shizuku.Shizuku;
import java.util.concurrent.*;
import java.lang.reflect.*;
public final class SafetyHarness {
    static WatchService ws;
    static SharedPreferences p=Context.policy,o=Context.outlet;
    static int checked;
    static void check(boolean b,String scenario){if(!b)throw new AssertionError(scenario);checked++;}
    static void reset() {
        Context.next=null;
        Context.nm.posted.clear();
        p.edit().clear().putBoolean("watch",true).putInt("phase",1)
            .putString("automationPackage","tester").apply();
        o.edit().clear().apply();
        Context.battery=sample(50,300,2);
        HaSwitch.mode="off";HaSwitch.changed="ours";HaSwitch.writes=HaSwitch.requestedOn=0;
        HaSwitch.confirm=true;HaSwitch.drop=false;HaSwitch.readHook=null;
        IBatteryReader.differentId=false;CareWidget.samples=0;Archive.failed=false;Archive.recorded=0;
        IBatteryReader.id="battery0";IBatteryReader.mode=2;IBatteryReader.writes=0;
        IBatteryReader.swapOnRead=IBatteryReader.swapAfterWrite=IBatteryReader.unconfirmed=false;
        Shizuku.server=new IBinder();Shizuku.uid=2000;ObserverApp.authorized=true;
        CareLanguage.en=false;
        ws=new WatchService();ws.onCreate();
    }
    static Intent sample(int level,int temp,int health) {
        return new Intent("battery").put("level",level).put("scale",100).put("temperature",temp).put("health",health);
    }
    static void tick(Intent battery) {
        Context.battery=battery;ws.onStartCommand(new Intent("sample"),0,3);
    }
    static String notice(int id){
        Notification n=Context.nm.posted.get(id);
        return n==null?"":n.title+" "+n.text;
    }
    static void providerIds(){
        String stable=Context.applicationId, preview=stable+".preview";
        try {
            for (String id:new String[]{stable,preview}){
                Context.applicationId=id;
                AutomationSignal provider=new AutomationSignal();
                android.net.Uri own=android.net.Uri.parse("content://"+id+".automation/v1/state");
                String other=id.equals(stable)?preview:stable;
                android.net.Uri cross=android.net.Uri.parse("content://"+other+".automation/v1/state");
                check(provider.getType(own)!=null,"provider recognizes this edition");
                check(provider.getType(cross)==null,"provider ignores the other edition");
                try {
                    provider.query(cross,null,null,null,null);
                    throw new AssertionError("cross-edition query");
                } catch(IllegalArgumentException expected) {check(true,"wrong authority rejected");}
            }
        } finally { Context.applicationId=stable; }
    }
    static String signal(){
        MatrixCursor r=(MatrixCursor)new AutomationSignal().query(android.net.Uri.parse("content://"+Context.applicationId+".automation/v1/state"),null,null,null,null);
        return r.values.isEmpty()?"":(String)r.values.get(0);
    }
    static String tile(){
        CareTile t=new CareTile();t.onStartListening();String s=t.tile.subtitle;t.onStopListening();return s;
    }
    static String recover() throws Exception{
        CountDownLatch latch=new CountDownLatch(1);
        String[] out={""};SmartOutlet.check(ws,true,s->{out[0]=s;latch.countDown();});
        if(!latch.await(3,TimeUnit.SECONDS)) throw new AssertionError("manual outlet request blocked");
        return out[0];
    }
    static void stopOutlet() throws Exception{
        CountDownLatch latch=new CountDownLatch(1);
        SmartOutlet.stop(ws,latch::countDown);
        if(!latch.await(3,TimeUnit.SECONDS)) throw new AssertionError("outlet stop blocked");
    }
    static void owner(){
        o.edit().putBoolean("active",true).putString("owner","ours").apply();
    }
    static void driverOwner() {
        p.edit().putBoolean("cruiseOwned",true).putString("cruiseBoot","boot-8").putString("cruiseBattery","battery0").apply();
    }
    static void flush(ShellLink sl) throws Exception {
        Field f=ShellLink.class.getDeclaredField("worker");f.setAccessible(true);
        ExecutorService e=(ExecutorService)f.get(sl);
        e.submit(()->{}).get(3,TimeUnit.SECONDS);
    }
    static int errors;
    static void scenario(String name,boolean ok){
        System.out.println((ok?"PASS ":"FAIL ")+name);
        if(!ok)errors++;
        checked++;
    }
    static void scenarios() throws Exception{
        reset();tick(sample(50,300,2));Context.battery=sample(60,400,2);signal();
        Context.battery=sample(60,390,2);
        scenario("40C to 39C between service callbacks must not re-authorize",signal().equals("pause"));
        reset();tick(sample(50,300,2));Context.battery=sample(75,310,2);signal();
        Context.battery=sample(60,310,2);
        scenario("upper threshold observed by client, then replug at 60%",!signal().equals("allow"));
        reset();tick(sample(50,310,2));p.edit().putInt("high",60).apply();
        scenario("previous allow cannot carry obsolete limits",!signal().equals("allow"));
        reset();tick(sample(50,310,2));Context.battery=sample(50,310,3);signal();Context.battery=sample(50,310,1);
        scenario("health fault seen by client stays latched after unknown",signal().equals("pause"));
        reset();p.edit().putInt("high",125).apply();tick(sample(20,310,2));
        scenario("invalid stored threshold cannot allow charge",!signal().equals("allow"));
        reset();p.edit().putBoolean("followSystemAlarm",true).apply();
        AlarmManager.trigger=System.currentTimeMillis()+120000;tick(sample(63,305,2));
        boolean opened=notice(36).contains("请接入电源");
        AlarmManager.trigger=0;tick(sample(63,305,2));
        scenario("alarm cleared must retract old connect notification",opened&&!notice(36).contains("请接入电源"));
        reset();owner();HaSwitch.drop=true;stopOutlet();stopOutlet();
        scenario("lost ON acknowledgement cannot replay on duplicate stop",HaSwitch.requestedOn==1);
        reset();driverOwner();IBatteryReader.differentId=true;ws.onStartCommand(new Intent("stop"),0,4);
        scenario("mismatched returned battery identity is not a release",p.getBoolean("cruiseUncertain",false)||p.getBoolean("cruiseOwned",false));
        reset();driverOwner();IBatteryReader.unconfirmed=true;ws.onStartCommand(new Intent("stop"),0,4);
        IBatteryReader.mode=2;IBatteryReader.unconfirmed=false;ws.onStartCommand(new Intent("stop"),0,5);
        scenario("lost driver acknowledgement cannot replay on duplicate stop",IBatteryReader.writes==1);
        reset();driverOwner();p.edit().putString("cruiseBoot","boot-6").apply();
        ws.onStartCommand(new Intent("stop"),0,4);
        scenario("previous boot ownership cannot release a new hold",IBatteryReader.writes==0&&p.getBoolean("cruiseUncertain",false));
        reset();driverOwner();ObserverApp.authorized=false;
        ws.onStartCommand(new Intent("stop"),0,4);
        scenario("revoked Shizuku permission blocks stale release",IBatteryReader.writes==0&&p.getBoolean("cruiseOwned",false));
        for(int i=0;i<4;i++){
            reset();
            PowerManager.denied=i==0; BatteryManager.deniedProperty=i==1;
            BatteryManager.deniedEta=i==2; Context.deniedBattery=i==3;
            boolean ok=false;
            try {
                Reading r=Reading.now(ws);
                if(i==0)ok=r!=null&&!Reading.class.getDeclaredField("interactiveKnown").getBoolean(r);
                if(i==1)ok=r!=null&&r.current==null&&r.chargeUah==Integer.MIN_VALUE;
                if(i==2)ok=r!=null&&r.fullMs==-1;
                if(i==3){tick(sample(50,320,2));ok=r==null&&!signal().equals("allow");}
            } catch(ReflectiveOperationException|RuntimeException unavailable){}
            scenario("sensor exception fallback "+new String[]{"screen","counter/current","ETA","battery intent"}[i],ok);
        }
        Context.deniedBattery=false;
        reset();RestoreWatch boot=new RestoreWatch();WatchNotices.started=0;
        p.edit().putBoolean("watch",false).apply();
        boot.onReceive(ws,new Intent(Intent.ACTION_BOOT_COMPLETED));
        scenario("no restart without prior opt-in",WatchNotices.started==0);
        p.edit().putBoolean("watch",true).apply();
        boot.onReceive(ws,new Intent("unrelated"));
        boot.onReceive(ws,new Intent(Intent.ACTION_BOOT_COMPLETED));
        boot.onReceive(ws,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        scenario("boot and package replacement restart only opted-in monitoring",WatchNotices.started==2);
        WatchNotices.restricted=true;
        Context.nm.notify(36,new Notification());
        boot.onReceive(ws,new Intent(Intent.ACTION_BOOT_COMPLETED));
        scenario("restricted restart retracts expired advice and retains opt-in",
            !Context.nm.posted.containsKey(36)&&!notice(35).isEmpty()&&p.getBoolean("watch",false));
        Context.nm.denied=true;boolean handled=true;
        try{boot.onReceive(ws,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));}
        catch(SecurityException err){handled=false;}
        scenario("notification revocation during restart handled",handled);
        Context.nm.denied=false;WatchNotices.restricted=false;
        reset();Archive.failed=true;boolean isolated=true;
        try{tick(sample(40,300,2));}catch(android.database.sqlite.SQLiteException err){isolated=false;}
        Archive.failed=false;tick(sample(75,420,2));
        scenario("storage failure leaves protection alive and next sample writable",isolated&&Archive.recorded==1&&signal().equals("pause"));
        reset();for(int i=0;i<80;i++)tick(sample(53,305,2));
        int duplicates=CareWidget.samples;tick(sample(53,405,2));
        scenario("80 identical samples issue "+duplicates+" widget updates; thermal change refreshes immediately",duplicates==1&&CareWidget.samples==2);
        if(errors>0)throw new AssertionError("scenario regressions: "+errors);
    }
    static void test() throws Exception{
        scenarios();

        reset();tick(sample(50,400,2));
        check(p.getBoolean("thermal",false),"new hot latch");
        check(notice(32).contains("等待")&&!notice(32).contains("接电或手动恢复"),notice(32));
        check(signal().equals("pause"),"new hot hold signal");
        check(tile().contains("高温保护"),tile());
        tick(sample(50,381,2));
        check(!notice(32).contains("接电或手动恢复"),"retain heat hold after partial cooldown");
        tick(sample(50,380,2));
        check(notice(32).contains("接电或手动恢复"),"deferred lower alert after full cooldown: "+notice(32));
        check(signal().equals("allow"),"cooled down");
        tick(sample(50,300,3));
        check(notice(32).isEmpty()&&signal().equals("pause"),"cancel stale lower alert on health fault");
        tick(sample(50,300,1));
        check(signal().equals("pause") && p.getBoolean(Reading.HEALTH_HOLD,false),"unknown after health fault");
        tick(sample(50,300,2));
        check(signal().equals("allow")&&!p.getBoolean(Reading.HEALTH_HOLD,true),"clear only after GOOD");
        tick(null);check(!signal().equals("allow")&&!AutomationSignal.observedAllow(),"absent battery");
        reset();p.edit().putBoolean("coldEnabled",true).apply();
        tick(sample(50,50,2));
        check(notice(32).contains("回温")&&tile().contains("低温保护"),"cold entry");
        tick(sample(50,79,2));check(signal().equals("pause"),"cold hysteresis");
        tick(sample(50,80,2));check(signal().equals("allow")&&notice(32).contains("接电或手动恢复"),"warm recovery");
        reset();CareLanguage.en=true;tick(sample(49,-9999,2));
        check(notice(32).contains("temperature")&&!notice(32).contains("Plug in"),notice(32));
        check(tile().contains("No temperature"),"English tile "+tile());
        tick(sample(49,300,2));check(signal().equals("allow"),"fresh policy allow");
        Context.battery=sample(75,300,2);check(signal().equals("pause"),"revoke old allow on upper threshold");
        Context.battery=sample(50,400,2);check(signal().equals("pause"),"revoke old allow on heat");
        Context.battery=sample(50,300,1);check(signal().equals("unknown"),"unknown health");
        Context.battery=null;check(!signal().equals("allow"),"loss of data cannot clear the heat latch");
        tick(sample(50,300,2));check(signal().equals("allow"),"fresh good data after cooling");
        Context.battery=null;check(signal().equals("unknown"),"revoke old allow on missing battery");
        Context.battery=sample(50,300,2);
        SystemClock.elapsed+=151000;check(signal().isEmpty(),"stale policy");
        reset();BoostPlan.save(p,System.currentTimeMillis()-5000);tick(sample(65,300,2));
        check(signal().equals("allow")&&notice(36).contains("已到预约补电时间"),"scheduled top-up");
        Context.battery=sample(65,410,2);check(signal().equals("pause"),"hot scheduled top-up");
        tick(sample(65,410,2));check(!notice(36).contains("请接入电源"),"stale boost prompt");
        tick(sample(65,380,2));check(signal().equals("allow"),"cool appointment");
        p.edit().putLong(ClimatePlan.ALARM_OWNER,System.currentTimeMillis()+60000).apply();
        check(signal().isEmpty()&&!tile().contains("预约目标"),"invalid alarm");
        for (int i=0; i<3; i++) {
            reset();
            p.edit().putBoolean("followSystemAlarm",true).apply();
            AlarmManager.trigger=System.currentTimeMillis()+60000;
            tick(sample(65,310,2));
            check(ClimatePlan.validAlarm(ws,p) && p.getLong(ClimatePlan.ALARM_OWNER,0)==AlarmManager.trigger,"alarm claimed");
            AlarmManager.denied=i==0;
            AlarmManager.available=i!=1;
            if(i==2) AlarmManager.trigger=0;
            check(!ClimatePlan.validAlarm(ws,p),"missing or denied alarm cannot be used");
            tick(sample(65,410,2));
            check(signal().equals("pause") && p.getBoolean("thermal",false),"thermal checks continue on unavailable alarm");
            check(BoostPlan.start(p)==0 && !p.contains(ClimatePlan.ALARM_OWNER),"invalidated alarm released");
            AlarmManager.denied=false;
            AlarmManager.available=true;
            AlarmManager.trigger=0;
        }
        providerIds();
        System.out.println("WatchService.onStartCommand + CareTile + AutomationSignal.query passed "+checked+" assertions");
        Intent[] unsafe={sample(50,400,2),sample(50,300,1),sample(50,300,3),sample(50,300,4),sample(50,300,5),
            sample(50,300,6),sample(50,300,7),sample(-1,300,2),sample(50,-9999,2),sample(50,1501,2),
            sample(50,Integer.MIN_VALUE,2),sample(50,300,2).put("present",false),null};
        for(int i=0;i<unsafe.length;i++){
            reset();owner();p.edit().putBoolean("watch",false).apply();Context.battery=unsafe[i];
            stopOutlet();
            check(HaSwitch.writes==0&&o.getString("owner","").equals("ours"),"no auto resume "+i);
            String msg=recover();
            check(HaSwitch.writes==0&&o.getString("owner","").equals("ours"),"no manual repower "+i+" "+msg);
        }
        reset();owner();p.edit().putBoolean("watch",false).putBoolean("thermal",true).apply();
        Context.battery=sample(50,390,2);stopOutlet();
        check(HaSwitch.writes==0,"no power before cooling");
        Context.battery=sample(50,380,2);recover();
        check(HaSwitch.requestedOn==1&&o.getString("owner","").isEmpty(),"manual recovery after cooling");
        reset();owner();p.edit().putBoolean("watch",false).apply();stopOutlet();
        check(HaSwitch.requestedOn==1&&o.getString("owner","").isEmpty(),"confirmed safe release on stop");
        reset();owner();HaSwitch.changed="not-ours";stopOutlet();
        check(HaSwitch.writes==0&&o.getString("owner","").isEmpty(),"ownership mismatch");
        reset();owner();o.edit().putBoolean("active",false).apply();HaSwitch.confirm=false;String msg=recover();
        check(HaSwitch.requestedOn==1&&!o.getString("owner","").isEmpty()&&msg.contains("尚未确认"),"no success without readback: "+msg);
        reset();owner();HaSwitch.readHook=()->Context.battery=sample(50,401,2);stopOutlet();
        check(HaSwitch.writes==0,"heat while awaiting outlet read");
        reset();owner();p.edit().putBoolean("coldEnabled",true).putBoolean("coldHeld",true).apply();
        Context.battery=sample(50,79,2);stopOutlet();recover();
        check(HaSwitch.writes==0,"cold block on stop and manual");
        Context.battery=sample(50,80,2);recover();check(HaSwitch.requestedOn==1,"manually recover after cold");
        for (boolean running : new boolean[]{false,true}) {
            reset();owner();o.edit().putBoolean("active",false).apply();WatchService.running=running;
            Context.battery=sample(50,400,2);recover();
            Context.battery=sample(50,390,2);recover();
            check(HaSwitch.writes==0 && p.getBoolean("thermal",false),"latch between ticks or after refused restart");
            if(running) {
                tick(sample(50,390,2));
                check(!notice(33).isEmpty(),"thermal notice after an out-of-band observation");
            }
            Context.battery=sample(50,380,2);recover();
            check(HaSwitch.requestedOn==1,"manual recovery after cooling");
            reset();WatchService.running=running;
            Context.battery=sample(50,300,3);ChargeSafety.checkForAction(p,Reading.now(ws));
            Context.battery=sample(50,300,1);
            check(!ChargeSafety.checkForAction(p,Reading.now(ws)).canReleaseToSystem(),"unknown after fault between ticks");
        }
        reset();owner();p.edit().putBoolean("watch",false).apply();
        Context.battery=sample(50,410,2);stopOutlet();
        Context.battery=sample(50,390,2);recover();
        check(HaSwitch.writes==0,"standalone heat hysteresis after stop");
        Context.battery=sample(50,380,2);recover();
        check(HaSwitch.requestedOn==1,"standalone heat recovery");
        reset();owner();p.edit().putBoolean("watch",false).putBoolean("coldEnabled",true).apply();
        Context.battery=sample(50,40,2);stopOutlet();
        Context.battery=sample(50,79,2);recover();
        check(HaSwitch.writes==0,"standalone cold hysteresis after stop");
        Context.battery=sample(50,80,2);recover();
        check(HaSwitch.requestedOn==1,"standalone cold recovery");
        reset();owner();p.edit().putBoolean("watch",false).apply();
        Context.battery=sample(50,300,3);stopOutlet();Context.battery=sample(50,300,1);
        check(ChargeSafety.check(p,Reading.now(ws))==ResumeGuard.FAULT,"fault latch without service tick");
        reset();p.edit().putBoolean("coldEnabled",true).putInt("coldLow",15).putInt("coldWarm",24).putInt("heat",20).apply();
        tick(sample(50,180,2));check(tile().contains("温控冲突")&&!signal().equals("allow"),"conflicting temperature limits");
        owner();stopOutlet();recover();check(HaSwitch.requestedOn==0,"conflict on outlet stop or recover");
        System.out.println("SmartOutlet.stop + check against fake outlet passed, cumulative "+checked+" assertions");
        for(int i=0;i<unsafe.length;i++){
            reset();driverOwner();Context.battery=unsafe[i];
            ws.onStartCommand(new Intent("stop"),0,4);
            check(IBatteryReader.writes==0&&p.getBoolean("cruiseOwned",false),"no driver recovery during unsafe stop "+i);
        }
        reset();driverOwner();ws.onStartCommand(new Intent("stop"),0,4);
        check(IBatteryReader.writes==1&&!p.getBoolean("cruiseOwned",true),"healthy release on stop");
        reset();driverOwner();p.edit().putBoolean("cruise",true).apply();
        tick(sample(50,400,2));check(IBatteryReader.writes==0,"remain paused while active and hot");
        tick(sample(50,381,2));check(IBatteryReader.writes==0,"retain prior thermal hold");
        tick(sample(50,380,2));check(IBatteryReader.writes==1&&IBatteryReader.mode==1,"active cool release");
        reset();driverOwner();IBatteryReader.id="";ws.onStartCommand(new Intent("stop"),0,4);
        check(IBatteryReader.writes==0&&p.getBoolean("cruiseOwned",false),"driver ID missing");
        reset();driverOwner();IBatteryReader.swapOnRead=true;ws.onStartCommand(new Intent("stop"),0,4);
        check(IBatteryReader.writes==0&&p.getBoolean("cruiseOwned",false),"gateway change during driver read");
        reset();driverOwner();IBatteryReader.swapAfterWrite=true;ws.onStartCommand(new Intent("stop"),0,4);
        check(IBatteryReader.writes==1&&p.getBoolean("cruiseOwned",false),"stale write response must not clear ownership");
        reset();driverOwner();IBatteryReader.unconfirmed=true;ws.onStartCommand(new Intent("stop"),0,4);
        check(IBatteryReader.writes==1&&p.getBoolean("cruiseOwned",false),"no driver success without confirmation");
        reset();driverOwner();int[] n={0};Context.next=()->++n[0]==1?sample(50,300,2):sample(50,410,2);
        ws.onStartCommand(new Intent("stop"),0,4);
        check(IBatteryReader.writes==0&&n[0]>=2,"recheck heat after probe");
        System.out.println("CruiseDriver via WatchService against fake authorized binder passed, cumulative "+checked+" assertions");
        reset(); CareLanguage.en=true;
        String[] details={""},label={""};
        ShellLink sl=new ShellLink(new Activity(),(d,a,b)->{details[0]=d;label[0]=a;});
        Shizuku.server=null;sl.open();
        check(label[0].equals("Check connection")&&details[0].contains("Start Shizuku"),"English disconnected");
        Shizuku.server=new IBinder();ObserverApp.authorized=false;sl.refresh();
        check(label[0].equals("Grant access and read driver"),"English permission denied");
        ObserverApp.authorized=true;IBatteryReader.id="";sl.act();flush(sl);
        check(!sl.canWrite()&&details[0].contains("unconfirmed"),"no driver identity");
        IBatteryReader.id="battery0";sl.act();flush(sl);
        check(sl.canWrite(),"identified authorized driver");
        driverOwner();p.edit().putBoolean("watch",false).apply();
        Context.battery=sample(50,410,2);sl.setPaused(false);flush(sl);
        check(IBatteryReader.writes==0&&details[0].contains("cools"),"blocked manual driver while hot");
        Context.battery=sample(50,390,2);sl.setPaused(false);flush(sl);
        check(IBatteryReader.writes==0,"hysteresis while recording off");
        Context.battery=sample(50,380,3);sl.setPaused(false);flush(sl);
        Context.battery=sample(50,380,1);sl.setPaused(false);flush(sl);
        check(IBatteryReader.writes==0&&details[0].contains("battery health"),"health fault followed by unknown");
        Context.battery=sample(50,380,2);sl.setPaused(false);flush(sl);
        check(IBatteryReader.writes==1&&!p.getBoolean("cruiseOwned",true),"explicit driver return when safe");
        sl.close();
        reset();p.edit().putBoolean("coldEnabled",true).putInt("coldLow",15).putInt("coldWarm",24).putInt("heat",20).apply();
        Context.battery=sample(50,180,2);sl=new ShellLink(new Activity(),(d,a,b)->{details[0]=d;label[0]=a;});
        sl.open();sl.act();flush(sl);sl.setPaused(false);flush(sl);
        check(IBatteryReader.writes==1,"explicit driver return when only conflict is app settings");
        IBatteryReader.diagnosticHook=()->Shizuku.server=new IBinder();sl.act();flush(sl);
        check(!sl.canWrite()&&!details[0].contains("health report"),"discard diagnostics from replaced binder");sl.close();
        System.out.println("ShellLink.open/act/setPaused synthetic gateway passed, cumulative "+checked+" assertions");
    }
    public static void main(String[] args){try{test();System.exit(0);}catch(Throwable t){t.printStackTrace();System.exit(1);}}
}''')

classes = out / 'classes'
classes.mkdir()
subprocess.run(['javac', '-encoding', 'UTF-8', '--release', '8', '-d', str(classes),
                *map(str, sorted(out.rglob('*.java')))], check=True)
subprocess.run(['java', '-cp', str(classes), pkg + '.SafetyHarness'], timeout=35, check=True)
temporary.cleanup()
