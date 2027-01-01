package io.local.rootward.shizuku;

import static io.github.rootleaf.ui.CareLanguage.text;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

final class BoostSetup {
  static boolean eligible(SharedPreferences p, Reading r) {
    return p.getBoolean("watch", false) && p.getInt("phase", ChargePhase.FILL) == ChargePhase.WAIT
        && r != null && r.level > p.getInt("low", 50) && r.level < p.getInt("high", 75);
  }

  static void open(Activity a, SharedPreferences p, Runnable refresh) {
    if (BoostPlan.start(p) != 0) {
      BoostPlan.clear(p.edit()).apply();
      a.getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
      refresh.run();
      return;
    }
    if (!eligible(p, Reading.now(a))) return;
    LocalDate today = LocalDate.now();
    new AlertDialog.Builder(a).setTitle(text(a, "预约哪一天补电？", "Choose a top-up date"))
        .setAdapter(ScheduleText.rows(a, new String[]{text(a, "今天 · ", "Today · ") + today,
            text(a, "明天 · ", "Tomorrow · ") + today.plusDays(1)}),
            (d, index) -> pick(a, p, today.plusDays(index), refresh))
        .setNegativeButton(text(a, "取消", "Cancel"), null).show();
  }

  private static void pick(Activity a, SharedPreferences p, LocalDate day, Runnable refresh) {
    chooseTime(a, LocalTime.now().plusMinutes(5), (hour, minute) -> confirmOnce(a, p, day.atTime(hour, minute), refresh));
  }

  interface TimeSelection { boolean selected(int hour, int minute); }

  static void chooseTime(Activity a, LocalTime initial, TimeSelection selection) {
    chooseTime(a, initial, text(a, "选择补电窗口的开始时间", "When should the top-up window start?"), selection);
  }

  static void chooseTime(Activity a, LocalTime initial, String label, TimeSelection selection) {
    AlertDialog.Builder builder = new AlertDialog.Builder(a);
    TimePicker picker = new TimePicker(builder.getContext());
    picker.setIs24HourView(true);
    picker.setHour(initial.getHour());
    picker.setMinute(initial.getMinute());
    LinearLayout content = new LinearLayout(builder.getContext());
    content.setOrientation(LinearLayout.VERTICAL);
    int pad = Math.round(12 * a.getResources().getDisplayMetrics().density);
    content.setPadding(pad, pad, pad, pad);
    TextView title = new TextView(builder.getContext());
    title.setText(label);
    title.setTextSize(20);
    title.setTypeface(Typeface.DEFAULT_BOLD);
    if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
    content.addView(title);
    android.widget.HorizontalScrollView dial = new android.widget.HorizontalScrollView(builder.getContext());
    dial.setFillViewport(true);
    dial.addView(picker);
    content.addView(dial);
    Button next = new Button(builder.getContext());
    next.setText(text(a, "继续", "Continue"));
    next.setAllCaps(false);
    content.addView(next);
    Button cancel = new Button(builder.getContext());
    cancel.setText(text(a, "取消", "Cancel"));
    cancel.setAllCaps(false);
    content.addView(cancel);
    AlertDialog dialog = builder.setView(DisplayLayout.scrollForm(content)).show();
    cancel.setOnClickListener(v -> dialog.dismiss());
    next.setOnClickListener(v -> {
      picker.clearFocus();
      if (Build.VERSION.SDK_INT >= 26 && !picker.validateInput()) return;
      int hour = picker.getHour(), minute = picker.getMinute();
      if (selection.selected(hour, minute)) dialog.dismiss();
    });
  }

  private static boolean confirmOnce(Activity a, SharedPreferences p, LocalDateTime time, Runnable refresh) {
    ZoneId zone = ZoneId.systemDefault();
    Instant now = Instant.now();
    for (ZoneOffset offset : zone.getRules().getValidOffsets(time)) {
      long start = time.toInstant(offset).toEpochMilli();
      if (start <= now.toEpochMilli()) continue;
      int lo = p.getInt("low", 50), hi = p.getInt("high", 75), heat = p.getInt("heat", 40);
      String window = ScheduleText.window(a, start);
      new AlertDialog.Builder(a).setTitle(text(a, "确认本轮预约", "Confirm top-up"))
          .setMessage(window + " (" + zone + ")\n\n" + text(a,
              "温度与健康状态允许时，窗口内可提前补到原上限 " + hi
                  + "%。到上限、自然回落到下限或窗口结束即恢复常规策略。"
                  + "仅用提醒时请按通知接电或拔线，系统休眠可能延迟通知与硬件操作。",
              "If temperature and battery health allow, you can top up to " + hi
                  + "% during this hour. The regular policy resumes at either threshold or when the window ends."
                  + " In reminder mode, plug in or unplug manually. Sleep may delay alerts and controls."))
          .setNegativeButton(text(a, "取消", "Cancel"), null)
          .setPositiveButton(text(a, "保存预约", "Save"), (d, w) -> {
            if (!eligible(p, Reading.now(a)) || BoostPlan.start(p) != 0
                || lo != p.getInt("low", 50) || hi != p.getInt("high", 75)
                || heat != p.getInt("heat", 40) || start <= System.currentTimeMillis()) {
              Toast.makeText(a, text(a, "当前阶段或时间已改变，请重新选择。",
                  "The charging phase or time has changed. Choose a new time."), Toast.LENGTH_LONG).show();
              refresh.run();
              return;
            }
            BoostPlan.save(p, start);
            refresh.run();
          }).show();
      return true;
    }
    Toast.makeText(a, text(a, "请选择当天尚未经过、在本地时区有效的时间。",
        "Choose a future time on this date that exists in your time zone."), Toast.LENGTH_LONG).show();
    return false;
  }
}
