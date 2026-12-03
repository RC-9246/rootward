package io.local.rootward.analysis;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import java.util.*;
import org.json.*;

/** On-demand, private two-point measurements. No polling, alarms or wake locks. */
public final class DeviceDiagnostics {
  public interface Result {
    void accept(String value);
  }

  public interface WakeSource {
    void read(Result callback);
  }

  private static SharedPreferences prefs(Activity a) {
    return a.getSharedPreferences("measurement_pairs", 0);
  }

  private static boolean visible(Activity a) {
    return !a.isFinishing() && !a.isDestroyed();
  }

  private static String boot(Activity a) {
    try {
      if (Build.VERSION.SDK_INT >= 24) {
        int count = Settings.Global.getInt(a.getContentResolver(), "boot_count", -1);
        if (count >= 0) return "count/" + count;
      }
      try (java.io.BufferedReader reader =
          new java.io.BufferedReader(new java.io.FileReader("/proc/sys/kernel/random/boot_id"))) {
        String id = reader.readLine();
        if (id != null && id.matches("[0-9a-fA-F-]{36}")) return id;
      }
    } catch (Exception ignored) {
    }
    return "";
  }

  private static void message(Activity a, String title, String body) {
    if (visible(a))
      new AlertDialog.Builder(a)
          .setTitle(title)
          .setMessage(body)
          .setPositiveButton("关闭", null)
          .show();
  }

  private static int percent(Activity a) {
    Intent i = a.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    if (i == null || !i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return -1;
    int raw = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
        scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 0);
    return scale > 0 && raw >= 0 && raw <= scale ? Math.round(100f * raw / scale) : -1;
  }

  public static void showNight(Activity a) {
    showNight(a, null);
  }

  public static void showNight(Activity a, WakeSource source) {
    SharedPreferences p = prefs(a);
    boolean active = p.contains("night.live");
    String last = p.getString("night.result", "");
    new AlertDialog.Builder(a)
        .setTitle("夜间待机诊断")
        .setMessage(
            (active ? "睡前快照已保存。起床时读取结束快照。" : "睡前开始，起床时结束。区间内接过电时，电量差包含补入的电量。")
                + (last.isEmpty() ? "" : "\n\n上次结果\n" + last))
        .setPositiveButton(
            active ? "读取起床快照" : "保存睡前快照",
            (d, w) -> {
              String token = p.getString("night.live", null);
              if (active != (token != null)) {
                showNight(a, source);
                return;
              }
              Result result =
                  stats -> {
                    if (!visible(a) || !Objects.equals(token, p.getString("night.live", null)))
                      return;
                    try {
                      String id = boot(a);
                      long elapsed = SystemClock.elapsedRealtime(), up = SystemClock.uptimeMillis();
                      int pct = percent(a);
                      if (id.isEmpty()) {
                        message(a, "夜间待机", "无法核对本次开机标识。");
                        return;
                      }
                      if (!active) {
                        JSONObject start =
                            new JSONObject()
                                .put("boot", id)
                                .put("elapsed", elapsed)
                                .put("up", up)
                                .put("pct", pct)
                                .put("uids", stats == null ? "" : stats);
                        p.edit().putString("night.live", start.toString()).apply();
                        message(
                            a,
                            "夜间待机",
                            stats != null && stats.startsWith("{")
                                ? "睡前整机与应用快照已保存。起床时回到此页结束。"
                                : "已保存睡前整机快照。应用统计缺测，起床时仍可比较整机数据。");
                      } else {
                        JSONObject start = new JSONObject(token);
                        long duration = elapsed - start.getLong("elapsed"),
                            awake = up - start.getLong("up");
                        String report;
                        if (!id.equals(start.getString("boot"))
                            || duration <= 0
                            || awake < 0
                            || awake > duration + 10) report = "系统已重启或时间读数失效，此段无法比较。";
                        else {
                          long sleep = Math.max(0, duration - awake);
                          String level =
                              pct < 0 || start.getInt("pct") < 0
                                  ? "缺测"
                                  : start.getInt("pct") + "% → " + pct + "%";
                          report =
                              String.format(
                                  Locale.CHINA,
                                  "间隔 %.1f 分钟 · 电量 %s\n深睡 %.1f 分钟，占 %.1f%%\n\n%s",
                                  duration / 60000d,
                                  level,
                                  sleep / 60000d,
                                  100d * sleep / duration,
                                  WakeStats.compare(a, start.optString("uids"), stats));
                        }
                        p.edit().remove("night.live").putString("night.result", report).apply();
                        message(a, "夜间待机结果", report);
                      }
                    } catch (JSONException unreadable) {
                      message(a, "夜间待机", "快照无法读取，可清除后重新开始。");
                    }
                  };
              if (source == null) result.accept("");
              else source.read(result);
            })
        .setNeutralButton(active ? "放弃本次" : null, (d, w) -> p.edit().remove("night.live").apply())
        .setNegativeButton("关闭", null)
        .show();
  }

  public static void showPower(Activity a) {
    if (Build.VERSION.SDK_INT < 35) {
      message(a, "部件能耗", "此接口需要 Android 15 或更高版本，以及提供部件能耗计数的设备。");
      return;
    }
    PowerPage.show(a);
  }

  @android.annotation.TargetApi(35)
  private static final class PowerPage {
    static void show(Activity a) {
      SharedPreferences p = prefs(a);
      String saved = p.getString("power.live", null);
      String last = p.getString("power.result", "");
      android.widget.EditText label = new android.widget.EditText(a);
      label.setSingleLine();
      label.setHint("场景名称，例如低亮度播放视频");
      label.setFilters(
          new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(48)});
      AlertDialog.Builder dialog = new AlertDialog.Builder(a);
      if (saved == null) dialog.setView(label);
      dialog
          .setTitle("部件能耗对比")
          .setMessage(
              (saved == null ? "开始后使用手机一段时间，再回来查看各部件累计用电量的增量。" : "已记录开始读数，可结束本次测量。")
                  + (last.isEmpty() ? "" : "\n\n上次结果\n" + last))
          .setPositiveButton(
              saved == null ? "开始测量" : "结束并比较",
              (d, w) -> capture(a, saved, label.getText().toString().trim()))
          .setNeutralButton(
              saved != null ? "放弃本次" : null, (d, w) -> p.edit().remove("power.live").apply())
          .setNegativeButton("关闭", null)
          .show();
    }

    static void capture(Activity a, String baseline, String label) {
      android.os.health.SystemHealthManager m =
          a.getSystemService(android.os.health.SystemHealthManager.class);
      String id = boot(a);
      if (m == null || id.isEmpty()) {
        message(a, "部件能耗", "系统服务或开机标识不可用。");
        return;
      }
      try {
        m.getSupportedPowerMonitors(
            a.getMainExecutor(),
            monitors -> {
              if (!visible(a)) return;
              if (monitors == null || monitors.isEmpty()) {
                message(a, "部件能耗", "本机未提供可读取的部件能耗项目。");
                return;
              }
              try {
                m.getPowerMonitorReadings(
                    monitors,
                    a.getMainExecutor(),
                    new OutcomeReceiver<PowerMonitorReadings, RuntimeException>() {
                      public void onError(RuntimeException error) {
                        message(a, "部件能耗", "系统未能读取能耗计数，请稍后重试。");
                      }

                      public void onResult(PowerMonitorReadings readings) {
                        if (!visible(a)
                            || !Objects.equals(baseline, prefs(a).getString("power.live", null)))
                          return;
                        try {
                          JSONObject start = baseline == null ? null : new JSONObject(baseline);
                          if (start != null && !id.equals(start.getString("boot"))) {
                            prefs(a).edit().remove("power.live").apply();
                            message(a, "部件能耗", "手机已重启，请开始新测量。");
                            return;
                          }
                          JSONObject values = new JSONObject(), averages = new JSONObject();
                          JSONObject previous =
                              new JSONObject(prefs(a).getString("power.previous", "{}"));
                          Set<String> names = new HashSet<>(), duplicate = new HashSet<>();
                          for (PowerMonitor monitor : monitors) {
                            String key = monitor.getType() + "/" + monitor.getName();
                            if (!names.add(key)) duplicate.add(key);
                          }
                          TreeSet<String> lines = new TreeSet<>();
                          for (PowerMonitor entry : monitors) {
                            long e = readings.getConsumedEnergy(entry),
                                t = readings.getTimestampMillis(entry);
                            if (e < 0 || t < 0) continue;
                            String key = entry.getType() + "/" + entry.getName();
                            if (duplicate.contains(key)) continue;
                            values.put(key, new JSONArray().put(e).put(t));
                            JSONArray old =
                                start == null
                                    ? null
                                    : start.getJSONObject("values").optJSONArray(key);
                            if (old != null && e >= old.getLong(0) && t > old.getLong(1)) {
                              long delta = e - old.getLong(0);
                              double average = (double) delta / (t - old.getLong(1)); // µWs/ms = mW
                              averages.put(key, average);
                              JSONObject prior =
                                  id.equals(previous.optString("boot"))
                                      ? previous.optJSONObject("average")
                                      : null;
                              String comparison =
                                  prior != null && prior.has(key)
                                      ? String.format(
                                          Locale.CHINA, "，上段 %.1f mW", prior.getDouble(key))
                                      : "";
                              lines.add(
                                  String.format(
                                      Locale.CHINA,
                                      "%s · %s\n%.3f mWh / %.1f 秒，平均 %.1f mW%s",
                                      entry.getName(),
                                      entry.getType() == PowerMonitor.POWER_MONITOR_TYPE_MEASUREMENT
                                          ? "硬件测量"
                                          : "系统模型",
                                      delta / 3600000d,
                                      (t - old.getLong(1)) / 1000d,
                                      average,
                                      comparison));
                            }
                          }
                          if (values.length() == 0 || (start != null && lines.isEmpty())) {
                            message(a, "部件能耗", "尚无可比的新读数，请稍后重试。");
                            return;
                          }
                          if (start == null) {
                            prefs(a)
                                .edit()
                                .putString(
                                    "power.live",
                                    new JSONObject()
                                        .put("boot", id)
                                        .put(
                                            "label",
                                            label.isEmpty()
                                                ? java.text.DateFormat.getDateTimeInstance()
                                                    .format(new Date())
                                                : label)
                                        .put("values", values)
                                        .toString())
                                .apply();
                            message(a, "部件能耗", "已保存 " + values.length() + " 项开始读数。");
                          } else {
                            String report =
                                start.optString("label", "本段")
                                    + (id.equals(previous.optString("boot"))
                                        ? "\n对照上一段 · " + previous.optString("label")
                                        : "")
                                    + "\n\n"
                                    + android.text.TextUtils.join("\n\n", lines)
                                    + "\n\n各项可能重叠，均为整机范围内的变化。";
                            prefs(a)
                                .edit()
                                .remove("power.live")
                                .putString(
                                    "power.previous",
                                    new JSONObject()
                                        .put("boot", id)
                                        .put("label", start.optString("label", "上段"))
                                        .put("average", averages)
                                        .toString())
                                .putString("power.result", report)
                                .apply();
                            message(a, "部件能耗结果", report);
                          }
                        } catch (JSONException | RuntimeException failure) {
                          message(a, "部件能耗", "读数无效，可放弃本次并重新开始。");
                        }
                      }
                    });
              } catch (RuntimeException error) {
                message(a, "部件能耗", "读取接口当前不可用。");
              }
            });
      } catch (RuntimeException error) {
        message(a, "部件能耗", "系统未开放此接口。");
      }
    }
  }
}
