package io.local.rootward.shizuku;

import static io.github.rootleaf.ui.CareLanguage.english;
import static io.github.rootleaf.ui.CareLanguage.text;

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
import java.util.Locale;

final class ClimatePlan {
  static final String ALARM_OWNER = "alarmOwnedUntil";
  private static final String ALARM_ENABLED = "followSystemAlarm", USED = "usedSystemAlarm";

  // The hot latch clears two degrees below the pause threshold. Both latches must be
  // able to clear at the same temperature, including when loading a legacy profile.
  private static int maximumWarm(int heatCelsius) {
    return Math.min(25, heatCelsius - 2);
  }

  static boolean compatible(SharedPreferences p, int heatCelsius) {
    if (!p.getBoolean("coldEnabled", false)) return true;
    int low = p.getInt("coldLow", 5), warm = p.getInt("coldWarm", 8);
    return low >= 0 && low < warm && warm <= maximumWarm(heatCelsius);
  }

  static String temperatureRange(Context c, int heatCelsius) {
    int max = maximumWarm(heatCelsius);
    return text(c, "低温保护需满足 0 ≤ 暂停线 < 回温线 ≤ " + max
        + " °C。回温线最多为高温提醒值减 2 °C，且不能超过 25 °C。",
        "Set the cold limit at or above 0 °C and the recovery temperature above it, up to "
        + max + " °C. Recovery must be at least 2 °C below the heat alert and at most 25 °C.");
  }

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
    try {
      AlarmManager manager = c.getSystemService(AlarmManager.class);
      if (manager == null) return -1;
      AlarmManager.AlarmClockInfo next = manager.getNextAlarmClock();
      return next == null ? 0 : next.getTriggerTime();
    } catch (RuntimeException unavailable) {
      // An unreadable alarm invalidates its window. Keep running thermal checks.
      return -1;
    }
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
        || target > 100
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
        .setTitle(text(a, "温度与出发计划", "Temperature and alarms"))
        .setAdapter(ScheduleText.rows(a, new String[] {
            text(a, "低温暂停与回温恢复", "Pause in the cold and resume when warm"),
            text(a, "跟随系统闹钟补电", "Top up before the next system alarm")}),
            (d, i) -> edit(a, i == 0, refresh))
        .setNegativeButton(text(a, "关闭", "Close"), null)
        .show();
  }

  static EditText input(Activity a, LinearLayout l, String label, int value) {
    TextView t = new TextView(a);
    t.setText(label);
    l.addView(t);
    EditText e = new EditText(a);
    e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    e.setSingleLine(true);
    DisplayLayout.labelInput(t, e);
    e.setText(Integer.toString(value));
    l.addView(e);
    return e;
  }

  private static void edit(Activity a, boolean temperature, Runnable refresh) {
    SharedPreferences p = ObserverApp.prefs(a);
    LinearLayout l = new LinearLayout(a);
    l.setOrientation(LinearLayout.VERTICAL);
    l.setFocusableInTouchMode(true);
    int pad = Math.round(20 * a.getResources().getDisplayMetrics().density);
    l.setPadding(pad, pad / 2, pad, pad / 2);
    TextView note = new TextView(a);
    l.addView(note);
    long next = temperature ? 0 : next(a);
    boolean enabled = p.getBoolean(temperature ? "coldEnabled" : ALARM_ENABLED, false);
    if (temperature) {
      note.setText(text(a, "回温后按原电量阶段决定是否复充。温度缺测时等待有效读数。",
          "After warming up, the previous charge phase still applies. Missing temperatures pause top-ups.")
          + "\n\n" + temperatureRange(a, p.getInt("heat", 40)));
    } else {
      DateFormat date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT,
          english(a) ? Locale.ENGLISH : Locale.CHINA);
      String alarm = next < 0 ? text(a, "暂时无法读取系统闹钟，已暂停跟随。", "Alarm unavailable. Automatic top-ups are on hold.")
          : next == 0 ? text(a, "系统尚未登记闹钟", "No system alarm set")
          : text(a, "下个闹钟　", "Next alarm · ") + date.format(new Date(next));
      String hint = text(a, "样本足够时按充电速度估算提前量，否则采用下方分钟数。仅在记录服务开启时执行。",
          "Recent charging rates determine the lead time when available. Otherwise the minutes below apply. Recording must be on.");
      if (enabled && next > 0) {
        Reading r = Reading.now(a);
        long start = next - lead(p, r == null ? -1 : r.level, System.currentTimeMillis());
        alarm += "\n" + text(a, "已保存设置预计开始　", "Estimated start with saved settings · ")
            + date.format(new Date(start));
      }
      note.setText(alarm + "\n\n" + hint);
    }
    note.setPadding(0, 0, 0, pad / 2);
    EditText x =
        input(
            a,
            l,
            temperature ? text(a, "低温暂停线（°C）", "Cold pause threshold (°C)")
                : text(a, "目标电量（%）", "Target charge (%)"),
            temperature ? p.getInt("coldLow", 5) : p.getInt("alarmGoal", p.getInt("high", 75)));
    EditText y =
        input(
            a,
            l,
            temperature ? text(a, "回温恢复线（°C）", "Resume when warm (°C)")
                : text(a, "缺少速度样本时提前（分钟）", "Fallback lead time (minutes)"),
            temperature ? p.getInt("coldWarm", 8) : p.getInt("alarmLead", 60));
    AlertDialog box =
        new AlertDialog.Builder(a)
            .setTitle((temperature ? text(a, "低温保护", "Cold protection") : text(a, "闹钟补电", "Alarm top-up"))
                + " · " + (enabled ? text(a, "开启", "On") : text(a, "关闭", "Off")))
            .setView(DisplayLayout.scrollForm(l))
            .setNegativeButton(text(a, "取消", "Cancel"), null)
            .setNeutralButton(
                text(a, "停用", "Disable"),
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
            .setPositiveButton(text(a, "确认启用", "Enable"), null)
            .show();
    box.getButton(AlertDialog.BUTTON_POSITIVE)
        .setOnClickListener(
            v -> {
              int heat = p.getInt("heat", 40);
              int min = temperature ? 0 : p.getInt("high", 75);
              int max = temperature ? maximumWarm(heat) - 1 : 100;
              int first = number(x, min, max, temperature ? temperatureRange(a, heat)
                  : text(a, "目标应介于 " + min + "% 与 100% 之间", "Enter a target from " + min + "% to 100%"));
              if (first < 0) return;
              int second = number(y, temperature ? first + 1 : 10, temperature ? maximumWarm(heat) : 360,
                  temperature ? temperatureRange(a, heat)
                      : text(a, "提前量为 10–360 分钟", "Enter 10–360 minutes"));
              if (second < 0) return;
              SharedPreferences.Editor e = p.edit();
              if (temperature) {
                e.putBoolean("coldEnabled", true)
                    .putInt("coldLow", first)
                    .putInt("coldWarm", second);
              } else {
                if (p.contains(ALARM_OWNER)) BoostPlan.clear(e);
                e.putBoolean(ALARM_ENABLED, true)
                    .putInt("alarmGoal", first)
                    .putInt("alarmLead", second)
                    .remove(USED);
              }
              e.apply();
              box.dismiss();
              refresh.run();
            });
  }

  private static int number(EditText field, int min, int max, String error) {
    try {
      int n = Integer.parseInt(field.getText().toString());
      if (n >= min && n <= max) return n;
    } catch (NumberFormatException invalid) {
      // Keep the dialog open until the empty or invalid field is corrected.
    }
    field.requestFocus();
    field.setError(error);
    return -1;
  }
}
