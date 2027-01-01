package io.local.rootward.shizuku;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import io.github.rootleaf.ui.CareLanguage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import rikka.shizuku.Shizuku;

/** Foreground diagnostic and explicit manual actions on a verified ADB UserService session. */
final class ShellLink {
  interface View {
    void show(String detail, String action, boolean enabled);
  }

  private final Context context;
  private final SharedPreferences prefs;
  private final View view;
  private final Shizuku.UserServiceArgs args;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private IBatteryReader reader;
  private IBinder server;
  private ServiceConnection connection;
  private boolean binding, closed, busy;
  private String report, message;
  private android.os.Bundle gauge;
  private String observedBattery = "";
  private int observed = ChargeBehaviour.UNAVAILABLE;
  private volatile int session;
  private Consumer<Boolean> waitingForUsage;

  private final Runnable timeout =
      () -> {
        if (binding && !closed) {
          release();
          message = text("驱动服务启动超时，可重试。", "Driver service timed out. Try again.");
          refresh();
        }
      };
  private final Shizuku.OnBinderReceivedListener connected = this::refresh;
  private final Shizuku.OnBinderDeadListener dead =
      () -> {
        if (!closed) {
          release();
          refresh();
        }
      };
  private final Shizuku.OnRequestPermissionResultListener permission =
      (id, res) -> {
        if (!closed && id == 400) {
          if (res == PackageManager.PERMISSION_GRANTED) start();
          else {
            release();
            message = text("授权已拒绝，可到 Shizuku 的授权应用管理中修改。", "Permission denied. Check Authorized apps in Shizuku.");
            refresh();
          }
        }
      };

  ShellLink(Activity activity, View view) {
    context = activity.getApplicationContext();
    prefs = ObserverApp.prefs(context);
    this.view = view;
    args =
        new Shizuku.UserServiceArgs(new ComponentName(activity, BatteryReader.class))
            .tag("rootward-diagnostics")
            .version(11)
            .daemon(false)
            .processNameSuffix("battery_reader");
  }

  void open() {
    Shizuku.addBinderReceivedListenerSticky(connected, main);
    Shizuku.addBinderDeadListener(dead, main);
    Shizuku.addRequestPermissionResultListener(permission);
    refresh();
  }

  private static boolean live(IBinder gateway, IBatteryReader service) {
    try {
      return gateway != null
          && Shizuku.getBinder() == gateway
          && gateway.pingBinder()
          && ObserverApp.shellPermission()
          && Shizuku.getUid() == 2000
          && service != null
          && service.asBinder().pingBinder();
    } catch (RuntimeException e) {
      return false;
    }
  }

  int mode() {
    return live(server, reader) ? observed : ChargeBehaviour.UNAVAILABLE;
  }

  android.os.Bundle healthSnapshot() {
    return live(server, reader) ? gauge : null;
  }

  boolean canWrite() {
    int state = mode();
    return !closed
        && !busy
        && !prefs.getBoolean("cruise", false)
        && !observedBattery.isEmpty()
        && (state == ChargeBehaviour.AUTO || state == ChargeBehaviour.INHIBITED);
  }

  private String text(String zh, String en) {
    return CareLanguage.text(context, zh, en);
  }

  private String describe(int state) {
    switch (state) {
      case ChargeBehaviour.AUTO:
        return text("驱动为系统自动充电（auto）。", "The driver reports automatic charging (auto).");
      case ChargeBehaviour.INHIBITED:
        return text("驱动已暂停充电（inhibit-charge）。", "The driver reports charging paused (inhibit-charge).");
      case ChargeBehaviour.DENIED:
        return text("ADB shell 无权读写标准充电模式。", "ADB shell lacks access to the standard charging mode.");
      case ChargeBehaviour.EXTERNAL:
        return text("驱动已选择其他模式，保留当前设置。", "The driver reports a different mode. Current settings are retained.");
      case ChargeBehaviour.UNCONFIRMED:
        return text("驱动结果未确认，请刷新后核对当前模式。", "Driver state unconfirmed. Refresh to check the mode.");
      default:
        return text("未发现可控的标准充电模式，可使用记录与提醒。", "No supported driver control found. Recording and alerts are available.");
    }
  }

  void refresh() {
    if (closed) return;
    try {
      if (!Shizuku.pingBinder()) {
        release();
        view.show(text("在 Shizuku 中通过无线调试或已配对电脑启动服务。系统电池读数与提醒可独立使用。", "Start Shizuku with wireless debugging or a paired computer. Android readings and alerts work independently."), text("检查连接", "Check connection"), true);
        return;
      }
      if (server != null && Shizuku.getBinder() != server) release();
      if (Shizuku.getVersion() < 11) {
        release();
        view.show(text("需要支持授权请求和用户服务的 Shizuku。请更新管理器。", "Update Shizuku to a version that supports permission requests and UserService."), text("检查连接", "Check connection"), true);
        return;
      }
      if (!ObserverApp.shellPermission()) {
        if (server != null) release();
        view.show(message != null ? message : text("授权后可读取驱动与 USB 测点，检查此机型是否支持充电控制。", "Grant access to read driver and USB data and check charging control support."), text("授权并读取驱动", "Grant access and read driver"), true);
        return;
      }
      if (Shizuku.getUid() != 2000) {
        release();
        view.show(text("请以无线调试或电脑 ADB 方式启动 Shizuku，以获得 ADB shell 身份。", "Start Shizuku via wireless debugging or ADB on a computer to use the shell identity."), text("检查连接", "Check connection"), true);
        return;
      }
      if (reader != null && !reader.asBinder().pingBinder()) {
        release();
        message = text("驱动服务已断开，请重新读取。", "Driver service disconnected. Refresh to reconnect.");
      }
      String detail = message != null ? message : binding ? text("正在连接驱动服务…", "Connecting to the driver service…") : text("已获 shell 授权，可读取驱动。", "Shell access granted. Ready to read the driver.");
      if (report != null) detail += "\n" + report;
      view.show(detail, text("刷新驱动读数", "Refresh driver readings"), !binding && !busy);
    } catch (RuntimeException e) {
      release();
      view.show(text("Shizuku 暂不可用，请检查服务后重试。", "Shizuku is unavailable. Check the service and try again."), text("检查连接", "Check connection"), true);
    }
  }

  void act() {
    if (closed || binding || busy) return;
    try {
      if (!Shizuku.pingBinder() || Shizuku.getVersion() < 11) {
        refresh();
        return;
      }
      if (!ObserverApp.shellPermission()) {
        Shizuku.requestPermission(400);
        return;
      }
      start();
    } catch (RuntimeException e) {
      release();
      message = text("无法请求 Shizuku 服务。", "Could not request the Shizuku service.");
      refresh();
    }
  }

  private void start() {
    if (closed || binding || busy) return;
    try {
      if (!Shizuku.pingBinder() || !ObserverApp.shellPermission() || Shizuku.getUid() != 2000) {
        refresh();
        return;
      }
      if (live(server, reader)) {
        run(ChargeBehaviour.PROBE);
        return;
      }
      release();
      server = Shizuku.getBinder();
      binding = true;
      connection =
          new ServiceConnection() {
            public void onServiceConnected(ComponentName n, IBinder b) {
              main.post(
                  () -> {
                    if (closed || connection != this) return;
                    binding = false;
                    main.removeCallbacks(timeout);
                    reader = IBatteryReader.Stub.asInterface(b);
                    if (!live(server, reader)) {
                      disconnected(this);
                      return;
                    }
                    Consumer<Boolean> waiting = waitingForUsage;
                    waitingForUsage = null;
                    if (waiting != null) waiting.accept(true);
                    else run(ChargeBehaviour.PROBE);
                  });
            }

            public void onServiceDisconnected(ComponentName n) {
              main.post(() -> disconnected(this));
            }
          };
      Shizuku.bindUserService(args, connection);
      main.postDelayed(timeout, 12000);
      refresh();
    } catch (RuntimeException e) {
      release();
      message = text("驱动服务启动失败，请确认授权并重试。", "Could not start the driver service. Check permissions and retry.");
      refresh();
    }
  }

  private void disconnected(ServiceConnection old) {
    if (closed || connection != old) return;
    release();
    message = text("驱动服务已断开，请重新读取。", "Driver service disconnected. Refresh to reconnect.");
    refresh();
  }

  void nightUsage(io.local.rootward.analysis.DeviceDiagnostics.Result callback) {
    readUsage(true, answer -> callback.accept(answer.startsWith("{") ? answer : ""));
  }

  void appUsage(Consumer<String> callback) {
    readUsage(false, callback);
  }

  private void readUsage(boolean night, Consumer<String> callback) {
    if (closed) return;
    if (busy || waitingForUsage != null) {
      callback.accept(text("另一项诊断正在进行，请稍后重试。", "Diagnostics are in progress. Try again shortly."));
      return;
    }
    final IBinder gateway = server;
    final IBatteryReader target = reader;
    if (!live(gateway, target)) {
      try {
        if (ObserverApp.shellPermission() && Shizuku.pingBinder() && Shizuku.getUid() == 2000) {
          if (!binding) start();
          if (binding) {
            waitingForUsage = connected -> {
              if (connected) readUsage(night, callback);
              else callback.accept(text("Shizuku 连接失败或超时，请检查服务后重试。", "Could not connect to Shizuku. Check the service and retry."));
            };
            return;
          }
        }
      } catch (RuntimeException ignored) {
      }
      callback.accept(text("请先用 ADB 模式启动 Shizuku，并在上方的驱动诊断中授权。", "Start Shizuku in ADB mode and grant access in Driver diagnostics."));
      return;
    }
    final int generation = session;
    busy = true;
    refresh();
    worker.execute(
        () -> {
          String report = text("Shizuku 连接已断开，请重新读取。", "Shizuku disconnected. Refresh and try again.");
          try {
            if (generation == session && live(gateway, target)) {
              report = night ? target.nightWakeStats() : target.appBatteryUsage();
            }
          } catch (RemoteException | RuntimeException ignored) {
          }
          String answer = report;
          main.post(
              () -> {
                if (closed) return;
                if (generation == session) {
                  busy = false;
                  refresh();
                }
                callback.accept(
                    generation == session && live(gateway, target) ? answer : text("Shizuku 连接已变更，请重试。", "Shizuku session changed. Try again."));
              });
        });
  }

  void oem(String id,String before,String goal,LimitsResult cb) {
    int g=session; IBinder gateway=server; IBatteryReader service=reader;
    if(closed || busy || !live(gateway,service)) {cb.accept(null); return;}
    long deadline=android.os.SystemClock.elapsedRealtime()+15000;
    busy=true;refresh();
    worker.execute(()->{
      android.os.Bundle r=null;
      try {
        if(g==session && live(gateway,service) && (goal.isEmpty() || !prefs.getBoolean("cruise",false)))
          r=service.oemPolicy(id,before,goal,deadline);
      }catch(RemoteException | RuntimeException ignored){}
      android.os.Bundle result=r;
      main.post(()->{if(closed)return; if(g==session){busy=false;refresh();}
        cb.accept(g==session && live(gateway,service)?result:null);});
    });
  }
  interface LimitsResult {
    void accept(android.os.Bundle result);
  }

  void nativeLimit(
      android.os.Bundle before, int side, int value, boolean undo, LimitsResult callback) {
    final int generation = session;
    final IBinder gateway = server;
    final IBatteryReader target = reader;
    final boolean change = side != NativeLimits.READ;
    final long deadline = android.os.SystemClock.elapsedRealtime() + 15000;
    if (closed
        || busy
        || !live(gateway, target)
        || (change
            && (before.getInt("session", -1) != generation || prefs.getBoolean("cruise", false)))) {
      callback.accept(null);
      return;
    }
    busy = true;
    refresh();
    worker.execute(
        () -> {
          android.os.Bundle result = null;
          try {
            result =
                NativeLimitJournal.transact(
                    context,
                    before,
                    side,
                    value,
                    undo,
                    (endpoint, percent) -> {
                      if (generation != session
                          || !live(gateway, target)
                          || (endpoint != NativeLimits.READ && prefs.getBoolean("cruise", false)))
                        throw new RemoteException();
                      return target.nativeLimit(
                          before.getString("id", ""),
                          before.getInt("start", -1),
                          before.getInt("end", -1),
                          endpoint,
                          percent,
                          deadline);
                    });
          } catch (RemoteException | RuntimeException ignored) {
            // Report missing acknowledgement even when the driver might have accepted the change.
          }
          final android.os.Bundle answer = result;
          main.post(
              () -> {
                if (closed) return;
                if (generation != session) {
                  callback.accept(null);
                  return;
                }
                busy = false;
                refresh();
                if (answer != null) answer.putInt("session", generation);
                callback.accept(live(gateway, target) ? answer : null);
              });
        });
  }

  void setPaused(boolean pause) {
    if (!canWrite()) {
      refresh();
      return;
    }
    run(pause ? ChargeBehaviour.PAUSE : ChargeBehaviour.RESUME);
  }

  private void run(int action) {
    final IBatteryReader target = reader;
    final IBinder gateway = server;
    final int generation = session;
    final int expected = observed;
    final String expectedBattery = observedBattery;
    busy = true;
    observed = ChargeBehaviour.UNAVAILABLE;
    message = action == ChargeBehaviour.PROBE ? text("正在读取驱动…", "Reading the driver…") : text("正在核对驱动并回读操作结果…", "Checking the driver and verifying the result…");
    refresh();
    worker.execute(
        () -> {
          try {
            if (generation != session || !live(gateway, target)) throw new RemoteException();
            android.os.Bundle snapshot = action == ChargeBehaviour.PROBE ? target.readDiagnostics() : null;
            if (generation != session || !live(gateway, target)) throw new RemoteException();
            android.os.Bundle readMode = target.chargeMode("", ChargeBehaviour.PROBE);
            String battery = readMode.getString("id", "");
            int result = readMode.getInt("mode", ChargeBehaviour.UNCONFIRMED);
            if (battery.isEmpty() && (result == ChargeBehaviour.AUTO
                || result == ChargeBehaviour.INHIBITED || result == ChargeBehaviour.EXTERNAL))
              result = ChargeBehaviour.UNCONFIRMED;
            String note = null;
            boolean resumed = false;
            if (action != ChargeBehaviour.PROBE) {
              if (result != expected || battery.isEmpty() || !battery.equals(expectedBattery)) {
                note = text("驱动状态已变化，请核对后再操作。", "Driver state changed. Review the current reading before continuing.");
              } else {
                if (action == ChargeBehaviour.RESUME) {
                  ResumeGuard guard = ChargeSafety.checkForAction(prefs, Reading.now(context));
                  if (!guard.canReleaseToSystem()) note = guard.message(CareLanguage.english(context));
                }
                if (note == null) {
                  if (generation != session || !live(gateway, target)) throw new RemoteException();
                  if (prefs.getBoolean("cruise", false))
                    note = text("巡航已接管驱动，请关闭巡航后手动操作。", "Automatic control is active. Turn it off before manual changes.");
                  else {
                    // The UserService checks its UID and reads back the mode after each write.
                    android.os.Bundle reply = target.chargeMode(battery, action);
                    result = reply != null && battery.equals(reply.getString("id", ""))
                        ? reply.getInt("mode", ChargeBehaviour.UNCONFIRMED) : ChargeBehaviour.UNCONFIRMED;
                    resumed = action == ChargeBehaviour.RESUME && result == ChargeBehaviour.AUTO;
                  }
                }
              }
            }
            final int actual = result;
            final String notice = note;
            final boolean confirmedResume = resumed;
            main.post(
                () -> {
                  if (closed || generation != session) return;
                  if (!live(gateway, target)) {
                    disconnected(connection);
                    return;
                  }
                  busy = false;
                  observed = actual;
                  observedBattery = battery;
                  if (snapshot != null) {
                    report = snapshot.getString("report");
                    gauge = snapshot.getBundle("gauge");
                  }
                  message = (notice == null ? "" : notice + " ") + describe(actual);
                  if (!prefs.getBoolean("cruise", false)
                      && (actual == ChargeBehaviour.AUTO || actual == ChargeBehaviour.EXTERNAL))
                    recordRelease(confirmedResume);
                  refresh();
                });
          } catch (RemoteException | RuntimeException e) {
            main.post(
                () -> {
                  if (closed || generation != session) return;
                  release();
                  message =
                      action == ChargeBehaviour.PROBE ? text("读取失败，请重新连接。", "Reading failed. Reconnect and retry.") : text("驱动未返回确认，充电模式可能已改变。请重新读取。", "No driver confirmation. The charging mode may have changed. Read it again.");
                  refresh();
                });
          }
        });
  }

  private void recordRelease(boolean manualResume) {
    boolean pending =
        prefs.getBoolean("cruiseOwned", false) || prefs.getBoolean("cruiseUncertain", false);
    if (!pending && !manualResume) return;
    SharedPreferences.Editor edit =
        prefs.edit().putBoolean("cruiseOwned", false).putBoolean("cruiseUncertain", false);
    if (manualResume
        && prefs.getBoolean("watch", false)
        && prefs.getInt("phase", ChargePhase.FILL) == ChargePhase.WAIT) {
      Reading reading = Reading.now(context);
      if (reading != null
          && reading.level > prefs.getInt("low", 50)
          && reading.level < prefs.getInt("high", 75)) {
        BoostPlan.clear(edit).putInt("phase", ChargePhase.MANUAL);
        context.getSystemService(android.app.NotificationManager.class).cancel(BoostPlan.NOTICE);
      }
    }
    edit.apply();
  }

  private void release() {
    ++session;
    Consumer<Boolean> waiting = waitingForUsage;
    waitingForUsage = null;
    if (waiting != null && !closed) waiting.accept(false);
    ServiceConnection old = connection;
    connection = null;
    server = null;
    reader = null;
    binding = busy = false;
    observed = ChargeBehaviour.UNAVAILABLE;
    report = message = null;
    gauge = null;
    main.removeCallbacks(timeout);
    if (old != null) {
      try {
        Shizuku.unbindUserService(args, old, true);
      } catch (RuntimeException ignored) {
      }
    }
  }

  void close() {
    closed = true;
    release();
    worker.shutdownNow();
    Shizuku.removeBinderReceivedListener(connected);
    Shizuku.removeBinderDeadListener(dead);
    Shizuku.removeRequestPermissionResultListener(permission);
  }
}
