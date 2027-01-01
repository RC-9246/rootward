package io.local.accpanel;

import static io.github.rootleaf.ui.CareLanguage.text;

import android.app.AlertDialog;
import android.os.Build;
import android.widget.*;
import io.local.rootward.analysis.CycleReport;
import io.local.rootward.analysis.WakeStats;
import io.local.rootward.shizuku.AnalysisTools;
import io.local.rootward.shizuku.RootSampling;
import java.text.DateFormat;
import java.util.Date;

final class RootTools {
  interface Done {
    void show(String text);
  }

  interface Job {
    String run() throws Exception;
  }

  static void work(MainActivity a, Job job, Done done) {
    MainActivity.ACC_WORK.execute(
        () -> {
          try {
            String value = job.run();
            a.runOnUiThread(
                () -> {
                  if (!a.isDestroyed() && !a.isFinishing()) done.show(value);
                });
          } catch (Exception e) {
            String why = e.getMessage() == null ? text(a, "未确认结果，请刷新。", "Result unconfirmed. Refresh and try again.") : e.getMessage();
            a.runOnUiThread(
                () -> {
                  if (!a.isDestroyed() && !a.isFinishing()) message(a, text(a, "操作未确认", "Action unconfirmed"), why);
                });
          }
        });
  }

  static void call(MainActivity a, String action, int lo, int hi, Done done) {
    work(a, () -> AccBackend.tools(a.raw(R.raw.rootward_tools), action, lo, hi), done);
  }

  static String field(String s, String name) {
    for (String l : s.split("\n"))
      if (l.startsWith(name + "=")) return l.substring(name.length() + 1);
    return "";
  }

  static void message(MainActivity a, String title, String body) {
    new AlertDialog.Builder(a)
        .setTitle(title)
        .setMessage(body)
        .setPositiveButton(text(a, "关闭", "Close"), null)
        .show();
  }

  static void confirm(MainActivity a, String title, String body, Runnable yes) {
    new AlertDialog.Builder(a)
        .setTitle(title)
        .setMessage(body)
        .setPositiveButton(text(a, "确认", "Confirm"), (d, w) -> yes.run())
        .setNegativeButton(text(a, "取消", "Cancel"), null)
        .show();
  }

  static void show(MainActivity a) {
    boolean record = RootSampling.recording(a);
    String[] entries = {
      text(a, "巡航运行检查与恢复", "Check or recover ACC"),
      text(a, "验证本轮跨插拔巡航", "Check hold across reconnects"),
      text(a, "慢充限流与恢复", "Limit or restore charging current"),
      text(a, "容量、待机、配件与部件能耗", "Capacity, standby, accessories and power"),
      record ? text(a, "停止后台养护采样", "Stop background sampling") : text(a, "开启后台养护采样", "Start background sampling"),
      text(a, "低温暂停与回温恢复", "Cold pause and recovery"),
      text(a, "跟随系统闹钟补电", "Charge before the next alarm")
    };
    new AlertDialog.Builder(a)
        .setTitle(text(a, "巡航检查与养护工具", "Charging and care tools"))
        .setItems(
            entries,
            (d, i) -> {
              switch (i) {
                case 0:
                  call(a, "status", 0, 0, r -> runtime(a, r));
                  break;
                case 1:
                  call(a, "status", 0, 0, r -> cycle(a, r));
                  break;
                case 2:
                  call(a, "status", 0, 0, r -> slow(a, r));
                  break;
                case 3:
                  analysis(a);
                  break;
                case 4:
                  confirm(
                      a,
                      entries[i],
                      record ? text(a, "已保存的容量档案和配件记录可以继续查看。", "Saved capacity and accessory records remain available.") : text(a, "约每分钟读取本机电池和 ACC 状态，保留近 30 天样本及每月容量摘要。", "Read battery and ACC status about once a minute. Keep 30 days of samples and monthly capacity summaries on this device."),
                      () -> {
                        RootSampling.record(a, !record);
                        if (!record) notifications(a);
                      });
                  break;
                case 5:
                  call(a, "status", 0, 0, r -> cold(a, r));
                  break;
                case 6:
                  if (RootAlarm.enabled(a) || RootAlarm.prefs(a).getBoolean("leased", false))
                    alarm(a, "");
                  else call(a, "status", 0, 0, r -> alarm(a, r));
                  break;
              }
            })
        .setNegativeButton(text(a, "关闭", "Close"), null)
        .show();
  }

  static void analysis(MainActivity a) {
    AnalysisTools.show(
        a,
        cb ->
            MainActivity.ACC_WORK.execute(
                () -> {
                  String result = "";
                  Process run = null;
                  try {
                    run =
                        new ProcessBuilder(
                                "su",
                                "-c",
                                "/system/bin/dumpsys -t 6 batterystats -c --charged")
                            .redirectErrorStream(true)
                            .start();
                    result =
                        WakeStats.read(
                            run.getInputStream(), android.os.Process.myUid());
                    if (run.waitFor() != 0) result = "";
                  } catch (Exception ignored) {
                  } finally {
                    if (run != null) run.destroy();
                  }
                  String value = result;
                  a.runOnUiThread(
                      () -> {
                        if (!a.isDestroyed()) cb.accept(value);
                      });
                }));
  }

  static void notifications(MainActivity a) {
    if (Build.VERSION.SDK_INT >= 33
        && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED)
      a.requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 53);
  }

  static String time(long t) {
    return DateFormat.getDateTimeInstance().format(new Date(t));
  }

  static void runtime(MainActivity a, String r) {
    String freeze = field(r, "freezer"),
        plugin = field(r, "plugin"),
        tick = field(r, "tick"),
        when = text(a, "尚无本进程的处理记录", "No checkpoint from this process yet");
    try {
      when = time(Long.parseLong(tick) * 1000);
    } catch (NumberFormatException ignored) {
    }
    AlertDialog.Builder b =
        new AlertDialog.Builder(a)
            .setTitle(text(a, "巡航运行检查", "Hold diagnostics"))
            .setMessage(
                text(a, "插件　", "Plug-in  ")
                    + (plugin.equals("current")
                        ? text(a, "当前版本已载入", "Current version loaded")
                        : plugin.equals("previous") ? text(a, "已安装旧版本", "Older version installed") : text(a, "待核对", "Unconfirmed"))
                    + text(a, "\n系统冻结状态　", "\nSystem freeze state  ")
                    + (freeze.equals("frozen")
                        ? text(a, "已确认冻结", "Frozen")
                        : freeze.equals("active") ? text(a, "当前未冻结", "Active") : text(a, "系统未提供确定读数", "Unavailable"))
                    + text(a, "\n最近处理电池状态　", "\nLast battery check  ")
                    + when
                    + text(a, "\n检查点约两分钟更新。休眠和等待插线会延长间隔。", "\nCheckpoints update roughly every two minutes. Sleep or waiting for power can extend the interval."))
            .setPositiveButton(text(a, "刷新", "Refresh"), (d, w) -> call(a, "status", 0, 0, v -> runtime(a, v)))
            .setNegativeButton(text(a, "关闭", "Close"), null);
    if (freeze.equals("frozen") && field(r, "hierarchy").equals("v1"))
      b.setNeutralButton(
          text(a, "恢复 ACC", "Recover ACC"),
          (d, w) ->
              confirm(
                  a,
                  text(a, "恢复已冻结的 ACC", "Unfreeze ACC"),
                  text(a, "将已核对身份的 ACC 进程及其睡眠子进程移出冻结组，随后读回运行状态。", "Move the verified ACC process and its sleep subprocesses out of the frozen group, then check the process state again."),
                  () -> call(a, "recover", 0, 0, v -> runtime(a, v))));
    else if (!plugin.equals("current")) b.setNeutralButton(text(a, "载入新版插件", "Load update"), (d, w) -> upgrade(a));
    b.show();
  }

  static void upgrade(MainActivity a) {
    confirm(
        a,
        text(a, "更新巡航插件", "Update hold plug-in"),
        text(a, "保留本轮阶段及有效授权，按需重启一次 ACC。新版依赖真实温度。温度失效、健康异常或已有健康读数中断时会暂停充电。",
            "Keep the current phase and valid requests. ACC may restart once. Charging pauses if temperature is unavailable, health is abnormal or a previously available health reading disappears."),
        () ->
            work(
                a,
                () -> {
                  AccBackend.State s = AccBackend.read();
                  if (!Boolean.TRUE.equals(s.cableHold))
                    throw new java.io.IOException(text(a, "请先在充电控制开启跨插拔巡航。", "Enable hold across reconnects in Charging controls first."));
                  AccBackend.setCableHold(true, a.readHoldPlugin(), false);
                  return AccBackend.tools(a.raw(R.raw.rootward_tools), "status", 0, 0);
                },
                r -> {
                  a.refresh();
                  runtime(a, r);
                }));
  }

  static void cycle(MainActivity a, String r) {
    if (!field(r, "recording").equals("true")) {
      if (!field(r, "plugin").equals("current")) {
        runtime(a, r);
        return;
      }
      confirm(
          a,
          text(a, "验证本轮跨插拔巡航", "Check hold across reconnects"),
          text(a, "ACC 将在后台记录电量、USB 连接、驱动状态和带符号净电流。按平常方式使用，随时可回来查看。", "ACC will log charge level, USB connection, driver status and signed net current in the background. Return here to review the results."),
          () -> call(a, "cycle-start", 0, 0, v -> message(a, text(a, "巡航验证", "Hold check"), text(a, "已开始记录。", "Recording started."))));
    } else
      call(
          a,
          "cycle-read",
          0,
          0,
          v ->
              new AlertDialog.Builder(a)
                  .setTitle(text(a, "本轮巡航实测", "Hold observations"))
                  .setMessage(CycleReport.describe(v, "USB "))
                  .setPositiveButton(text(a, "关闭", "Close"), null)
                  .setNeutralButton(
                      text(a, "结束并清除此轮", "Stop and clear"),
                      (d, w) ->
                          confirm(
                              a,
                              text(a, "清除此轮观测", "Clear this run"),
                              text(a, "此操作会清除本轮验证样本。日常充电策略继续运行。", "Delete the samples from this run. Your regular charging policy stays active."),
                              () ->
                                  call(
                                      a,
                                      "cycle-stop",
                                      0,
                                      0,
                                      result -> message(a, text(a, "巡航验证", "Hold check"), text(a, "本轮记录已清除。", "This run was cleared.")))))
                  .show());
  }

  static void slow(MainActivity a, String r) {
    String base = field(r, "rate"), driver = field(r, "driver_ua"), saved = field(r, "saved_rate");
    String detail =
        text(a, "ACC 配置　", "ACC setting  ")
            + (base.equals("default") ? text(a, "设备默认", "Device default") : base + " mA")
            + text(a, "\n驱动恒流设定　", "\nDriver limit  ")
            + (driver.isEmpty() ? text(a, "未提供", "Unavailable") : driver + " µA")
            + text(a, "\n电池实际净电流与温度可在仪表盘查看。档位需要设备实际接受且读回一致。", "\nSee net battery current and temperature on the dashboard. The driver must accept the limit and report the same value.");
    AlertDialog.Builder b =
        new AlertDialog.Builder(a)
            .setTitle(text(a, "慢充限流", "Charging current limit"))
            .setMessage(detail)
            .setNegativeButton(text(a, "关闭", "Close"), null);
    if (!saved.isEmpty())
      b.setPositiveButton(text(a, "恢复原限流", "Restore"), (d, w) -> call(a, "undo", 0, 0, v -> message(a, text(a, "慢充限流", "Charging current limit"), v)));
    else if (field(r, "current_sensor").equals("true"))
      b.setPositiveButton(
          text(a, "选择档位", "Choose limit"),
          (d, w) ->
              new AlertDialog.Builder(a)
                  .setTitle(text(a, "电池恒流上限", "Battery current limit"))
                  .setItems(
                      new String[] {"500 mA", "750 mA", "1000 mA"},
                      (x, i) -> {
                        int ma = new int[] {500, 750, 1000}[i];
                        confirm(
                            a,
                            text(a, "应用 ", "Apply ") + ma + " mA",
                            text(a, "将保存原档位，提交给 ACC 并读取驱动恒流设定。", "Save the original setting, apply the new limit with ACC and check the driver reading."),
                            () -> call(a, "slow", ma, 0, v -> message(a, text(a, "慢充限流", "Charging current limit"), v)));
                      })
                  .setNegativeButton(text(a, "取消", "Cancel"), null)
                  .show());
    b.show();
  }

  static EditText number(MainActivity a, LinearLayout l, String label, int value) {
    TextView t = new TextView(a);
    t.setText(label);
    l.addView(t);
    EditText e = new EditText(a);
    e.setSingleLine(true);
    e.setInputType(2);
    e.setText(Integer.toString(value));
    e.setId(android.view.View.generateViewId());
    t.setLabelFor(e.getId());
    l.addView(e);
    return e;
  }

  private static ScrollView form(MainActivity a, LinearLayout content) {
    ScrollView scroll = new ScrollView(a);
    scroll.addView(content);
    return scroll;
  }

  static void cold(MainActivity a, String r) {
    if (!field(r, "plugin").equals("current")) {
      runtime(a, r);
      return;
    }
    String cfg = field(r, "cold");
    String resume = field(r, "resume_temp");
    int warmLimit = resume.matches("[0-9]{1,2}") ? Math.min(25, Integer.parseInt(resume)) : 0;
    String[] pair = cfg.matches("[0-9]{1,2} [0-9]{1,2}") ? cfg.split(" ") : new String[] {"5", "8"};
    LinearLayout l = new LinearLayout(a);
    l.setPadding(32, 12, 32, 0);
    l.setOrientation(1);
    EditText lo = number(a, l, text(a, "电池低温暂停线（°C）", "Pause at or below (°C)"), Integer.parseInt(pair[0]));
    EditText hi = number(a, l, text(a, "回温恢复线（°C）", "Resume after warming to (°C)"), Integer.parseInt(pair[1]));
    AlertDialog b =
        new AlertDialog.Builder(a)
            .setTitle(text(a, "低温保护", "Cold protection") + " · " + (cfg.isEmpty() ? text(a, "关闭", "Off") : text(a, "开启", "On")))
            .setView(form(a, l))
            .setPositiveButton(text(a, "启用并保存", "Save"), null)
            .setNegativeButton(text(a, "取消", "Cancel"), null)
            .setNeutralButton(
                text(a, "关闭保护", "Turn off"), (d, w) -> call(a, "cold", 0, 0, v -> message(a, text(a, "低温保护", "Cold protection"), text(a, "已关闭自定义低温线。", "Custom cold limits are off."))))
            .show();
    b.getButton(-1)
        .setOnClickListener(
            v -> {
              try {
                int low = Integer.parseInt(lo.getText().toString()),
                    warm = Integer.parseInt(hi.getText().toString());
                if (low < 0 || warm <= low || warm > 25) throw new NumberFormatException();
                if (warm > warmLimit) {
                  hi.setError(warmLimit == 0 ? text(a, "未读到 ACC 恢复温度，请刷新。", "ACC resume temperature unavailable. Refresh and try again.") : text(a, "回温线不能高于 " + warmLimit + "°C。", "Use a recovery temperature up to " + warmLimit + "°C."));
                  return;
                }
                b.dismiss();
                call(
                    a,
                    "cold",
                    low,
                    warm,
                    x ->
                        message(
                            a, text(a, "低温保护", "Cold protection"), text(a, "已保存 " + low + "°C 暂停、" + warm + "°C 回温。回温后继续按原巡航阶段判定。",
                                "Saved. Pause at " + low + "°C. At " + warm + "°C, the previous hold phase applies again.")));
              } catch (NumberFormatException e) {
                hi.setError(text(a, "请满足 0 ≤ 暂停线 < 回温线 ≤ 25", "Use 0 ≤ pause < resume ≤ 25 °C"));
              }
            });
  }

  static void alarm(MainActivity a, String r) {
    boolean enabled = RootAlarm.enabled(a);
    boolean pending = RootAlarm.prefs(a).getBoolean("leased", false);
    if (!enabled && !pending && !field(r, "plugin").equals("current")) {
      runtime(a, r);
      return;
    }
    long next = RootAlarm.next(a);
    android.content.SharedPreferences p = RootAlarm.prefs(a);
    LinearLayout l = new LinearLayout(a);
    l.setPadding(32, 12, 32, 0);
    l.setOrientation(1);
    TextView info = new TextView(a);
    String clock = next < 0 ? text(a, "无法读取系统闹钟", "Alarm service unavailable")
        : next == 0 ? text(a, "系统未登记闹钟", "No alarm scheduled") : time(next);
    String status = RootAlarm.status(a);
    info.setText(clock + (status.isEmpty() ? "" : "\n" + status));
    l.addView(info);
    EditText lead = number(a, l, text(a, "闹钟前允许补电的分钟数（10–360）", "Minutes before alarm (10–360)"), p.getInt("lead", 60));
    EditText goal = number(a, l, text(a, "出发电量目标（%）", "Departure target (%)"), p.getInt("target", 75));
    AlertDialog b =
        new AlertDialog.Builder(a)
            .setTitle(text(a, "跟随系统闹钟", "Alarm charging") + " · " + (enabled ? text(a, "开启", "On") : text(a, "关闭", "Off")))
            .setView(form(a, l))
            .setPositiveButton(text(a, "确认跟随", "Follow alarm"), null)
            .setNegativeButton(text(a, "取消", "Cancel"), null)
            .setNeutralButton(
                enabled ? text(a, "停用", "Stop") : text(a, "重试撤销", "Retry removal"),
                (d, w) -> work(
                    a,
                    () -> {
                      String result = RootAlarm.stop(a);
                      RootSampling.update(a);
                      return result;
                    },
                    v -> message(a, text(a, "闹钟补电", "Alarm charging"), v)))
            .show();
    if (!enabled && !pending) b.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(android.view.View.GONE);
    b.getButton(-1)
        .setOnClickListener(
            v -> {
              try {
                int m = Integer.parseInt(lead.getText().toString()),
                    soc = Integer.parseInt(goal.getText().toString());
                if (m < 10 || m > 360 || soc < 1 || soc > 100) throw new NumberFormatException();
                work(
                    a,
                    () -> {
                      AccBackend.State s = AccBackend.read();
                      if (s.holdUpdate) throw new java.io.IOException(text(a, "请先在巡航运行检查里更新插件。", "Update the plug-in in Hold diagnostics first."));
                      if (soc < s.upper || !Boolean.TRUE.equals(s.cableHold) || !s.holdLoaded)
                        throw new java.io.IOException(text(a, "目标须达到常规上限，且巡航须已运行。", "Set a target at or above the normal upper limit and start hold first."));
                      return "";
                    },
                    x -> {
                      if (!b.isShowing()) return;
                      b.dismiss();
                      p.edit()
                          .putInt("lead", m)
                          .putInt("target", soc)
                          .putBoolean("enabled", true)
                          .apply();
                      RootSampling.update(a);
                      notifications(a);
                    });
              } catch (NumberFormatException e) {
                goal.setError(text(a, "请核对目标与提前分钟数", "Check the target and lead time."));
              }
            });
  }

  private RootTools() {}
}
