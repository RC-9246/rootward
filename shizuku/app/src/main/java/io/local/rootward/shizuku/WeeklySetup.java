package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.Toast;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Locale;

final class WeeklySetup {
  static void open(Activity a, SharedPreferences p, Runnable refresh) {
    int saved = WeeklyPlan.days(p);
    boolean[] selected = new boolean[7];
    for (int i = 0; i < 7; i++) selected[i] = (saved & (1 << i)) != 0;
    AlertDialog.Builder builder = new AlertDialog.Builder(a).setTitle("选择每周补电日")
        .setMultiChoiceItems(WeeklyPlan.LABELS, selected, (d, i, checked) -> selected[i] = checked)
        .setNegativeButton("取消", null).setPositiveButton("选择时间", null);
    if (saved != 0) builder.setNeutralButton("停用计划", (d, w) -> {
      SharedPreferences.Editor edit = p.edit();
      if (p.getBoolean(WeeklyPlan.FROM_RULE, false)) {
        BoostPlan.clear(edit);
        a.getSystemService(android.app.NotificationManager.class).cancel(BoostPlan.NOTICE);
      }
      WeeklyPlan.disableWeekly(edit).apply();
      refresh.run();
    });
    AlertDialog dialog = builder.show();
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      int mask = 0;
      for (int i = 0; i < 7; i++) if (selected[i]) mask |= 1 << i;
      if (mask == 0) {
        Toast.makeText(a, "请至少选择一天", Toast.LENGTH_SHORT).show();
        return;
      }
      dialog.dismiss();
      int days = mask, minutes = WeeklyPlan.minutes(p);
      BoostSetup.chooseTime(a, LocalTime.of(minutes / 60, minutes % 60),
          (hour, minute) -> {
            confirm(a, p, days, hour, minute, refresh);
            return true;
          });
    });
  }

  private static void confirm(Activity a, SharedPreferences p, int days, int hour, int minute,
      Runnable refresh) {
    ZoneId zone = ZoneId.systemDefault();
    StringBuilder summary = new StringBuilder();
    for (int i = 0; i < 7; i++) if ((days & (1 << i)) != 0) {
      if (summary.length() > 0) summary.append("、");
      summary.append(WeeklyPlan.LABELS[i]);
    }
    summary.append(String.format(Locale.CHINA, " %02d:%02d（%s）", hour, minute, zone));
    new AlertDialog.Builder(a).setTitle("确认每周补电计划")
        .setMessage(summary + "，每次窗口一小时。首次有效采样时已到过上限、仍在区间中且没有单次预约时，"
            + "才提前补向当前上限；温控和系统电池保护照常生效。错过窗口跳过。"
            + "仅提醒时仍需自行接电。停止记录或改变阈值会停用计划。")
        .setPositiveButton("保存每周计划", (d, w) -> {
          if (p.getBoolean("watch", false)) {
            if (p.getBoolean(WeeklyPlan.FROM_RULE, false))
              a.getSystemService(android.app.NotificationManager.class).cancel(BoostPlan.NOTICE);
            WeeklyPlan.save(p, days, hour * 60 + minute, zone);
          }
          refresh.run();
        }).setNegativeButton("取消", null).show();
  }

  private WeeklySetup() {}
}
