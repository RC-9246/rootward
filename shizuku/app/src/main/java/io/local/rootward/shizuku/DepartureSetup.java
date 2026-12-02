package io.local.rootward.shizuku;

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
import java.util.Locale;

final class DepartureSetup {
  static void open(Activity a, SharedPreferences p, Runnable refresh) {
    if (!p.getBoolean("watch", false)) {
      Toast.makeText(a, "先开始记录与提醒，再设置出发计划。", Toast.LENGTH_LONG).show();
      return;
    }
    String[] days = new String[8];
    days[0] = "现在为出行补电一次";
    for (int day = 0; day < 7; day++) {
      String settings = "未设置";
      if (DeparturePlan.exists(p, day)) {
        settings = clock(DeparturePlan.time(p, day)) + " 出发 · " + DeparturePlan.target(p, day) + "%";
        if (p.getInt(DeparturePlan.OWNER, -1) == day) settings += " · 本次已启动";
      }
      days[day + 1] = WeeklyPlan.LABELS[day] + "　" + settings;
    }
    new AlertDialog.Builder(a).setTitle("逐日出发计划").setItems(days, (d, index) -> {
      if (index == 0) { tripNow(a, p, refresh); return; }
      int day = index - 1;
      if (!DeparturePlan.exists(p, day)) pick(a, p, day, refresh);
      else actions(a, p, day, refresh);
    }).setNegativeButton("关闭", null).show();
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
    String when = next == null ? "暂无下次任务" : "下次 " + Instant.ofEpochMilli(next.deadline)
        .atZone(ZoneId.of(zone)).format(DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA));
    String[] items = {"编辑出发时间与目标", active ? "结束本次补电" : "跳过下一次出发", "停用这一天"};
    new AlertDialog.Builder(a).setTitle(WeeklyPlan.LABELS[day] + " · " + when + "（" + zone + "）")
        .setItems(items, (dialog, index) -> {
          if (index == 0) { pick(a, p, day, refresh); return; }
          boolean ownsActive = p.getInt(DeparturePlan.OWNER, -1) == day;
          if (index == 2) DeparturePlan.remove(p, day);
          else if (ownsActive && (active ? displayedEnd == BoostPlan.end(p)
              : next != null && next.deadline == BoostPlan.end(p))) BoostPlan.clear(p.edit()).apply();
          else if (!active && next != null && next.deadline > System.currentTimeMillis())
            p.edit().putLong("departUsed" + day, next.date).apply();
          if (ownsActive) a.getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
          refresh.run();
        }).setNegativeButton("取消", null).show();
  }

  private static void pick(Activity a, SharedPreferences p, int day, Runnable refresh) {
    int minute = DeparturePlan.time(p, day);
    BoostSetup.chooseTime(a, LocalTime.of(minute / 60, minute % 60),
        "选择" + WeeklyPlan.LABELS[day] + "的出发时间", (h, m) -> {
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
    EditText target = number(a, form, "本次目标（" + base + "–100%）",
        Math.max(base, DeparturePlan.target(p, day)));
    CheckBox learn = new CheckBox(a);
    learn.setText("按近期充电速度估算开始时间");
    learn.setChecked(DeparturePlan.learn(p, day));
    form.addView(learn);
    EditText lead = number(a, form, "固定提前量（10–360 分钟，样本不足时也使用此值）",
        DeparturePlan.fallback(p, day));
    TextView info = new TextView(a);
    info.setText(WeeklyPlan.LABELS[day] + " " + clock(minute) + "（" + zone + "）出发。"
        + "到临时目标或出发时间即恢复原区间。温控和电池健康保护始终优先。"
        + "仅提醒时需自行接电；休眠、充电器和温度可能影响实际到达时间。");
    form.addView(info);
    AlertDialog dlg = new AlertDialog.Builder(a).setTitle("确认出发计划")
        .setView(DisplayLayout.scrollForm(form)).setNegativeButton("取消", null)
        .setPositiveButton("保存这一天", null).show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      int goal = getNumber(target), minutes = getNumber(lead);
      int high = p.getInt("high", 75);
      if (goal < high || goal > 100) { target.setError("请输入 " + high + " 至 100"); return; }
      if (minutes < 10 || minutes > 360) { lead.setError("请输入 10 至 360 分钟"); return; }
      if (p.getBoolean("watch", false)) {
        if (p.getInt(DeparturePlan.OWNER, -1) == day)
          a.getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
        DeparturePlan.save(p, day, minute, goal, minutes, learn.isChecked(), zone);
      }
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
    EditText target = number(a, form, "临时出行目标（" + high + "–100%）", Math.max(high, 90));
    EditText duration = number(a, form, "最多补电时间（10–360 分钟）", 90);
    TextView explanation = new TextView(a);
    explanation.setText("到目标或超时即恢复原区间，本次操作会取代当前预约或手动放行。"
        + "温控及电池健康保护照常生效。仅提醒模式下请自行接电或拔线。");
    form.addView(explanation);
    AlertDialog dialog = new AlertDialog.Builder(a).setTitle("确认本次出行补电")
        .setView(DisplayLayout.scrollForm(form)).setNegativeButton("取消", null)
        .setPositiveButton("立即按临时目标补电", null).show();
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      int goal = getNumber(target), minutes = getNumber(duration);
      if (goal < p.getInt("high", 75) || goal > 100) {
        target.setError("请输入常规上限至 100 之间的目标"); return;
      }
      if (minutes < 10 || minutes > 360) { duration.setError("请输入 10 至 360 分钟"); return; }
      Reading live = Reading.now(a);
      if (!p.getBoolean("watch", false) || live == null || live.level < 0 || live.level >= goal) {
        Toast.makeText(a, "需要开启记录并取得低于目标的电量读数。", Toast.LENGTH_LONG).show();
        return;
      }
      if (!DeparturePlan.startNow(p, live.time, goal, minutes)) {
        Toast.makeText(a, "无法保存本次补电目标。", Toast.LENGTH_LONG).show();
        return;
      }
      a.getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
      dialog.dismiss();
      refresh.run();
    });
  }

  private static int getNumber(EditText field) {
    try { return Integer.parseInt(field.getText().toString().trim()); }
    catch (NumberFormatException invalid) { return -1; }
  }

  private DepartureSetup() {}
}
