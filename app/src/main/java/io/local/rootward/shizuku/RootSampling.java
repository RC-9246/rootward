package io.local.rootward.shizuku;

import android.app.*;
import android.content.*;
import android.os.*;
import io.local.accpanel.AccBackend;
import io.local.accpanel.MainActivity;
import io.local.accpanel.RootAlarm;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Opt-in samples continue with the screen off. Each service lifetime starts a new segment. */
public final class RootSampling extends Service {
  static final String CHANNEL = "rootward_sampling";
  private static final String PREFS = "root_monitoring";
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final long segment = System.currentTimeMillis();
  private Archive archive;
  private boolean pending, again, destroyed;

  public static boolean recording(Context c) {
    return c.getSharedPreferences(PREFS, 0).getBoolean("record", false);
  }

  public static void record(Context c, boolean enable) {
    c.getSharedPreferences(PREFS, 0).edit().putBoolean("record", enable).apply();
    update(c);
  }

  public static void update(Context c) {
    Intent i = new Intent(c, RootSampling.class);
    if (!recording(c) && !RootAlarm.enabled(c)) {
      c.stopService(i);
      return;
    }
    if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
    else c.startService(i);
  }

  public static final class Restore extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
      if (recording(c) || RootAlarm.enabled(c)) {
        try {
          update(c);
        } catch (IllegalStateException ignored) {
          /* Retry when the user opens the app. */
        }
      }
    }
  }

  private final BroadcastReceiver alarmChanges =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
          sample();
        }
      };
  private final Runnable timer =
      new Runnable() {
        public void run() {
          sample();
          ui.postDelayed(this, 60000);
        }
      };

  public void onCreate() {
    super.onCreate();
    archive = new Archive(this);
    Notification.Builder b;
    if (Build.VERSION.SDK_INT >= 26) {
      getSystemService(NotificationManager.class)
          .createNotificationChannel(
              new NotificationChannel(CHANNEL, "养护记录", NotificationManager.IMPORTANCE_LOW));
      b = new Notification.Builder(this, CHANNEL);
    } else b = new Notification.Builder(this);
    b.setSmallIcon(android.R.drawable.ic_lock_idle_charging)
        .setContentTitle("归根 · 养护观察")
        .setContentText("正在检查已开启的记录或闹钟计划")
        .setOngoing(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
    startForeground(52, b.build());
    IntentFilter changes = new IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
    changes.addAction(Intent.ACTION_POWER_CONNECTED);
    changes.addAction(Intent.ACTION_POWER_DISCONNECTED);
    if (Build.VERSION.SDK_INT >= 33)
      registerReceiver(alarmChanges, changes, Context.RECEIVER_EXPORTED);
    else registerReceiver(alarmChanges, changes);
  }

  public int onStartCommand(Intent i, int flags, int id) {
    if (!recording(this) && !RootAlarm.enabled(this)) {
      stopSelf();
      return START_NOT_STICKY;
    }
    ui.removeCallbacks(timer);
    timer.run();
    return START_STICKY;
  }

  private void sample() {
    if (destroyed) return;
    if (pending) {
      again = true;
      return;
    }
    pending = true;
    io.execute(
        () -> {
          try {
            Reading r = Reading.now(this);
            if (RootAlarm.enabled(this)) RootAlarm.sync(this);
            if (r != null && recording(this)) {
              boolean allow = false;
              try {
                AccBackend.State s = AccBackend.read();
                AccWidget.storeReadback(this, s);
                allow =
                    "运行中".equals(s.daemon)
                        && s.driverTempTenths != null
                        && s.driverTempTenths > 0
                        && s.driverTempTenths <= s.resumeTemp * 10
                        && s.driverLevel != null
                        && s.driverLevel < s.upper
                        && !s.holding
                        && !s.coldHeld
                        && r.health == BatteryManager.BATTERY_HEALTH_GOOD
                        && (r.plug == 0 || r.status == 2 && "充电中".equals(s.driverStatus))
                        && !"frozen".equals(s.freezer);
              } catch (Exception ignored) {
                AccWidget.storeReadback(this, null);
                /* Unknown policy excludes accessory comparisons. */
              }
              archive.record(r, segment, allow);
            }
            new AccWidget().refreshSample(this, r);
            new AccPowerWidget().refreshSample(this, r);
          } finally {
            ui.post(
                () -> {
                  pending = false;
                  if (again && !destroyed) {
                    again = false;
                    sample();
                  }
                });
          }
        });
  }

  public void onDestroy() {
    destroyed = true;
    ui.removeCallbacks(timer);
    unregisterReceiver(alarmChanges);
    io.execute(archive::close);
    io.shutdown();
    super.onDestroy();
  }

  public IBinder onBind(Intent i) {
    return null;
  }
}
