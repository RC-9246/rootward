#!/usr/bin/env bash
# Exercise the production observer and Stop path against fake Android services.
# No root process, phone, emulator or system alarm is involved in this test.
set -eu
project=$(cd "$(dirname "$0")/.." && pwd)
source_file=${1:-"$project/app/src/main/java/io/local/accpanel/RootAlarm.java"}
case "$source_file" in /*) ;; *) source_file="$PWD/$source_file";; esac
fixture=$(mktemp -d)
trap 'rm -rf "$fixture"' EXIT
cd "$fixture"
mkdir classes
cat > AlarmManager.java <<'JAVA'
package android.app;
public final class AlarmManager {
    public long end;
    public boolean unavailable;
    public AlarmClockInfo getNextAlarmClock() {
        if (unavailable) throw new IllegalStateException();
        return end == 0 ? null : new AlarmClockInfo();
    }
    public final class AlarmClockInfo {
        public long getTriggerTime() { return end; }
    }
}
JAVA
cat > SharedPreferences.java <<'JAVA'
package android.content;
public final class SharedPreferences {
    final java.util.Map<String,Object> store = new java.util.HashMap<>();
    public SharedPreferences edit() { return this; }
    public SharedPreferences putBoolean(String k, boolean value) { store.put(k,value); return this; }
    public SharedPreferences putString(String k, String value) { store.put(k,value); return this; }
    public boolean getBoolean(String k, boolean fallback) { return (boolean)store.getOrDefault(k,fallback); }
    public String getString(String k, String fallback) { return (String)store.getOrDefault(k,fallback); }
    public int getInt(String k, int fallback) { return (int)store.getOrDefault(k,fallback); }
    public SharedPreferences putInt(String k, int value) { store.put(k,value); return this; }
    public boolean writable = true;
    public boolean commit() { return writable; }
    public void apply() {}
}
JAVA
cat > Context.java <<'JAVA'
package android.content;
import android.app.AlarmManager;
public final class Context {
    public final AlarmManager clock = new AlarmManager();
    public final SharedPreferences p = new SharedPreferences();
    public boolean english = true;
    public AlarmManager getSystemService(Class<AlarmManager> type) { return clock; }
    public SharedPreferences getSharedPreferences(String name, int mode) { return p; }
    public Context getResources() { return this; }
    public java.io.InputStream openRawResource(int id) {
        return new java.io.ByteArrayInputStream(new byte[0]);
    }
}
JAVA
cat > CareLanguage.java <<'JAVA'
package io.github.rootleaf.ui;
public final class CareLanguage {
    public static String text(android.content.Context c, String zh, String en) {
        return c.english ? en : zh;
    }
}
JAVA
cat > AlarmLeaseTest.java <<'JAVA'
package io.local.accpanel;
import android.content.Context;
import java.io.IOException;
final class R { static class raw { static int rootward_tools; } }
final class AccBackend {
    static boolean changed, denied, retarget, reschedule;
    static String recorded = "alarm=recorded", cleared = "alarm=cleared", calls = "";
    static String tools(String body, String action, long low, long high) throws IOException {
        calls += action + " ";
        if (denied) throw new IOException("simulated denial");
        if ("alarm".equals(action)) {
            if (changed) AlarmLeaseTest.c.clock.end = 0;
            if (retarget) AlarmLeaseTest.c.p.putInt("target", 95);
            if (reschedule) AlarmLeaseTest.c.p.putInt("lead", 20);
            return recorded;
        }
        if (!"alarm-clear".equals(action)) throw new AssertionError(action);
        return cleared;
    }
}
public final class AlarmLeaseTest {
    static final Context c = new Context();
    static void check(boolean ok) { if (!ok) throw new AssertionError(AccBackend.calls); }
    static boolean leased() { return c.p.getBoolean("leased", false); }
    static void follow() {
        c.clock.end = System.currentTimeMillis() + 600000;
        c.p.edit().putBoolean("enabled", true).apply();
        AccBackend.calls = "";
        RootAlarm.sync(c);
    }
    public static void main(String[] args) throws Exception {
        follow();
        check(leased() && AccBackend.calls.equals("alarm ") && RootAlarm.status(c).contains("verified"));
        c.english = false;
        check(RootAlarm.status(c).contains("读回"));
        c.english = true;
        AccBackend.cleared = "";
        check(RootAlarm.stop(c).contains("unconfirmed") && leased() && !RootAlarm.enabled(c));
        check(RootAlarm.status(c).contains("unconfirmed"));
        AccBackend.denied = true;
        check(RootAlarm.stop(c).contains("unconfirmed") && leased());
        AccBackend.denied = false;
        AccBackend.cleared = "alarm=cleared";
        check(RootAlarm.stop(c).contains("stopped") && !leased());
        check(RootAlarm.status(c).contains("cleared"));

        AccBackend.changed = true;
        follow();
        check(AccBackend.calls.equals("alarm alarm-clear ") && !leased());
        AccBackend.changed = false;
        AccBackend.retarget = true;
        follow();
        check(AccBackend.calls.equals("alarm alarm-clear ") && !leased());
        AccBackend.retarget = false;
        AccBackend.reschedule = true;
        follow();
        check(AccBackend.calls.equals("alarm alarm-clear ") && !leased());
        AccBackend.reschedule = false;
        AccBackend.recorded = "other";
        follow();
        check(AccBackend.calls.equals("alarm alarm-clear ") && !leased());
        AccBackend.cleared = "";
        follow();
        check(leased() && RootAlarm.status(c).contains("unconfirmed"));
        AccBackend.calls = "";
        AccBackend.cleared = "alarm=cleared";
        c.clock.unavailable = true;
        check(RootAlarm.next(c) == -1);
        RootAlarm.sync(c);
        check(!leased() && AccBackend.calls.equals("alarm-clear "));
        check(RootAlarm.stop(c).contains("stopped") && !RootAlarm.enabled(c));

        c.clock.unavailable = false;
        c.p.writable = false;
        follow();
        check(AccBackend.calls.isEmpty());
        try {
            RootAlarm.stop(c);
            throw new AssertionError("Unverified stop was reported as successful");
        } catch (IOException expected) { check(expected.getMessage().contains("Retry")); }
        System.out.println("PASS in-flight target/lead changes, immediate malformed acknowledgement cleanup, stop failure, retry, changed or unavailable alarm, persistence errors and live language change");
    }
}
JAVA
javac --release 8 -encoding UTF-8 -d classes "$source_file" ./*.java
java -cp classes io.local.accpanel.AlarmLeaseTest
