package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.Date;

final class ClimatePlan {
  static final String ALARM_OWNER = "alarmOwnedUntil";
  private static final String ALARM_ENABLED = "followSystemAlarm", USED = "usedSystemAlarm";

  static boolean cold(SharedPreferences p, int temp) {
    return p.getBoolean("coldEnabled", false)
        && (temp == Integer.MIN_VALUE
            || temp <= p.getInt("coldLow", 5) * 10
            || p.getBoolean("coldHeld", false) && temp < p.getInt("coldWarm", 8) * 10);
  }

  static boolean coldNow(Context c) {
    SharedPreferences p = ObserverApp.prefs(c);
    if (!p.getBoolean("coldEnabled", false)) return false;
    Reading r = Reading.now(c);
    return cold(p, r == null ? Integer.MIN_VALUE : r.temp);
  }

  static long next(Context c) {
    AlarmManager.AlarmClockInfo next = c.getSystemService(AlarmManager.class).getNextAlarmClock();
    return next == null ? 0 : next.getTriggerTime();
  }

  static boolean validAlarm(Context c, SharedPreferences p) {
    long owned = p.getLong(ALARM_OWNER, 0);
    return owned == 0
        || p.getBoolean(ALARM_ENABLED, false)
            && owned == next(c)
            && owned > System.currentTimeMillis();
  }

  static long lead(SharedPreferences p, int level, long now) {
    int target = p.getInt("alarmGoal", p.getInt("high", 75));
    long estimate = level < 0 ? 0 : DeparturePace.lead(p, level, target, now);
    return estimate > 0 ? Math.min(360 * 60000L, estimate) : p.getInt("alarmLead", 60) * 60000L;
  }

  static void observe(Context c, SharedPreferences p, long now, int phase, int level) {
    long owned = p.getLong(ALARM_OWNER, 0);
    if (!p.getBoolean(ALARM_ENABLED, false) && owned == 0) return;
    long end = next(c);
    if (owned != 0 && (owned != end || !p.getBoolean(ALARM_ENABLED, false)))
      BoostPlan.clear(p.edit()).apply();
    int target = p.getInt("alarmGoal", p.getInt("high", 75));
    if (!p.getBoolean(ALARM_ENABLED, false)
        || !p.getBoolean("watch", false)
        || end <= now
        || level < 0
        || end - now > lead(p, level, now)
        || target < p.getInt("high", 75)
        || level >= target
        || BoostPlan.start(p) > 0
        || phase == ChargePhase.MANUAL
        || end == p.getLong(USED, 0)) return;
    SharedPreferences.Editor e = BoostPlan.saveTo(p, p.edit(), now);
    e.putLong(DeparturePlan.END, end)
        .putInt(DeparturePlan.TARGET, target)
        .putLong(ALARM_OWNER, end)
        .putLong(USED, end)
        .apply();
  }

  static void show(Activity a, Runnable refresh) {
    new AlertDialog.Builder(a)
        .setTitle("温度与出发计划")
        .setItems(new String[] {"低温暂停与回温恢复", "跟随系统闹钟补电"}, (d, i) -> edit(a, i == 0, refresh))
        .setNegativeButton("关闭", null)
        .show();
  }

  static EditText input(Activity a, LinearLayout l, String label, int value) {
    TextView t = new TextView(a);
    t.setText(label);
    l.addView(t);
    EditText e = new EditText(a);
    e.setInputType(2);
    e.setSingleLine(true);
    e.setId(android.view.View.generateViewId());
    t.setLabelFor(e.getId());
    e.setText(Integer.toString(value));
    l.addView(e);
    return e;
  }

  private static void edit(Activity a, boolean temperature, Runnable refresh) {
    SharedPreferences p = ObserverApp.prefs(a);
    LinearLayout l = new LinearLayout(a);
    l.setOrientation(1);
    l.setPadding(32, 12, 32, 0);
    TextView note = new TextView(a);
    l.addView(note);
    long next = temperature ? 0 : next(a);
    boolean enabled = p.getBoolean(temperature ? "coldEnabled" : ALARM_ENABLED, false);
    String date = next <= 0 ? "系统尚未登记闹钟" : DateFormat.getDateTimeInstance().format(new Date(next));
    Reading r = Reading.now(a);
    note.setText(
        temperature
            ? "回温后按原电量阶段决定是否复充。温度缺测时等待有效读数。"
            : "下个闹钟　"
                + date
                + "\n样本足够时按充电速度估算提前量；否则采用下方分钟数。仅在记录服务开启时执行。"
                + (enabled && next > 0
                    ? "\n预计开始　"
                        + DateFormat.getDateTimeInstance()
                            .format(
                                new Date(
                                    next
                                        - lead(
                                            p,
                                            r == null ? -1 : r.level,
                                            System.currentTimeMillis())))
                    : ""));
    EditText x =
        input(
            a,
            l,
            temperature ? "低温暂停线（°C）" : "目标电量（%）",
            temperature ? p.getInt("coldLow", 5) : p.getInt("alarmGoal", p.getInt("high", 75)));
    EditText y =
        input(
            a,
            l,
            temperature ? "回温恢复线（°C）" : "缺少速度样本时提前（分钟）",
            temperature ? p.getInt("coldWarm", 8) : p.getInt("alarmLead", 60));
    AlertDialog box =
        new AlertDialog.Builder(a)
            .setTitle((temperature ? "低温保护" : "闹钟补电") + " · " + (enabled ? "开启" : "关闭"))
            .setView(DisplayLayout.scrollForm(l))
            .setNegativeButton("取消", null)
            .setNeutralButton(
                "停用",
                (d, w) -> {
                  SharedPreferences.Editor e = p.edit();
                  if (temperature) e.putBoolean("coldEnabled", false).remove("coldHeld");
                  else {
                    if (p.contains(ALARM_OWNER)) BoostPlan.clear(e);
                    e.putBoolean(ALARM_ENABLED, false);
                  }
                  e.apply();
                  refresh.run();
                })
            .setPositiveButton("确认启用", null)
            .show();
    box.getButton(-1)
        .setOnClickListener(
            v -> {
              try {
                int first = Integer.parseInt(x.getText().toString()),
                    second = Integer.parseInt(y.getText().toString());
                SharedPreferences.Editor e = p.edit();
                if (temperature) {
                  if (first < 0 || second <= first || second > 25)
                    throw new NumberFormatException();
                  e.putBoolean("coldEnabled", true)
                      .putInt("coldLow", first)
                      .putInt("coldWarm", second);
                } else {
                  if (first < p.getInt("high", 75) || first > 100 || second < 10 || second > 360)
                    throw new NumberFormatException();
                  if (p.contains(ALARM_OWNER)) BoostPlan.clear(e);
                  e.putBoolean(ALARM_ENABLED, true)
                      .putInt("alarmGoal", first)
                      .putInt("alarmLead", second)
                      .remove(USED);
                }
                e.apply();
                box.dismiss();
                refresh.run();
              } catch (NumberFormatException ex) {
                y.setError(temperature ? "0 ≤ 暂停线 < 回温线 ≤ 25" : "目标应介于当前上限与 100%，提前量为 10–360 分钟");
              }
            });
  }
}
