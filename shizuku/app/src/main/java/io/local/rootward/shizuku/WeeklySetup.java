package io.local.rootward.shizuku;

import static io.github.rootleaf.ui.CareLanguage.text;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.Toast;
import java.time.LocalTime;
import java.time.ZoneId;

final class WeeklySetup {
  static void open(Activity a, SharedPreferences p, Runnable refresh) {
    int saved = WeeklyPlan.days(p);
    boolean[] selected = new boolean[7];
    for (int i = 0; i < 7; i++) selected[i] = (saved & (1 << i)) != 0;
    AlertDialog.Builder builder = new AlertDialog.Builder(a)
        .setTitle(text(a, "选择每周补电日", "Weekly top-up"))
        .setMultiChoiceItems(ScheduleText.days(a), selected, (d, i, checked) -> selected[i] = checked)
        .setNegativeButton(text(a, "取消", "Cancel"), null)
        .setPositiveButton(text(a, "选择时间", "Set time"), null);
    if (saved != 0) builder.setNeutralButton(text(a, "停用计划", "Disable"), (d, w) -> {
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
        Toast.makeText(a, text(a, "请至少选择一天", "Select at least one day"), Toast.LENGTH_SHORT).show();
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
    String summary = ScheduleText.summary(a, days, hour * 60 + minute, zone.getId());
    new AlertDialog.Builder(a).setTitle(text(a, "确认每周补电计划", "Confirm weekly top-up"))
        .setMessage(summary + "\n\n" + text(a,
            "每次窗口一小时。首次有效采样时已到过上限、仍在区间中且没有单次预约时，"
                + "才提前补向当前上限。温控和系统电池保护照常生效。错过窗口跳过。"
                + "仅提醒时仍需自行接电。停止记录或改变阈值会停用计划。",
            "Each window lasts one hour. At the first valid reading, you must be waiting to recharge, "
                + "between the thresholds and without a one-time booking. Temperature and battery "
                + "protections still apply. Missed windows are skipped.\n\n"
                + "Plug in manually in reminder mode. Stopping recording or changing thresholds disables this plan."))
        .setPositiveButton(text(a, "保存每周计划", "Save"), (d, w) -> {
          if (p.getBoolean("watch", false)) {
            if (p.getBoolean(WeeklyPlan.FROM_RULE, false))
              a.getSystemService(android.app.NotificationManager.class).cancel(BoostPlan.NOTICE);
            WeeklyPlan.save(p, days, hour * 60 + minute, zone);
          } else Toast.makeText(a, text(a, "记录已停止，未保存每周计划。",
              "Recording stopped. The weekly plan was not saved."), Toast.LENGTH_LONG).show();
          refresh.run();
        }).setNegativeButton(text(a, "取消", "Cancel"), null).show();
  }

  private WeeklySetup() {}
}
