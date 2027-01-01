package io.local.rootward.shizuku;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.provider.Settings;
import io.github.rootleaf.ui.CareLanguage;
import io.local.rootward.shizuku.HardwareCruise.Hold;
import java.util.UUID;
import rikka.shizuku.Shizuku;

/** One serial controller for the opt-in foreground service. It never requests permissions. */
final class CruiseDriver {
  private static final String PROCESS_SESSION = UUID.randomUUID().toString();
  private final Context context;
  private final SharedPreferences prefs;
  private final HandlerThread thread = new HandlerThread("rootward-cruise");
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Handler worker;
  private final Shizuku.UserServiceArgs args;
  private final Runnable poll = this::evaluate;
  private final Runnable timeout = this::bindingTimedOut;
  private IBatteryReader reader;
  private IBinder gateway;
  private ServiceConnection connection;
  private volatile boolean closed;
  private volatile boolean idle;
  private volatile int stopSequence;
  private Runnable stopped;

  CruiseDriver(Context context) {
    this.context = context.getApplicationContext();
    prefs = ObserverApp.prefs(context);
    args =
        new Shizuku.UserServiceArgs(new ComponentName(context, BatteryReader.class))
            .tag("rootward-cruise")
            .version(5)
            .daemon(false)
            .processNameSuffix("battery_cruise");
    thread.start();
    worker = new Handler(thread.getLooper());
  }

  private String text(String zh, String en) {
    return CareLanguage.text(context, zh, en);
  }

  void sample() {
    if (!closed) {
      if (idle && stopped == null && !enabled() && !pendingHold()) return;
      idle = false;
      worker.removeCallbacks(poll);
      worker.post(poll);
    }
  }

  /** Normal stop gets a bounded opportunity to release our confirmed pause. */
  void stop(Runnable done) {
    if (stopped != null) {
      stopped = done;
      return;
    }
    prefs.edit().putBoolean("cruise", false).apply();
    ++stopSequence;
    stopped = done;
    main.postDelayed(finishStop, 9000);
    sample();
  }

  private final Runnable finishStop = () -> finishStop(true);

  private void finishStop(boolean timedOut) {
    Runnable done = stopped;
    stopped = null;
    if (done == null) return;
    if (timedOut && !enabled() && pendingHold())
      problem(text("巡航已关闭。上次停充尚未确认解除；请连接 Shizuku 后检查驱动。", "Control is off. The last pause may still apply. Reconnect Shizuku and check the driver."));
    done.run();
  }

  private void evaluated(int sequence) {
    main.post(
        () -> {
          if (stopped != null && sequence == stopSequence) {
            main.removeCallbacks(finishStop);
            finishStop(false);
          }
        });
  }

  private boolean enabled() {
    return prefs.getBoolean("cruise", false) && prefs.getBoolean("watch", false);
  }

  private boolean pendingHold() {
    return prefs.getBoolean("cruiseOwned", false) || prefs.getBoolean("cruiseUncertain", false);
  }

  private void status(String message) {
    CareEvents.action(context, "驱动巡航", message);
    if (!message.equals(prefs.getString("cruiseStatus", ""))) {
      prefs.edit().putString("cruiseStatus", message).apply();
      context.getSystemService(NotificationManager.class).cancel(34);
      context.sendBroadcast(new Intent(WatchService.UPDATE).setPackage(context.getPackageName()));
    }
  }

  private void problem(String message) {
    CareEvents.action(context, "驱动巡航", message);
    if (message.equals(prefs.getString("cruiseStatus", ""))) return;
    status(message);
    PendingIntent open =
        PendingIntent.getActivity(
            context,
            34,
            new Intent(context, MainActivity.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    try {
      context
          .getSystemService(NotificationManager.class)
          .notify(
              34,
              WatchNotices.builder(context, WatchService.ALERT)
                  .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                  .setContentTitle(text("归根硬件巡航需要检查", "Check Rootward charging control"))
                  .setContentText(message)
                  .setStyle(new Notification.BigTextStyle().bigText(message))
                  .setContentIntent(open)
                  .setAutoCancel(true)
                  .build());
    } catch (SecurityException notificationsDisabled) {
      // The same persistent status is visible in the app.
    }
  }

  private void unavailable(String why, int sequence) {
    problem(why + (pendingHold() ? text(" 上次停充可能仍有效，请重连检查。", " The last pause may still apply. Reconnect and check.") : text(" 暂时仅记录与提醒，无法保证在阈值动作。", " Only recording and alerts are available for now.")));
    releaseConnection();
    evaluated(sequence);
  }

  private void evaluate() {
    if (closed) return;
    int sequence = stopSequence;
    try {
      if (!enabled() && !pendingHold()) {
        idle = true;
        status(text("硬件巡航已关闭。", "Automatic driver control is off."));
        releaseConnection();
        evaluated(sequence);
        return;
      }
      if (!Shizuku.pingBinder() || Shizuku.getUid() != 2000 || !ObserverApp.shellPermission()) {
        unavailable(text("Shizuku 的 ADB shell 连接或授权已中断。", "Shizuku shell access was lost."), sequence);
        return;
      }
      if (reader == null) {
        if (connection == null) bind();
        return;
      }
      syncDriver();
      evaluated(sequence);
    } catch (RemoteException | RuntimeException failure) {
      unavailable(text("驱动服务连接失败。", "Driver service connection failed."), sequence);
    }
  }

  private void bind() {
    gateway = Shizuku.getBinder();
    ServiceConnection attempt =
        new ServiceConnection() {
          public void onServiceConnected(ComponentName name, IBinder binder) {
            worker.post(
                () -> {
                  if (closed || connection != this) return;
                  worker.removeCallbacks(timeout);
                  reader = IBatteryReader.Stub.asInterface(binder);
                  evaluate();
                });
          }

          public void onServiceDisconnected(ComponentName name) {
            worker.post(
                () -> {
                  if (!closed && connection == this) unavailable(text("驱动服务连接已断开。", "Driver service disconnected."), stopSequence);
                });
          }
        };
    connection = attempt;
    Shizuku.bindUserService(args, attempt);
    worker.postDelayed(timeout, 7000);
  }

  private void bindingTimedOut() {
    if (!closed && reader == null) unavailable(text("连接驱动服务超时。", "Driver service connection timed out."), stopSequence);
  }

  private void releaseConnection() {
    ServiceConnection old = connection;
    connection = null;
    reader = null;
    gateway = null;
    worker.removeCallbacks(timeout);
    if (old != null) {
      try {
        Shizuku.unbindUserService(args, old, true);
      } catch (RuntimeException ignored) {
      }
    }
  }

  private void requireLiveSession() throws RemoteException {
    if (closed || gateway == null || gateway != Shizuku.getBinder()
        || !gateway.pingBinder() || !reader.asBinder().pingBinder()
        || Shizuku.getUid() != 2000 || !ObserverApp.shellPermission()) throw new RemoteException();
  }

  private void syncDriver() throws RemoteException {
    requireLiveSession();
    android.os.Bundle sample = reader.chargeMode("", ChargeBehaviour.PROBE);
    requireLiveSession();
    int observed = sample.getInt("mode", ChargeBehaviour.UNCONFIRMED);
    String driver = sample.getString("id", "");
    Hold previous =
        prefs.getBoolean("cruiseUncertain", false)
            ? Hold.UNCERTAIN
            : prefs.getBoolean("cruiseOwned", false) ? Hold.OWNED : Hold.NONE;
    String boot = currentBoot();
    // Retain ownership across a temporary missing/denied probe; reconcile only a known driver mode.
    boolean identified =
        !driver.isEmpty()
            && (observed == ChargeBehaviour.AUTO
                || observed == ChargeBehaviour.INHIBITED
                || observed == ChargeBehaviour.EXTERNAL);
    Hold hold =
        !identified
            ? previous
            : previous.reconcile(
                observed,
                boot.equals(prefs.getString("cruiseBoot", ""))
                    && !driver.isEmpty()
                    && driver.equals(prefs.getString("cruiseBattery", "")));
    if (hold != previous && !claim(hold, boot, driver)) return;
    if (!identified || observed == ChargeBehaviour.EXTERNAL) {
      problem(
          (observed == ChargeBehaviour.EXTERNAL ? text("系统已选择其他驱动模式。", "Android selected a different driver mode.") : text("驱动未确认可读写的标准充电模式。", "Read and write access to a supported charging mode is unconfirmed."))
              + (pendingHold() ? text(" 上次停充尚待确认；请检查驱动。", " Check the driver for an existing pause.") : text(" 暂时仅记录与提醒。", " Recording and alerts only.")));
      return;
    }
    if (hold == Hold.UNCERTAIN) {
      problem(text("先前的停充写入或归属未确认。请关闭巡航，检查驱动后手动恢复系统控制。", "Pause ownership is uncertain. Turn off control and check the driver before restoring automatic charging manually."));
      return;
    }

    boolean active = enabled();
    Reading r = Reading.now(context);
    int level = r == null ? -1 : r.level, temp = r == null ? Integer.MIN_VALUE : r.temp;
    int phase = ChargeSafety.phase(prefs, r);
    ResumeGuard guard = ChargeSafety.checkForAction(prefs, r);
    boolean scheduled = active && guard.allowed() && ClimatePlan.validAlarm(context, prefs)
        && BoostPlan.permits(prefs, System.currentTimeMillis(), phase, level, temp, false);
    if (scheduled) phase = ChargePhase.FILL;
    int operation = HardwareCruise.operation(active, observed, hold, phase, level, temp, guard.mustPause());
    if (operation == ChargeBehaviour.RESUME && !guard.allowed()) operation = HardwareCruise.NONE;
    if (operation == HardwareCruise.NONE) {
      if (observed == ChargeBehaviour.INHIBITED && hold != Hold.OWNED)
        problem(text("检测到既有停充。归根保留原有设置；需要时请关闭巡航后手动恢复。", "An existing pause is in effect. Turn off control before restoring it manually."));
      else if (observed == ChargeBehaviour.INHIBITED && !guard.allowed())
        explainHold(active, guard);
      else if (observed == ChargeBehaviour.INHIBITED)
        status(text("归根已暂停充电，等待恢复条件。", "The driver is paused until the resume conditions are met."));
      else status(active ? text("驱动处于系统自动充电模式，巡航正在监测。", "Android controls charging. Rootward is monitoring.") : text("硬件巡航已关闭。", "Automatic driver control is off."));
      return;
    }
    if (closed || active != enabled()) {
      sample();
      return;
    }
    if (operation == ChargeBehaviour.ACQUIRE) {
      // A process death or a lost Binder reply leaves an explicit ambiguous marker.
      if (!claim(Hold.UNCERTAIN, boot, driver)) return;
      if (!enabled() || closed) {
        claim(Hold.NONE, boot, driver);
        return;
      }
      requireLiveSession();
      CareEvents.action(context, "驱动巡航", "准备请求驱动停充。");
      int after = verifiedMode(reader.chargeMode(driver, operation), driver);
      requireLiveSession();
      if (after == ChargeBehaviour.INHIBITED) {
        if (claim(Hold.OWNED, boot, driver)) status(guard == ResumeGuard.FAULT
            ? text("驱动已确认因系统电池健康异常暂停充电。", "Driver pause confirmed after a battery fault.")
            : guard.mustPause() ? text("驱动已确认因温度暂停充电。", "Driver pause confirmed for temperature protection.") : text("驱动已确认巡航暂停充电。", "The driver confirmed a charging pause."));
      } else if (after == ChargeBehaviour.UNCONFIRMED) {
        problem(text("暂停请求未获驱动确认。请检查驱动并按需手动恢复系统控制。", "Pause unconfirmed. Check the driver before restoring automatic charging manually."));
      } else if (claim(Hold.NONE, boot, driver)) {
        problem(text("驱动未接受归根停充。已有的模式保持原样。", "The driver did not accept the pause. Check its current mode."));
      }
    } else {
      Reading fresh = Reading.now(context);
      ResumeGuard latest = ChargeSafety.checkForAction(prefs, fresh);
      if (!latest.allowed()) {
        explainHold(active, latest);
        return;
      }
      if (active != enabled() || (active
          && !"allow".equals(ChargeSafety.recheckAllow(context, prefs, fresh, scheduled)))) {
        sample();
        return;
      }
      // A Binder failure after submitting RESUME can hide a successful release.
      // A later inhibited reading may be somebody else's pause. Never replay it.
      if (!prefs.edit().putBoolean("cruiseUncertain", true).commit()) {
        problem(text("未能保存恢复凭据，已取消本次操作。", "Could not save the pending release. No change requested."));
        return;
      }
      Reading finalReading = Reading.now(context);
      ResumeGuard finalGuard = ChargeSafety.checkForAction(prefs, finalReading);
      if (active != enabled() || !finalGuard.allowed()
          || (active && !"allow".equals(ChargeSafety.recheckAllow(context, prefs, finalReading, scheduled)))) {
        claim(Hold.OWNED, boot, driver);
        if (!finalGuard.allowed()) explainHold(active, finalGuard);
        else sample();
        return;
      }
      requireLiveSession();
      CareEvents.action(context, "驱动巡航", "准备请求恢复系统自动充电模式。");
      int after = verifiedMode(reader.chargeMode(driver, ChargeBehaviour.RESUME), driver);
      requireLiveSession();
      if (after == ChargeBehaviour.AUTO) {
        if (claim(Hold.NONE, boot, driver))
          status(active ? text("驱动已恢复系统自动充电；系统阈值和温控仍生效。", "Automatic charging restored. Android limits and thermal controls apply.") : text("已解除归根停充，并关闭硬件巡航。", "Rootward released its pause and turned off automatic driver control."));
      } else problem(text("恢复请求未获确认，已停止自动重试。请检查驱动状态。", "Release unconfirmed. Automatic retries stopped. Check the driver."));
    }
  }

  private static int verifiedMode(android.os.Bundle result, String expectedId) {
    return result != null && expectedId.equals(result.getString("id", ""))
        ? result.getInt("mode", ChargeBehaviour.UNCONFIRMED) : ChargeBehaviour.UNCONFIRMED;
  }

  private void explainHold(boolean active, ResumeGuard guard) {
    boolean en = CareLanguage.english(context);
    String message = (en ? "Driver pause still active. " : "驱动仍在停充。") + guard.message(en);
    if (active) status(message);
    else problem(message + (en ? " Check the driver before returning control to Android."
        : "核对驱动后可手动恢复系统接管。"));
  }

  private String currentBoot() {
    try {
      int boot =
          Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
      if (boot >= 0) return "boot-" + boot;
    } catch (SecurityException ignored) {
    }
    // Without a readable boot count, only claim pauses made by this process lifetime.
    return PROCESS_SESSION;
  }

  private boolean claim(Hold hold, String boot, String driver) {
    boolean saved =
        prefs
            .edit()
            .putBoolean("cruiseOwned", hold == Hold.OWNED)
            .putBoolean("cruiseUncertain", hold == Hold.UNCERTAIN)
            .putString("cruiseBoot", boot)
            .putString("cruiseBattery", driver)
            .commit();
    if (!saved) problem(text("归根无法保存停充归属；请检查驱动当前状态。", "Could not save pause ownership. Check the driver's current state."));
    return saved;
  }

  void close() {
    closed = true;
    main.removeCallbacks(finishStop);
    worker.removeCallbacks(poll);
    worker.post(
        () -> {
          releaseConnection();
          thread.quitSafely();
        });
  }
}
