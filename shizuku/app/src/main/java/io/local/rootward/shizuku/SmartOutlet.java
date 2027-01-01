package io.local.rootward.shizuku;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import io.github.rootleaf.ui.CareLanguage;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * All network and ownership changes run in order, including configuration and explicit recovery.
 */
final class SmartOutlet {
  interface Done {
    void result(String text);
  }

  private static final ExecutorService IO = Executors.newSingleThreadExecutor();
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static volatile Sample latest;
  private static long lastAttempt;
  private static boolean queued;

  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("home_assistant", 0);
  }

  private static final class Sample {
    final String request;
    final long until, at = SystemClock.elapsedRealtime();

    Sample(String request, long until) {
      this.request = request;
      this.until = until;
    }

    String current(SharedPreferences policy) {
      return SystemClock.elapsedRealtime() - at > 150000
              || (until > 0
                  && (System.currentTimeMillis() >= until
                      || BoostPlan.start(policy) <= 0 || System.currentTimeMillis() < BoostPlan.start(policy)
                      || BoostPlan.end(policy) != until
                      || (!BoostPlan.departure(policy) && policy.getInt("phase", 0) != ChargePhase.WAIT)))
          ? "unknown"
          : request;
    }
  }

  static synchronized void observe(Context c, String request, long until) {
    if (!prefs(c).getBoolean("active", false)) return;
    Sample previous = latest;
    latest = new Sample(request, until);
    if (previous != null
        && previous.request.equals(request)
        && previous.until == until
        && latest.at - lastAttempt < 45000) return;
    enqueue(c.getApplicationContext());
  }

  private static synchronized void enqueue(Context c) {
    if (queued) return;
    queued = true;
    IO.execute(
        () -> {
          synchronized (SmartOutlet.class) {
            queued = false;
            lastAttempt = SystemClock.elapsedRealtime();
          }
          sync(c);
        });
  }

  private static String desired(Context c) {
    SharedPreferences policy = ObserverApp.prefs(c);
    Reading reading = Reading.now(c);
    ResumeGuard guard = ChargeSafety.checkForAction(policy, reading);
    if (!prefs(c).getBoolean("active", false) || !policy.getBoolean("watch", false))
      return guard.stopRequest();
    if (guard.mustPause()) return "pause";
    Sample s = latest;
    if (s == null) return "unknown";
    String request = s.current(policy);
    return "allow".equals(request)
        ? ChargeSafety.recheckAllow(c, policy, reading, s.until > 0) : request;
  }

  static synchronized void stop(Context c, Runnable finished) {
    SharedPreferences p = prefs(c);
    latest = null;
    if (p.getBoolean("active", false) || !p.getString("owner", "").isEmpty()) {
      p.edit().putBoolean("active", false).apply();
      Context app = c.getApplicationContext();
      IO.execute(
          () -> {
            sync(app);
            MAIN.post(finished);
          });
    } else finished.run();
  }

  private static OutletClient api(SharedPreferences p) throws Exception {
    if ("shelly".equals(p.getString("backend","ha"))) {
      return new ShellyPlug(p.getString("origin",""),p.getString("entity",""),OutletSecret.open(p.getString("secret","")));
    }
    return new HaSwitch(
        p.getString("origin", ""),
        p.getString("entity", ""),
        OutletSecret.open(p.getString("secret", "")));
  }

  private static void meter(SharedPreferences p,HaSwitch.State state) {
    if(!state.meter.isEmpty()) p.edit().putString("meter",state.meter).putLong("meterAt",System.currentTimeMillis()).apply();
  }

  private static String status(SharedPreferences p, String message) {
    p.edit().putString("status", message).putLong("checked", System.currentTimeMillis()).apply();
    return message;
  }

  private static void mark(SharedPreferences p, String value) throws IOException {
    if (!p.edit().putString("owner", value).commit()) throw new IOException("本机状态未保存");
  }

  private static String failure(Context c, Exception e) {
    String text = e.getMessage();
    if (e instanceof IOException && text != null && text.matches("Home Assistant 返回 HTTP [0-9]{3}"))
      return text;
    if (e instanceof IOException && text!=null && text.startsWith("Shelly")) return text;
    return "未确认插座状态，请检查网络、HTTPS 证书、令牌或实体"
        + (OutletNetwork.missing(c) ? "。访问局域网服务器时，请在充电插座页面授予局域网权限" : "");
  }

  private static String outcome(Context c, String message, boolean unresolved) {
    SharedPreferences p = prefs(c);
    NotificationManager nm = c.getSystemService(NotificationManager.class);
    boolean attention = unresolved && !p.getString("owner", "").isEmpty();
    if (attention
        && !p.getBoolean("needsAttention", false)
        && nm.areNotificationsEnabled()
        && (android.os.Build.VERSION.SDK_INT < 26 || nm.getNotificationChannel(WatchService.ALERT) != null)) {
      PendingIntent open =
          PendingIntent.getActivity(
              c,
              37,
              new Intent(c, MainActivity.class).setAction("io.local.rootward.shizuku.OPEN_OUTLET"),
              PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      nm.notify(
          37,
          WatchNotices.builder(c, WatchService.ALERT)
              .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
              .setContentTitle(CareLanguage.english(c) ? "Check the charger outlet" : "请核对充电插座")
              .setContentText(message)
              .setStyle(new Notification.BigTextStyle().bigText(message))
              .setContentIntent(open)
              .setAutoCancel(true)
              .build());
      p.edit().putBoolean("needsAttention", true).apply();
    } else if (!attention && p.getBoolean("needsAttention", false)) {
      nm.cancel(37);
      p.edit().remove("needsAttention").apply();
    }
    CareEvents.action(c, "充电插座", message);
    return status(p, message);
  }

  private static String sync(Context c) {
    SharedPreferences p = prefs(c);
    String own = p.getString("owner", "");
    if (own.isEmpty() && !prefs(c).getBoolean("active", false)) return outcome(c, "插座联动已关闭。", false);
    try {
      OutletClient api = api(p);
      HaSwitch.State s = api.read();
      meter(p,s);
      String request = desired(c);
      OutletPolicy.Step step = OutletPolicy.decide(request, s.mode, s.changed, own);
      if (step == OutletPolicy.Step.CLEAR) {
        mark(p, "");
        step = OutletPolicy.decide(request, s.mode, s.changed, "");
      }
      if (!s.known()) return outcome(c, "插座离线或状态未知，请核对供电。", true);
      if (step == OutletPolicy.Step.UNCERTAIN)
        return outcome(c, "上一次断电回执不完整。请核对插座，需要时手动恢复供电。", true);
      if ("stop_during_fault".equals(request) && s.mode.equals("off") && !p.getString("owner", "").isEmpty())
        return outcome(c, CareLanguage.english(c)
            ? "Outlet still off. Check battery health, level and temperature before restoring power manually."
            : "插座保持断电。请核对电池健康、电量和温度，满足条件后可手动恢复供电。", true);
      if (step == OutletPolicy.Step.NONE)
        return outcome(
            c,
            "插座报告"
                + (s.mode.equals("on") ? "通电。" : "断电。")
                + (s.mode.equals("off") && p.getString("owner", "").isEmpty()
                    ? "原本已断电，归根不会自动开启。"
                    : ""),
            false);
      boolean on = step == OutletPolicy.Step.ON;
      // A lost response may mean the action took effect. Before either
      // direction, durably revoke automatic retries until a confirmed read.
      mark(p, OutletPolicy.PENDING);
      if (!desired(c).equals(request)) {
        mark(p, on ? own : "");
        enqueue(c);
        return "策略已更新";
      }
      CareEvents.action(c, "充电插座", on ? "准备请求恢复供电。" : "准备请求停止供电。");
      api.set(on);
      CareEvents.action(c, "充电插座", on ? "已提交通电指令，待回读。" : "已提交断电指令，待回读。");
      HaSwitch.State actual = api.read();
      meter(p,actual);
      if (!api.confirms(s,actual,on))
        return outcome(c, "指令已发送，插座回读尚未确认。", true);
      mark(p, on ? "" : actual.changed);
      return outcome(c, on ? "已回读：插座恢复通电。" : "已回读：插座停止供电。", false);
    } catch (Exception e) {
      return outcome(c, failure(c, e) + "。上一次动作可能仍然有效。", true);
    }
  }

  private static void reply(Done done, String text) {
    MAIN.post(() -> done.result(text));
  }

  static void setup(Context c, String origin, String entity, String token, Done done) {
    setup(c,origin,entity,token,false,done);
  }
  static void setup(Context c, String origin, String entity, String token, boolean shelly, Done done) {
    Context app = c.getApplicationContext();
    IO.execute(
        () -> {
          SharedPreferences p = prefs(app);
          try {
            if (p.getBoolean("active", false) || !p.getString("owner", "").isEmpty()) {
              reply(done, "请先停用联动并核对上次断电状态，再更换配置。");
              return;
            }
            OutletClient api;
            String host, target;
            if (shelly) {
              ShellyPlug plug=new ShellyPlug(origin,"",token);
              target=plug.verify(); host=plug.origin; api=plug;
            } else {
              HaSwitch ha=new HaSwitch(origin, entity, token);
              target=ha.entity; host=ha.origin; api=ha;
            }
            HaSwitch.State s = api.read();
            if (!s.known()) {
              reply(done, "实体未回报可用的开关状态。");
              return;
            }
            if (!p.edit()
                .putString("secret", OutletSecret.seal(token))
                .putString("origin", host).putString("backend",shelly?"shelly":"ha")
                .putString("meter",s.meter).putLong("meterAt",System.currentTimeMillis())
                .putString("entity", target)
                .commit()) throw new IOException();
            reply(done, status(p, "连接验证成功，插座报告" + (s.mode.equals("on") ? "通电。" : "断电。")));
          } catch (IllegalArgumentException e) {
            reply(done, e.getMessage());
          } catch (Exception e) {
            reply(done, failure(app, e));
          }
        });
  }

  static void check(Context c, boolean recover, Done done) {
    Context app = c.getApplicationContext();
    IO.execute(
        () -> {
          SharedPreferences p = prefs(app);
          try {
            OutletClient api = api(p);
            HaSwitch.State s = api.read();
            meter(p,s);
            if (recover && p.getBoolean("active", false)) {
              reply(done, "请先停用联动。");
              return;
            }
            if (!s.known()) {
              reply(done, outcome(app, "插座状态未知，请稍后再检查。", true));
              return;
            }
            if (recover && s.mode.equals("off")) {
              ResumeGuard guard = ChargeSafety.checkForAction(ObserverApp.prefs(app), Reading.now(app));
              if (!guard.allowed()) {
                reply(done, outcome(app, guard.message(CareLanguage.english(app)), true));
                return;
              }
              if (p.getBoolean("active", false)) {
                reply(done, CareLanguage.text(app, "请先停用联动。", "Turn off outlet automation first."));
                return;
              }
              CareEvents.action(app, "充电插座", "准备按用户要求恢复供电。");
              api.set(true);
              CareEvents.action(app, "充电插座", "用户通电指令已提交，待回读。");
              HaSwitch.State actual = api.read();
              meter(p, actual);
              if (!api.confirms(s, actual, true)) {
                reply(done, outcome(app, CareLanguage.english(app)
                    ? "Power request sent. The outlet did not confirm the change."
                    : "通电指令已提交，插座回读尚未确认。", true));
                return;
              }
              s = actual;
            }
            if (s.known() && s.mode.equals("on") && !p.getString("owner", "").isEmpty()) mark(p, "");
            reply(
                done,
                outcome(
                    app,
                    s.mode.equals("on") ? "插座报告通电。" : s.mode.equals("off") ? "插座报告断电。" : "插座状态未知。",
                    !s.known() || OutletPolicy.PENDING.equals(p.getString("owner", ""))));
          } catch (Exception e) {
            reply(done, outcome(app, failure(app, e), true));
          }
        });
  }

  static void enable(Context c, boolean active) {
    prefs(c).edit().putBoolean("active", active).apply();
    latest = null;
    if (!active) enqueue(c.getApplicationContext());
  }

  static void forget(Context c, Done done) {
    Context app = c.getApplicationContext();
    IO.execute(
        () -> {
          SharedPreferences p = prefs(app);
          if (p.getBoolean("active", false)) {
            reply(done, "请先关闭联动。");
            return;
          }
          if (!p.edit().clear().commit()) {
            reply(done, "移除配置失败，请重试。");
            return;
          }
          app.getSystemService(NotificationManager.class).cancel(37);
          reply(done, "本机插座配置与加密令牌已移除。");
        });
  }

  private SmartOutlet() {}
}
