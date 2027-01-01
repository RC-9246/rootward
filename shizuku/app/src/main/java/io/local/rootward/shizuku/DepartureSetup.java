package io.local.rootward.shizuku;

import static io.github.rootleaf.ui.CareLanguage.english;
import static io.github.rootleaf.ui.CareLanguage.text;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Locale;

final class DepartureSetup {
  static void open(Activity a, SharedPreferences p, Runnable refresh) {
    if (!p.getBoolean("watch", false)) {
      Toast.makeText(a, text(a, "先开始记录与提醒，再设置出发计划。",
          "Start recording and alerts before setting a departure plan."), Toast.LENGTH_LONG).show();
      return;
    }
    String[] days = new String[8];
    days[0] = text(a, "现在为出行补电一次", "Set a one-time trip target now");
    String[] names = ScheduleText.days(a);
    for (int day = 0; day < 7; day++) {
      String settings = text(a, "未设置", "Not set");
      if (DeparturePlan.exists(p, day)) {
        settings = clock(DeparturePlan.time(p, day)) + text(a, " 出发 · ", " · ")
            + DeparturePlan.target(p, day) + "%";
        if (p.getInt(DeparturePlan.OWNER, -1) == day)
          settings += text(a, " · 本次已启动", " · Active window");
      }
      days[day + 1] = names[day] + "　" + settings;
    }
    new AlertDialog.Builder(a).setTitle(text(a, "逐日出发计划", "Departure plans"))
        .setAdapter(ScheduleText.rows(a, days), (d, index) -> {
          if (index == 0) { tripNow(a, p, refresh); return; }
          int day = index - 1;
          if (!DeparturePlan.exists(p, day)) pick(a, p, day, refresh);
          else actions(a, p, day, refresh);
        }).setNegativeButton(text(a, "关闭", "Close"), null).show();
  }

  private static String clock(int minute) {
    return String.format(Locale.CHINA, "%02d:%02d", minute / 60, minute % 60);
  }

  private static void actions(Activity a, SharedPreferences p, int day, Runnable refresh) {
    long now = System.currentTimeMillis();
    DepartureTiming next = DeparturePlan.next(p, day, now);
    boolean active = day == p.getInt(DeparturePlan.OWNER, -1) && now < BoostPlan.end(p);
    long displayedEnd = BoostPlan.end(p);
    String zone = DeparturePlan.zone(p, day);
    String when = next == null ? text(a, "暂无下次任务", "No next departure")
        : text(a, "下次 ", "Next · ") + localTime(a, next.deadline, zone);
    long skipped = DeparturePlan.skippedUntil(p, day, now);
    ArrayList<String> items = new ArrayList<>();
    items.add(text(a, "编辑出发时间与目标", "Edit departure and target"));
    items.add(active ? text(a, "结束本次补电", "End this top-up") : text(a, "跳过下一次出发", "Skip next departure"));
    items.add(text(a, "停用这一天", "Disable this day"));
    items.add(text(a, "查看预计开始时间", "View estimated start"));
    if (skipped != 0) items.add(text(a, "撤销跳过 ", "Undo skip · ") + localTime(a, skipped, zone));
    new AlertDialog.Builder(a).setTitle(ScheduleText.days(a)[day] + " · " + when + " (" + zone + ")")
        .setAdapter(ScheduleText.rows(a, items.toArray(new String[0])), (dialog, index) -> {
          if (index == 0) { pick(a, p, day, refresh); return; }
          if (index == 3) { preview(a, p, day); return; }
          if (index == 4) {
            if (!DeparturePlan.undoSkip(p, day, skipped, System.currentTimeMillis()))
              expired(a);
            refresh.run();
            return;
          }
          boolean ownsActive = p.getInt(DeparturePlan.OWNER, -1) == day;
          if (index == 2) DeparturePlan.remove(p, day);
          else if (ownsActive && (active ? displayedEnd == BoostPlan.end(p)
              : next != null && next.deadline == BoostPlan.end(p))) BoostPlan.clear(p.edit()).apply();
          else if (!active && !DeparturePlan.skip(p, day, next, System.currentTimeMillis()))
            expired(a);
          if (ownsActive) a.getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
          refresh.run();
        }).setNegativeButton(text(a, "取消", "Cancel"), null).show();
  }

  private static void expired(Activity a) {
    Toast.makeText(a, text(a, "这次出发已过期或计划已更改。",
        "This departure has passed or the plan has changed."), Toast.LENGTH_LONG).show();
  }

  private static String localTime(Activity a, long when, String zone) {
    return english(a) ? ScheduleText.englishTime(when, zone) : localTime(when, zone);
  }

  private static String localTime(long when, String zone) {
    Instant instant = Instant.ofEpochMilli(when);
    try {
      return instant.atZone(ZoneId.of(zone)).format(DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA));
    } catch (java.time.DateTimeException unavailable) {
      return instant.toString();
    }
  }

  private static void preview(Activity a, SharedPreferences p, int day) {
    long now = System.currentTimeMillis();
    DepartureTiming next = DeparturePlan.next(p, day, now);
    String zone = DeparturePlan.zone(p, day);
    Reading reading = Reading.now(a);
    int target = DeparturePlan.target(p, day);
    String result;
    if (p.getInt(DeparturePlan.OWNER, -1) == day && BoostPlan.end(p) > now) {
      String start = localTime(a, BoostPlan.start(p), zone);
      String end = localTime(a, BoostPlan.end(p), zone);
      result = text(a, "本次已进入补电窗口。开始于 " + start + "，截止 " + end
              + "，目标 " + BoostPlan.target(p) + "%。",
          "Top-up window open · " + start + " – " + end + "\nTarget · " + BoostPlan.target(p) + "%");
    } else if (next == null) {
      result = text(a, "当前没有可执行的下次出发。", "No upcoming departure is scheduled.");
    } else {
      String end = localTime(a, next.deadline, zone);
      result = text(a, "下次出发 " + end + "，目标 " + target + "%。",
          "Next departure · " + end + "\nTarget · " + target + "%");
      if (reading == null || reading.level < 0) result += "\n\n" + text(a,
          "等待有效电量读数后再估算开始时间。", "Waiting for a valid battery level to estimate the start.");
      else if (reading.level >= target) result += "\n\n" + text(a,
          "当前 " + reading.level + "%，已达到目标。", "Target reached at " + reading.level + "%.");
      else {
        DeparturePlan.Estimate estimate = DeparturePlan.estimate(p, day, reading.level, now);
        String basis = estimate.fromSamples
            ? text(a, "按近期分段充电速度估算", "Based on recent charging rates in each battery range.")
            : DeparturePlan.learn(p, day)
                ? text(a, "当前电量至目标之间的有效样本不足，采用固定提前量",
                    "Using the fallback lead time because samples do not cover this range.")
                : text(a, "采用当天设置的固定提前量", "Using the fixed lead time for this day.");
        long minutes = Math.round(estimate.advance / (double) DepartureTiming.MINUTE);
        String start = localTime(a, next.deadline - estimate.advance, zone);
        result += "\n\n" + text(a, "当前 " + reading.level + "%。" + basis + "，约提前 "
                + minutes + " 分钟。\n预计进入补电窗口 " + start + "。",
            "Current charge · " + reading.level + "%\nEstimated start · " + start
                + "\nLead time · about " + minutes + " min\n" + basis);
      }
    }
    result += "\n\n" + text(a, "时区 " + zone + "。估算会随电量和样本更新，实际补电受温控、健康状态和执行端影响。",
        "Time zone · " + zone + "\nEstimates update with the battery level and recorded samples. "
            + "Charging depends on temperature, battery health and the connected controller.");
    new AlertDialog.Builder(a).setTitle(text(a, "预计开始时间", "Estimated start")).setMessage(result)
        .setPositiveButton(text(a, "关闭", "Close"), null).show();
  }

  private static void pick(Activity a, SharedPreferences p, int day, Runnable refresh) {
    int minute = DeparturePlan.time(p, day);
    BoostSetup.chooseTime(a, LocalTime.of(minute / 60, minute % 60),
        text(a, "选择" + WeeklyPlan.LABELS[day] + "的出发时间",
            "Departure time · " + ScheduleText.days(a)[day]), (h, m) -> {
          settings(a, p, day, h * 60 + m, refresh);
          return true;
        });
  }

  private static EditText number(Activity a, LinearLayout form, String label, int value) {
    TextView title = new TextView(a);
    title.setText(label);
    EditText field = new EditText(a);
    DisplayLayout.labelInput(title, field);
    field.setInputType(InputType.TYPE_CLASS_NUMBER);
    field.setSingleLine();
    field.setText(Integer.toString(value));
    form.addView(title);
    form.addView(field);
    return field;
  }

  private static void settings(Activity a, SharedPreferences p, int day, int minute, Runnable refresh) {
    LinearLayout form = new LinearLayout(a);
    form.setOrientation(LinearLayout.VERTICAL);
    form.setFocusableInTouchMode(true);
    int padding = Math.round(16 * a.getResources().getDisplayMetrics().density);
    form.setPadding(padding, padding, padding, padding);
    int base = p.getInt("high", 75);
    ZoneId zone = ZoneId.systemDefault();
    EditText target = number(a, form, text(a, "本次目标（" + base + "–100%）",
            "Target charge (" + base + "–100%)"),
        Math.max(base, DeparturePlan.target(p, day)));
    CheckBox learn = new CheckBox(a);
    learn.setText(text(a, "按近期充电速度估算开始时间", "Estimate the start from recent charging rates"));
    learn.setMinHeight(Math.round(48 * a.getResources().getDisplayMetrics().density));
    learn.setChecked(DeparturePlan.learn(p, day));
    form.addView(learn);
    EditText lead = number(a, form, text(a, "固定提前量（10–360 分钟，样本不足时也使用此值）",
            "Fixed lead time (10–360 min). Also used when samples are limited."),
        DeparturePlan.fallback(p, day));
    TextView info = new TextView(a);
    info.setText(ScheduleText.days(a)[day] + " " + clock(minute) + " (" + zone + ")\n\n" + text(a,
        "到临时目标或出发时间即恢复原区间。温控和电池健康保护始终优先。"
            + "仅提醒时需自行接电。休眠、充电器和温度可能影响实际到达时间。",
        "The usual limits resume at the target or departure time. Temperature and battery health "
            + "protections take priority. In reminder mode, plug in manually. Sleep, your charger and "
            + "temperature can affect when you reach the target."));
    form.addView(info);
    AlertDialog dlg = new AlertDialog.Builder(a).setTitle(text(a, "确认出发计划", "Confirm departure"))
        .setView(DisplayLayout.scrollForm(form)).setNegativeButton(text(a, "取消", "Cancel"), null)
        .setPositiveButton(text(a, "保存这一天", "Save day"), null).show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      int goal = getNumber(target), minutes = getNumber(lead);
      int high = p.getInt("high", 75);
      if (goal < high || goal > 100) {
        error(target, text(a, "请输入 " + high + " 至 100", "Enter " + high + " to 100"));
        return;
      }
      if (minutes < 10 || minutes > 360) {
        error(lead, text(a, "请输入 10 至 360 分钟", "Enter 10–360 minutes"));
        return;
      }
      if (p.getBoolean("watch", false)) {
        if (p.getInt(DeparturePlan.OWNER, -1) == day)
          a.getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
        DeparturePlan.save(p, day, minute, goal, minutes, learn.isChecked(), zone);
      } else Toast.makeText(a, text(a, "记录已停止，未保存出发计划。",
          "Recording stopped. The departure was not saved."), Toast.LENGTH_LONG).show();
      dlg.dismiss();
      refresh.run();
    });
  }

  private static void tripNow(Activity a, SharedPreferences p, Runnable refresh) {
    LinearLayout form = new LinearLayout(a);
    form.setOrientation(LinearLayout.VERTICAL);
    form.setFocusableInTouchMode(true);
    int pad = Math.round(16 * a.getResources().getDisplayMetrics().density);
    form.setPadding(pad, pad, pad, pad);
    int high = p.getInt("high", 75);
    EditText target = number(a, form, text(a, "临时出行目标（" + high + "–100%）",
        "Trip target (" + high + "–100%)"), Math.max(high, 90));
    EditText duration = number(a, form, text(a, "最多补电时间（10–360 分钟）",
        "Maximum duration (10–360 minutes)"), 90);
    TextView explanation = new TextView(a);
    explanation.setText(text(a, "到目标或超时即恢复原区间，本次操作会取代当前预约或手动放行。"
            + "温控及电池健康保护照常生效。仅提醒模式下请自行接电或拔线。",
        "This replaces the current booking or manual override. Regular limits resume at the target "
            + "or timeout. Temperature and battery health protections still apply. In reminder mode, "
            + "plug in or unplug manually."));
    form.addView(explanation);
    AlertDialog dialog = new AlertDialog.Builder(a).setTitle(text(a, "确认本次出行补电", "One-time trip target"))
        .setView(DisplayLayout.scrollForm(form)).setNegativeButton(text(a, "取消", "Cancel"), null)
        .setPositiveButton(text(a, "立即按临时目标补电", "Set target"), null).show();
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      int goal = getNumber(target), minutes = getNumber(duration);
      if (goal < p.getInt("high", 75) || goal > 100) {
        error(target, text(a, "请输入常规上限至 100 之间的目标",
            "Enter a target from the normal limit to 100%"));
        return;
      }
      if (minutes < 10 || minutes > 360) {
        error(duration, text(a, "请输入 10 至 360 分钟", "Enter 10–360 minutes"));
        return;
      }
      Reading live = Reading.now(a);
      if (!p.getBoolean("watch", false) || live == null || live.level < 0 || live.level >= goal) {
        Toast.makeText(a, text(a, "需要开启记录并取得低于目标的电量读数。",
            "Recording must be on and the current battery reading must be below the target."),
            Toast.LENGTH_LONG).show();
        return;
      }
      if (!DeparturePlan.startNow(p, live.time, goal, minutes)) {
        Toast.makeText(a, text(a, "无法保存本次补电目标。", "Could not save this trip target."),
            Toast.LENGTH_LONG).show();
        return;
      }
      a.getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
      dialog.dismiss();
      refresh.run();
    });
  }

  private static void error(EditText field, String message) {
    field.requestFocus();
    field.setError(message);
  }

  private static int getNumber(EditText field) {
    try { return Integer.parseInt(field.getText().toString().trim()); }
    catch (NumberFormatException invalid) { return -1; }
  }

  private DepartureSetup() {}
}
