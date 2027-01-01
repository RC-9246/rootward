package io.local.rootward.shizuku;

import android.app.*;
import android.content.*;
import android.database.sqlite.SQLiteException;
import android.os.*;
import io.github.rootleaf.ui.CareLanguage;

public final class WatchService extends Service {
  private static final int BATTERY_HEALTH_NOTICE = 38;
  private static final int HISTORY_NOTICE = 40;
  static final String STATUS = "watch",
      ALERT = "limit",
      UPDATE = "io.local.rootward.shizuku.UPDATE";
  private final Handler handler = new Handler(Looper.getMainLooper());
  private Archive archive;
  private final DeparturePace departurePace = new DeparturePace();
  private CruiseDriver cruise;
  private long segment;
  private int lastLevel = -2, lastPlug = -2, lastStatus = -2, lastTemp = Integer.MIN_VALUE;
  private long lastSaved;
  private boolean lastInteractive;
  private boolean registered, noBattery, deferredLowerNotice;
  private ResumeGuard lastGuard;
  static volatile boolean running;
  private boolean heatNotified, coldNotified, faultNotified;
  private boolean storageFailed;
  private boolean hadOpenWindow;
  private Reading widgetReading;
  private int widgetPhase, widgetLow, widgetHigh, widgetTarget;
  private ResumeGuard widgetGuard;
  private final Runnable timer =
      new Runnable() {
        public void run() {
          tick();
          long now = System.currentTimeMillis();
          long start = BoostPlan.start(ObserverApp.prefs(WatchService.this));
          long next = now < start ? start : BoostPlan.end(ObserverApp.prefs(WatchService.this));
          long delay = start > 0 && next > now ? Math.min(next - now, 60000L) : 60000L;
          handler.postDelayed(this, delay);
        }
      };
  private final BroadcastReceiver receiver =
      new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
          tick();
        }
      };

  @Override
  public void onCreate() {
    super.onCreate();
    running = true;
    archive = new Archive(this);
    cruise = new CruiseDriver(this);
    WatchNotices.ensureChannels(this);
  }

  private Notification notice(String channel, String title, String detail, boolean ongoing) {
    PendingIntent open =
        PendingIntent.getActivity(
            this,
            0,
            new Intent(this, MainActivity.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Notification.Builder b =
        WatchNotices.builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(ongoing);
    if (ongoing) {
      PendingIntent stop =
          PendingIntent.getService(
              this,
              1,
              new Intent(this, WatchService.class).setAction("stop"),
              PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      b.addAction(android.R.drawable.ic_menu_close_clear_cancel,
          CareLanguage.english(this) ? "Stop recording" : "停止记录", stop);
    }
    return b.build();
  }

  @Override
  public int onStartCommand(Intent i, int flags, int id) {
    SharedPreferences p = ObserverApp.prefs(this);
    boolean en = CareLanguage.english(this);
    getSystemService(NotificationManager.class).cancel(RestoreWatch.RECOVERY_NOTICE);
    if ((i != null && "stop".equals(i.getAction())) || !p.getBoolean("watch", false)) {
      WeeklyPlan.disable(BoostPlan.clear(p.edit())).putBoolean("watch", false).putBoolean("cruise", false).apply();
      getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
      getSystemService(NotificationManager.class).cancel(32);
      deferredLowerNotice = false;
      startForeground(31, notice(STATUS, en ? "Stopping recording" : "归根正在停止记录",
          en ? "Checking battery control and the outlet" : "检查本次巡航和充电插座状态", true));
      int[] remaining = {2};
      Runnable released = () -> { if (--remaining[0] == 0) stopSelf(id); };
      SmartOutlet.stop(this, released);
      cruise.stop(released);
      return START_NOT_STICKY;
    }
    startForeground(31, notice(STATUS, en ? "Rootward is recording" : "归根正在记录",
        en ? "Battery level, temperature and charging status" : "电量、温度和充放电状态", true));
    if (!registered) {
      segment = System.currentTimeMillis();
      registered = true;
      IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
      filter.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
      filter.addAction(Intent.ACTION_TIME_CHANGED);
      filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
      filter.addAction(Intent.ACTION_DATE_CHANGED);
      filter.addAction(Intent.ACTION_SCREEN_ON);
      filter.addAction(Intent.ACTION_SCREEN_OFF);
      if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
      else registerReceiver(receiver, filter);
      handler.post(timer);
    } else {
      handler.removeCallbacks(timer);
      timer.run();
    }
    return START_STICKY;
  }

  private void tick() {
    SharedPreferences p = ObserverApp.prefs(this);
    if (!p.getBoolean("watch", false)) return;
    boolean en = CareLanguage.english(this);
    NotificationManager nm = getSystemService(NotificationManager.class);
    Reading r = Reading.now(this);
    if (r == null) {
      ObservedCycle.sample(this,segment,null,0,false);
      departurePace.sample(p, System.currentTimeMillis(), -1, 0, false);
      CareEvents.system(this, segment, null);
      AutomationSignal.publish(this, p, p.getInt("phase", ChargePhase.FILL), null,
          p.getInt("low", 50), p.getInt("high", 75), false);
      cruise.sample();
      if (!noBattery) {
        noBattery = true;
        widgetReading = null;
        lastSaved = 0;
        nm.cancel(32);
        if (p.getBoolean(BoostPlan.ANNOUNCED, false)) {
          p.edit().remove(BoostPlan.ANNOUNCED).apply();
          nm.cancel(BoostPlan.NOTICE);
        }
        nm.notify(31, notice(STATUS, en ? "Rootward · Waiting for data" : "归根 · 等待电池读数",
            en ? "Android has no battery reading" : "系统当前未报告可用的电池", true));
        CareWidget.refresh(this);
        sendBroadcast(new Intent(UPDATE).setPackage(getPackageName()));
      }
      return;
    }
    if (noBattery) {
      noBattery = false;
      segment = r.time;
    }
    CareEvents.system(this, segment, r);
    int lo = p.getInt("low", 50), hi = p.getInt("high", 75), hot = p.getInt("heat", 40);
    int old = p.getInt("phase", 0), phase = ChargeSafety.recordPhase(p, r);
    boolean hardware = p.getBoolean("cruise", false);
    boolean outlet = SmartOutlet.prefs(this).getBoolean("active", false);
    boolean thermal = p.getBoolean("thermal", false);
    boolean held = HardwareCruise.hot(thermal, r.temp, hot);
    if (held != thermal || heatNotified != held) {
      heatNotified = held;
      p.edit().putBoolean("thermal", held).apply();
      if (held) {
        String action = hardware
            ? (en ? "Checking the driver pause request." : "达到巡航温度上限，正在核对驱动停充。")
            : outlet ? (en ? "Checking the charger outlet." : "达到温度上限，正在核对充电插座。")
            : (en ? "Reduce load or pause charging." : "可减少负载或手动暂停充电。");
        nm.notify(33, notice(ALERT, (en ? "Battery temperature " : "电池温度 ") + r.temperature(),
            action, false));
      } else nm.cancel(33);
    }
    boolean fault = r.healthHold(p);
    boolean cold = ClimatePlan.cold(p,r.temp);
    if (cold != p.getBoolean("coldHeld",false) || coldNotified != cold) {
      coldNotified = cold;
      p.edit().putBoolean("coldHeld",cold).apply();
      if (cold) nm.notify(39, notice(ALERT,
          (en ? "Cold protection · " : "低温保护 · ") + r.temperature(),
          ResumeGuard.COLD.message(en), false));
      else nm.cancel(39);
      CareEvents.action(this,"低温保护",cold?"暂停，等待回温。":"已解除，沿用原电量阶段。");
    }
    if (fault != p.getBoolean(Reading.HEALTH_HOLD, false) || faultNotified != fault) {
      faultNotified = fault;
      p.edit().putBoolean(Reading.HEALTH_HOLD, fault).apply();
      if (fault) {
        nm.notify(BATTERY_HEALTH_NOTICE, notice(ALERT,
            (en ? "Battery fault · " : "电池健康异常 · ") + r.healthLabel(en),
            en ? "Top-ups on hold. Check battery health in Android settings."
               : "自动补电建议已暂停。请查看系统电池状态。", false));
      } else nm.cancel(BATTERY_HEALTH_NOTICE);
    }
    ResumeGuard guard = ChargeSafety.check(p, r);
    departurePace.sample(p, r.time, r.level, r.plug,
        guard.allowed() && r.status == BatteryManager.BATTERY_STATUS_CHARGING);
    // An expired reservation left by a suspended process must release the slot before
    // evaluating today's recurring rules.
    if (hadOpenWindow && BoostPlan.start(p) == 0)
      nm.cancel(BoostPlan.NOTICE);
    if (BoostPlan.stage(p, r.time, phase, r.level) == BoostWindow.Stage.FINISHED)
      checkBoost(p, r, phase, hardware);
    long previousAlarm = p.getLong(ClimatePlan.ALARM_OWNER, 0);
    ClimatePlan.observe(this,p,r.time,phase,r.level);
    // A canceled or inaccessible alarm must retract its earlier "connect now"
    // recommendation even if the replacement window is absent or on hold.
    if (previousAlarm != 0 && previousAlarm != p.getLong(ClimatePlan.ALARM_OWNER, 0))
      nm.cancel(BoostPlan.NOTICE);
    DeparturePlan.observe(p, r.time, phase, r.level);
    boolean departureOpen = BoostPlan.departure(p)
        && BoostPlan.stage(p, r.time, phase, r.level) == BoostWindow.Stage.OPEN;
    if (phase != ChargePhase.FILL || r.level > lo || departureOpen) deferredLowerNotice = false;
    if (!guard.allowed() && guard != lastGuard && phase != ChargePhase.WAIT) nm.cancel(32);
    if (!departureOpen && (phase != old || deferredLowerNotice && guard.allowed())) {
      deferredLowerNotice = phase == ChargePhase.FILL && !guard.allowed();
      String msg = levelMessage(en, phase, guard, hardware, outlet);
      nm.notify(32, notice(ALERT, r.level + (en ? "% · Battery level" : "% · 电量提醒"), msg, false));
    }
    WeeklyPlan.observe(p, r.time, phase, r.level);
    boolean boost = checkBoost(p, r, phase, hardware);
    hadOpenWindow = boost;
    AutomationSignal.publish(this, p, phase, r, lo, BoostPlan.target(p), boost);
    ObservedCycle.sample(this, segment, r, phase, boost || !guard.allowed());
    cruise.sample();
    if (lastSaved == 0
        || r.time - lastSaved >= 55000
        || r.time < lastSaved
        || r.interactive != lastInteractive
        || r.level != lastLevel
        || r.plug != lastPlug
        || r.status != lastStatus
        || guard != lastGuard
        || r.temp != Integer.MIN_VALUE && Math.abs((long) r.temp - lastTemp) >= 10) {
      try {
        archive.record(r, segment, AutomationSignal.observedAllow());
        if (storageFailed) {
          storageFailed = false;
          nm.cancel(HISTORY_NOTICE);
        }
      } catch (SQLiteException | IllegalStateException failure) {
        // Keep limits and thermal protection alive if storage fills up. Start a
        // separate history segment, so the gap is never counted as charging.
        if (!storageFailed) {
          storageFailed = true;
          nm.notify(HISTORY_NOTICE, notice(ALERT,
              en ? "Battery history incomplete" : "电池记录不完整",
              en ? "Unable to save a sample. Check free storage. Monitoring continues."
                  : "本次读数未保存，请检查可用空间。继续监测电池。", false));
        }
        segment = Math.max(segment + 1, r.time + 1);
      }
      lastSaved = r.time;
      lastInteractive = r.interactive;
      lastLevel = r.level;
      lastPlug = r.plug;
      lastStatus = r.status;
      lastTemp = r.temp;
      lastGuard = guard;
      nm.notify(
          31,
          notice(
              STATUS,
              (en ? "Rootward · " : "归根 · ") + (r.level < 0 ? "—" : r.level + "%") + "  " + r.temperature(),
              r.source(en) + " · " + r.state(en) + (guard.allowed() ? "" : " · " + guard.label(en)),
              true));
      sendBroadcast(new Intent(UPDATE).setPackage(getPackageName()));
    }
    // Screen broadcasts and repeated sticky samples can carry identical
    // widget content. Skip RemoteViews work only, never the policy evaluation.
    int target = boost ? BoostPlan.target(p) : -1;
    Reading previous = widgetReading;
    if (previous == null || r.time < previous.time || r.time - previous.time >= 55000
        || previous.level != r.level || previous.plug != r.plug || previous.status != r.status
        || previous.health != r.health || previous.temp != r.temp || previous.mv != r.mv
        || !java.util.Objects.equals(previous.current, r.current)
        || widgetPhase != phase || widgetGuard != guard || widgetLow != lo || widgetHigh != hi
        || widgetTarget != target) {
      widgetReading = r;
      widgetPhase = phase;
      widgetGuard = guard;
      widgetLow = lo;
      widgetHigh = hi;
      widgetTarget = target;
      CareWidget.refreshSampled(this, r);
    }
  }

  private static String levelMessage(boolean en, int phase, ResumeGuard guard,
      boolean hardware, boolean outlet) {
    if (phase == ChargePhase.WAIT) {
      if (hardware) return en ? "At the upper limit. Checking the driver pause request."
          : "达到巡航上限，正在核对驱动停充。";
      if (outlet) return en ? "At the upper limit. Checking the charger outlet."
          : "已到上限，正在核对充电插座。";
      return en ? "At the upper limit. Unplug or pause charging." : "达到提醒上限，可拔线或手动暂停充电。";
    }
    if (!guard.allowed()) return (en ? "At the lower limit. " : "已到恢复线。") + guard.message(en);
    if (hardware) return en ? "At the lower limit. Checking temperature and the driver."
        : "达到恢复下限，正在核对温度及驱动状态。";
    if (outlet) return en ? "At the lower limit. Checking temperature and the charger outlet."
        : "已到下限，正在核对温度和充电插座。";
    return en ? "At the lower limit. Plug in or resume charging when needed."
        : "达到恢复下限，需要时可接电或手动恢复。";
  }

  private boolean checkBoost(SharedPreferences p, Reading r, int phase, boolean hardware) {
    BoostWindow.Stage stage = BoostPlan.stage(p, r.time, phase, r.level);
    if (stage == BoostWindow.Stage.NONE) return false;
    boolean announced = p.getBoolean(BoostPlan.ANNOUNCED, false);
    int target = BoostPlan.target(p);
    boolean departure = BoostPlan.departure(p);
    boolean en = CareLanguage.english(this);
    ResumeGuard guard = ChargeSafety.check(p, r);
    boolean allow = ClimatePlan.validAlarm(this, p)
        && BoostPlan.permits(p, r.time, phase, r.level, r.temp, !guard.allowed());
    NotificationManager nm = getSystemService(NotificationManager.class);
    if (stage == BoostWindow.Stage.FINISHED) {
      BoostPlan.clear(p.edit()).apply();
      if (announced || r.level >= target) {
        String msg = r.level >= target
            ? (en ? "Reached " + target + "%. Waiting for the lower threshold."
                  : "已达到充电目标 " + target + "%，恢复等待下限。")
            : (en ? "Usual limits and temperature rules apply." : "已恢复常规电量与温控策略。");
        nm.notify(BoostPlan.NOTICE, notice(ALERT, en ? "Top-up ended" : "预约补电已结束", msg, false));
      } else nm.cancel(BoostPlan.NOTICE);
    } else if (allow != announced) {
      p.edit().putBoolean(BoostPlan.ANNOUNCED, allow).apply();
      String msg;
      if (allow) {
        msg = (en ? "Target " + target + "%. " : "本次窗口内可补至 " + target + "%。")
            + (hardware ? (en ? "Checking the driver." : "归根正在核对驱动。")
                        : (en ? "Connect the charger or check outlet power." : "请接入电源或核对插座供电。"));
        if (departure) nm.cancel(32);
      } else msg = !guard.allowed() ? guard.message(en)
          : (en ? "Waiting for a valid top-up window." : "等待有效的补电窗口。");
      String title = allow ? (en ? "Top-up window open" : "已到预约补电时间")
          : (en ? "Top-up on hold" : "预约补电暂缓");
      nm.notify(BoostPlan.NOTICE, notice(ALERT, title, msg, false));
    }
    return allow;
  }

  @Override
  public void onDestroy() {
    running = false;
    AutomationSignal.stopped(this);
    CareWidget.refresh(this);
    if (registered) unregisterReceiver(receiver);
    handler.removeCallbacks(timer);
    cruise.close();
    archive.close();
    stopForeground(STOP_FOREGROUND_REMOVE);
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }
}
