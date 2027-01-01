package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.database.SQLException;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import io.github.rootleaf.ui.CareLanguage;
import io.github.rootleaf.ui.ThemePack;
import io.github.rootleaf.ui.PerformanceMode;
import io.github.rootleaf.ui.ThemeHome;
import io.github.rootleaf.ui.UiMotion;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A private, read-only planning surface. Drafts never enter either edition's control preferences. */
public final class CarePlannerActivity extends Activity implements ThemePack.Host {
  private static final String DRAFT = "care_planner_draft";
  private static final String PICKER = "departure_clock";
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final BroadcastReceiver updates = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) {
      if (Intent.ACTION_TIME_CHANGED.equals(intent.getAction())) { readAlarm(); loadHistory(); return; }
      if (Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction()))
        clockFormat.setTimeZone(TimeZone.getDefault());
      if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
        Reading next = Reading.fromBatteryIntent(context, intent);
        if (reading != null && next != null && reading.level == next.level
            && reading.health == next.health && reading.temp == next.temp
            && reading.status == next.status && reading.plug == next.plug) return;
        reading = next;
      } else readAlarm();
      render();
    }
  };

  private CancellationSignal pending;
  private CareForecast forecast;
  private Reading reading;
  private SharedPreferences draft;
  private int low, high, hot, target;
  private long departure, alarm, chosenAt;
  private String chosenZone;
  private boolean targetPosted, warning, deadlineWarning;
  private final Runnable renderFrame = () -> {
    targetPosted = false;
    if (!isDestroyed() && !isFinishing()) render();
  };
  private boolean held, fromAlarm, expanded, english, simple;
  private SimpleDateFormat clockFormat;
  private ThemePack theme;
  private LinearLayout page;
  private ScrollView scroll;
  private TextView levels, departureLabel, alarmLabel, estimate, explanation, evidence, saved;
  private Button alarmButton, disclosure, refresh, save, clear;
  private SeekBar slider;

  public static void open(Activity home, int resumePct, int stopPct, int hotTenths) {
    open(home, resumePct, stopPct, hotTenths, false);
  }

  public static void open(Activity home, int resumePct, int stopPct, int hotTenths, boolean policyHeld) {
    home.startActivity(new Intent(home, CarePlannerActivity.class)
        .putExtra("low", resumePct).putExtra("high", stopPct).putExtra("hot", hotTenths)
        .putExtra("held", policyHeld));
  }

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    simple = PerformanceMode.enabled(this);
    Intent intent = getIntent();
    low = intent.getIntExtra("low", -1);
    high = intent.getIntExtra("high", -1);
    hot = intent.getIntExtra("hot", -1);
    held = intent.getBooleanExtra("held", false);
    if (high < 1 || high > 100) high = -1;
    if (low < 0 || low >= high) low = -1;
    draft = getSharedPreferences(DRAFT, MODE_PRIVATE);
    readAlarm();
    chosenZone = TimeZone.getDefault().getID();
    chosenAt = System.currentTimeMillis();
    if (state != null) {
      chosenAt = state.getLong("chosen", chosenAt);
      chosenZone = state.getString("zone", chosenZone);
      departure = state.getLong("departure");
      fromAlarm = state.getBoolean("fromAlarm");
      expanded = state.getBoolean("expanded");
      target = state.getInt("target");
    } else if (hasDraft(System.currentTimeMillis())) {
      chosenAt = draft.getLong("savedAt", chosenAt);
      chosenZone = draft.getString("zone", chosenZone);
      target = draft.getInt("target", 0);
      departure = draft.getLong("departure", 0);
      fromAlarm = draft.getBoolean("fromAlarm", false);
    } else {
      target = high > 0 ? high : 75;
      departure = alarm;
      fromAlarm = alarm > 0;
    }
    page = column();
    setContentView(page);
    DisplayLayout.protectContent(this, page);
    onInterfaceThemeChanged();
    if (state != null) scroll.post(() -> scroll.scrollTo(0, state.getInt("scroll")));
    else scroll.post(() -> UiMotion.enter(scroll, 1));
  }

  @Override protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putLong("chosen", chosenAt);
    state.putString("zone", chosenZone);
    state.putInt("target", target);
    state.putLong("departure", departure);
    state.putBoolean("fromAlarm", fromAlarm);
    state.putBoolean("expanded", expanded);
    state.putInt("scroll", scroll.getScrollY());
  }

  @Override protected void onStart() {
    super.onStart();
    if (theme != ThemePack.load(this, true) || english != CareLanguage.english(this))
      onInterfaceThemeChanged();
    IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    filter.addAction(Intent.ACTION_TIME_TICK);
    filter.addAction(Intent.ACTION_TIME_CHANGED);
    filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
    filter.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
    if (Build.VERSION.SDK_INT >= 33) registerReceiver(updates, filter, Context.RECEIVER_NOT_EXPORTED);
    else registerReceiver(updates, filter);
    clockFormat.setTimeZone(TimeZone.getDefault());
    reading = Reading.now(this);
    readAlarm();
    loadHistory();
  }

  @Override protected void onStop() {
    unregisterReceiver(updates);
    page.removeCallbacks(renderFrame);
    targetPosted = false;
    if (pending != null) pending.cancel();
    super.onStop();
  }

  @Override protected void onDestroy() {
    worker.shutdownNow();
    super.onDestroy();
  }

  private void readAlarm() {
    try {
      AlarmManager manager = (AlarmManager) getSystemService(ALARM_SERVICE);
      AlarmManager.AlarmClockInfo next = manager == null ? null : manager.getNextAlarmClock();
      alarm = next == null || next.getTriggerTime() <= System.currentTimeMillis()
          ? 0 : next.getTriggerTime();
    } catch (RuntimeException unavailable) {
      alarm = 0;
    }
  }

  private void loadHistory() {
    if (pending != null) pending.cancel();
    CancellationSignal signal = new CancellationSignal();
    pending = signal;
    forecast = null;
    render();
    worker.execute(() -> {
      long now = System.currentTimeMillis();
      CareForecast rates = new CareForecast(now, hot);
      // Read only the active battery. An unrecorded policy state cannot qualify a charging span.
      String query = "SELECT ts,session,pct,temp,plugged,status,policy_allow FROM samples"
          + " WHERE id >= (SELECT first_sample FROM batteries ORDER BY generation DESC LIMIT 1)"
          + " AND id > (SELECT COALESCE(MAX(id),0) - 100000 FROM samples)"
          + " AND ts BETWEEN ? AND ? ORDER BY id";
      String[] range = {Long.toString(now - CareForecast.HISTORY), Long.toString(now)};
      try (Archive archive = new Archive(getApplicationContext());
           Cursor rows = archive.getReadableDatabase().rawQuery(query, range, signal)) {
        while (rows.moveToNext()) {
          signal.throwIfCanceled();
          rates.add(rows.getLong(0), rows.getLong(1), rows.isNull(2) ? -1 : rows.getInt(2),
              rows.isNull(3) ? Integer.MIN_VALUE : rows.getInt(3), rows.getInt(4), rows.getInt(5),
              !rows.isNull(1) && rows.getInt(6) == 1);
        }
        rates.finishConnection();
        publish(signal, rates);
      } catch (OperationCanceledException cancelled) {
        // This instance stopped or a more recent query took over.
      } catch (SQLException | IllegalStateException unavailable) {
        publish(signal, null);
      }
    });
  }

  private void publish(CancellationSignal signal, CareForecast result) {
    runOnUiThread(() -> {
      if (signal != pending || signal.isCanceled() || isDestroyed() || isFinishing()) return;
      pending = null;
      forecast = result;
      render();
    });
  }

  private String t(String zh, String en) { return english ? en : zh; }

  @Override public View onInterfaceThemeChanged() {
    int y = scroll == null ? 0 : scroll.getScrollY();
    theme = ThemePack.load(this, true);
    english = CareLanguage.english(this);
    clockFormat = new SimpleDateFormat(english ? "MMM d, HH:mm" : "M 月 d 日 HH:mm",
        english ? Locale.US : Locale.CHINA);
    setTitle(t("补电规划", "Charge planner"));
    page.removeAllViews();
    page.setBackgroundColor(theme.page);
    if (Build.VERSION.SDK_INT < 30) {
      boolean light = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
          != Configuration.UI_MODE_NIGHT_YES;
      getWindow().setStatusBarColor(theme.page);
      int icons = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
      if (Build.VERSION.SDK_INT >= 26) {
        getWindow().setNavigationBarColor(theme.page);
        icons |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
      }
      View decor = getWindow().getDecorView();
      int flags = decor.getSystemUiVisibility();
      decor.setSystemUiVisibility(light ? flags | icons : flags & ~icons);
    }
    LinearLayout bar = new LinearLayout(this);
    CareSurface.bar(bar, theme, button(t("返回首页", "Back"), v -> finish()),
        null, button(t("主题包", "Theme"), v -> ThemePack.choose(this)));
    warning = deadlineWarning = false;
    page.addView(bar);
    scroll = new ScrollView(this);
    scroll.setFocusableInTouchMode(true);
    scroll.setDescendantFocusability(ScrollView.FOCUS_BEFORE_DESCENDANTS);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout content = column();
    scroll.addView(content);
    content.setPadding(dp(16), dp(8), dp(16), dp(24));
    scroll.addOnLayoutChangeListener((v, l, top, r, bottom, ol, ot, or, ob) -> {
      int inset = Math.max(dp(16), (r - l - dp(660)) / 2);
      if (content.getPaddingLeft() != inset) content.setPadding(inset, dp(8), inset, dp(24));
    });
    CareSurface.title(text(content, getTitle().toString(), theme.titleSize, theme.ink, true), theme);

    LinearLayout goal = card(content, true);
    CareSurface.section(text(goal, t("当前电量 → 临时目标", "Current charge → Trip target"), 15, theme.ink, true),
        theme, CareSurface.GOAL);
    levels = text(goal, "", 30, theme.accent, true);
    slider = new SeekBar(this);
    slider.setMax(100);
    slider.setProgress(target);
    slider.setMinimumHeight(dp(48));
    slider.setThumbTintList(ColorStateList.valueOf(theme.accent));
    slider.setProgressTintList(ColorStateList.valueOf(theme.accent));
    slider.setProgressBackgroundTintList(ColorStateList.valueOf(theme.rule));
    slider.setContentDescription(t("临时目标百分比", "Trip target percentage"));
    slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
        if (user) {
          target = Math.max(1, progress);
          if (progress != target) slider.setProgress(target);
          if (!targetPosted) {
            targetPosted = true;
            page.postOnAnimation(renderFrame);
          }
        }
      }
      @Override public void onStartTrackingTouch(SeekBar bar) {}
      @Override public void onStopTrackingTouch(SeekBar bar) { render(); announceResult(); }
    });
    goal.addView(slider, new LinearLayout.LayoutParams(-1, dp(48)));
    Button minus = button("−5%", v -> changeTarget(target - 5));
    Button plus = button("+5%", v -> changeTarget(target + 5));
    minus.setContentDescription(t("目标降低 5 个百分点", "Decrease target by 5 points"));
    plus.setContentDescription(t("目标提高 5 个百分点", "Increase target by 5 points"));
    int preset = high > 0 ? high : 75;
    actions(goal, minus, button((high > 0 ? t("上限 ", "Limit ") : "") + preset + "%",
        v -> changeTarget(preset)), plus);
    String limit = high > 0 ? t("上限 ", "Limit ") + high + "%" : t("上限未知", "Limit unknown");
    if (low >= 0) limit = t("复充 ", "Resume ") + low + "%  ·  " + limit;
    String thermal = hot > 0 ? t("高温线 ", "Heat limit ")
        + String.format(Locale.ROOT, "%.1f °C", hot / 10d) : t("高温线未知", "Heat limit unknown");
    text(goal, t("打开时的设置  ·  ", "At opening  ·  ") + limit + "  ·  " + thermal, 14, theme.ink, false);

    LinearLayout clock = card(content, false);
    CareSurface.section(text(clock, t("出发时间", "Departure"), 16, theme.ink, true),
        theme, CareSurface.CLOCK);
    departureLabel = text(clock, "", 22, theme.accent, true);
    alarmButton = button(t("下个闹钟", "Next alarm"), v -> {
      readAlarm();
      if (alarm > 0) {
        departure = alarm;
        chosenAt = System.currentTimeMillis();
        chosenZone = clockFormat.getTimeZone().getID();
        fromAlarm = true;
      }
      render();
      announceResult();
    });
    actions(clock, button(t("选择时间", "Pick time"), v -> {
      if (getFragmentManager().findFragmentByTag(PICKER) == null)
        new ClockPicker().show(getFragmentManager(), PICKER);
    }), alarmButton);
    alarmLabel = text(clock, "", 14, theme.muted, false);

    LinearLayout result = card(content, false);
    CareSurface.section(text(result, t("按本机记录推算", "Based on your records"), 16, theme.ink, true),
        theme, CareSurface.SPEED);
    estimate = text(result, "", 22, theme.accent, true);
    explanation = text(result, "", 15, theme.ink, false);
    disclosure = button("", v -> {
      expanded = !expanded;
      if (expanded) render();
      UiMotion.disclose(evidence, expanded);
      updateDisclosure();
    });
    evidence = text(result, "", 14, theme.muted, false);
    evidence.setVisibility(expanded ? View.VISIBLE : View.GONE);
    refresh = button(t("刷新记录", "Refresh history"), v -> {
      reading = Reading.now(this);
      readAlarm();
      loadHistory();
    });
    actions(result, disclosure, refresh);
    updateDisclosure();
    saved = text(content, "", 14, theme.muted, false);
    saved.setPadding(dp(4), dp(14), dp(4), dp(8));
    save = button(t("保存草稿", "Save draft"), v -> saveDraft());
    clear = button(t("删除草稿", "Delete draft"), v -> {
      draft.edit().clear().apply();
      render();
      Toast.makeText(this, t("已删除本机草稿", "Local draft deleted"), Toast.LENGTH_SHORT).show();
    });
    actions(content, save, clear);
    render();
    if (y > 0) scroll.post(() -> scroll.scrollTo(0, y));
    return scroll;
  }

  private void updateDisclosure() {
    disclosure.setText(expanded ? t("收起记录依据", "Hide evidence") : t("查看记录依据", "Show evidence"));
  }

  private void changeTarget(int value) {
    target = Math.max(1, Math.min(100, value));
    if (target != slider.getProgress()) slider.setProgress(target);
    render();
  }

  private void announceResult() {
    UiMotion.enter(estimate, 0);
    estimate.announceForAccessibility(estimate.getText());
  }

  private void render() {
    if (targetPosted) { page.removeCallbacks(renderFrame); targetPosted = false; }
    long now = System.currentTimeMillis();
    int level = reading == null ? -1 : reading.level;
    enabled(refresh, pending == null);
    ThemeHome.setTextIfChanged(levels, (level < 0 ? "—" : level + "%") + "  →  " + target + "%");
    ThemeHome.setTextIfChanged(departureLabel, departure == 0 ? t("待选择", "Choose a time") : stamp(departure));
    enabled(alarmButton, alarm > now);
    PlannerDraft.State validity = PlannerDraft.validate(now, chosenAt, departure, fromAlarm,
        alarm, chosenZone, clockFormat.getTimeZone().getID());
    boolean changed = validity != PlannerDraft.State.READY && validity != PlannerDraft.State.PICK;
    if (changed != deadlineWarning) {
      deadlineWarning = changed;
      CareSurface.warning(alarmLabel, theme, changed);
      if (!changed) alarmLabel.setTextColor(simple ? theme.ink : theme.muted);
    }
    if (validity == PlannerDraft.State.ZONE_CHANGED) {
      ThemeHome.setTextIfChanged(alarmLabel, t("时区已变化，请按当地时间重新选择。", "Time zone changed. Pick a new local departure."));
    } else if (validity == PlannerDraft.State.CLOCK_CHANGED) {
      ThemeHome.setTextIfChanged(alarmLabel, t("系统时间已回拨，请重新选择。", "Clock moved back. Select a new departure."));
    } else if (validity == PlannerDraft.State.EXPIRED) {
      ThemeHome.setTextIfChanged(alarmLabel, t("出发时间已过，请重新选择。", "Departure has passed. Choose a new time."));
    } else if (changed) {
      ThemeHome.setTextIfChanged(alarmLabel, t("原闹钟已变更，请重新选择出发时间。",
          "The selected alarm changed. Choose a new departure."));
    } else if (alarm > now) {
      ThemeHome.setTextIfChanged(alarmLabel, t("系统闹钟  ·  ", "System alarm  ·  ") + stamp(alarm));
    } else {
      ThemeHome.setTextIfChanged(alarmLabel, t("暂无可读取的闹钟，可自选今天或明天的时间。",
          "No upcoming alarm available. Pick a time today or tomorrow."));
    }
    CareForecast.Estimate fit = forecast == null || reading == null ? null
        : forecast.estimate(level, target, reading.plug);
    String caution = blocker(level);
    boolean reached = level >= target && (high < 0 || target <= high) && reading != null
        && reading.health == BatteryManager.BATTERY_HEALTH_GOOD && reading.temp > 0
        && (hot <= 0 || reading.temp < hot);
    boolean cautionActive = caution != null && !reached;
    if (warning != cautionActive) {
      warning = cautionActive;
      CareSurface.warning(explanation, theme, warning);
    }
    if (caution != null) {
      ThemeHome.setTextIfChanged(estimate, reached ? t("已达到目标", "Target reached")
          : t("暂缓推算", "Estimate on hold"));
      ThemeHome.setTextIfChanged(explanation, caution);
    } else if (pending != null) {
      ThemeHome.setTextIfChanged(estimate, t("正在读取记录…", "Reading history…"));
      ThemeHome.setTextIfChanged(explanation, "");
    } else if (forecast == null) {
      ThemeHome.setTextIfChanged(estimate, t("无法读取本机记录", "History unavailable"));
      ThemeHome.setTextIfChanged(explanation, t("请稍后重新打开规划页。", "Reopen the planner to retry."));
    } else if (fit == null || fit.weakest < CareForecast.REQUIRED) {
      ThemeHome.setTextIfChanged(estimate, t("有效记录不足", "More records needed"));
      ThemeHome.setTextIfChanged(explanation, t("开启本机采样后，每个经过的 10% 电量段须有同类电源的 3 次有效记录。",
          "Enable local recording. Each 10% band needs 3 qualifying runs on the same power source type."));
    } else if (fit.unstable) {
      ThemeHome.setTextIfChanged(estimate, t("充电速度差异过大", "Charging rates vary widely"));
      ThemeHome.setTextIfChanged(explanation, t("同一电量段的速率差超过 3 倍，暂不显示时间。",
          "Rates in one band vary by more than 3×. A time estimate would be unreliable."));
    } else {
      long fast = (fit.fast + CareForecast.MINUTE - 1) / CareForecast.MINUTE;
      long slow = (fit.slow + CareForecast.MINUTE - 1) / CareForecast.MINUTE;
      ThemeHome.setTextIfChanged(estimate, t("约 ", "About ") + fast + (fast == slow ? "" : "–" + slow)
          + t(" 分钟", " min"));
      long start = departure - slow * CareForecast.MINUTE;
      String message;
      if (changed || departure <= 0) {
        message = t("选定出发时间后可倒推开始时间。", "Select a departure to work back to a start time.");
      } else if (now + fit.fast > departure) {
        message = t("按最快记录推算，剩余时间仍不足。", "Even the fastest observed pace needs more time.");
      } else if (start < now) {
        message = t("按较慢记录推算，剩余时间偏紧。", "There may be too little time at the slower pace.");
      } else {
        message = t("按较慢速度倒推，参考开始时间为 ", "Start time at the slower pace  ·  ") + stamp(start);
      }
      ThemeHome.setTextIfChanged(explanation, message + t("\n仅计持续充电时间。若起始电量改变，请重新查看。",
          "\nAssumes uninterrupted charging from the current level. Recheck if it changes."));
    }
    if (expanded) ThemeHome.setTextIfChanged(evidence, evidenceText(fit, level));
    boolean exists = hasDraft(now);
    clear.setVisibility(exists ? View.VISIBLE : View.GONE);
    String note = t("只保存在本机，到时失效。不会设闹钟或执行控充。",
        "Local drafts expire at departure. No alarms or charging actions are scheduled.");
    if (exists) {
      long time = draft.getLong("departure", 0);
      boolean verified = PlannerDraft.validate(now, draft.getLong("savedAt", 0), time,
          draft.getBoolean("fromAlarm", false), alarm, draft.getString("zone", null),
          clockFormat.getTimeZone().getID()) == PlannerDraft.State.READY;
      note = (verified ? t("已保存  ·  ", "Saved  ·  ") : t("草稿时间待确认  ·  ", "Recheck draft time  ·  "))
          + draft.getInt("target", 0) + "%  ·  " + stamp(time) + "\n" + note;
    }
    ThemeHome.setTextIfChanged(saved, note);
    enabled(save, departure > now && !changed && (high < 0 || target <= high));
  }

  private String blocker(int level) {
    if (level < 0) return t("等待系统报告有效电量。", "Waiting for a valid battery level.");
    if (reading.health != BatteryManager.BATTERY_HEALTH_GOOD)
      return t("系统电池健康异常或未知，请先核对。", "Battery health is unknown or needs attention.");
    if (reading.temp == Integer.MIN_VALUE || reading.temp <= 0 || (hot > 0 && reading.temp >= hot))
      return t("温度缺测、过低或达到高温线。", "Temperature is unavailable, too low or at the heat limit.");
    if (high > 0 && target > high)
      return t("目标超过上限，请降低目标。", "The target exceeds the limit. Choose a lower target.");
    if (level >= target) return t("当前电量已足够。", "The current charge meets your target.");
    if (held) return t("打开时处于保护或等待复充阶段。可从首页刷新后重试。",
        "A protection or recharge hold was active. Refresh on the home screen and reopen.");
    if (reading.plug != 0 && (reading.plug < 0 || reading.status != BatteryManager.BATTERY_STATUS_CHARGING))
      return t("供电状态未知或接电后未在充电。", "Power state is unknown or charging is paused.");
    return null;
  }

  private String evidenceText(CareForecast.Estimate fit, int level) {
    StringBuilder out = new StringBuilder();
    if (fit != null && level >= 0 && level < target) {
      String source;
      switch (fit.source) {
        case 1: source = t("适配器", "AC adapter"); break;
        case 2: source = "USB"; break;
        case 4: source = t("无线", "Wireless"); break;
        default: source = t("底座", "Dock"); break;
      }
      if (reading.plug != 0 || fit.observationsTotal > 0)
        out.append(t("供电类型  ·  ", "Source type  ·  ")).append(source).append('\n');
      for (int i = level / 10; i <= (target - 1) / 10; i++) {
        out.append(i * 10).append("–").append((i + 1) * 10).append("%  ·  ")
            .append(fit.observations[i]).append(t(" 次接电记录", " runs")).append('\n');
      }
    }
    return out.append(t("近 30 天当前电池最多 10 万条采样。每段取同类电源最近 21 次接电，每次只用允许充电、连续至少 2 分钟且上升至少 3 个百分点的最宽片段。按各段最快和最慢速度分别累加。离电时选记录覆盖最全的供电类型。",
        "Up to 100,000 samples from this battery over 30 days. Each band uses up to 21 recent connections per source type. Each contributes its widest allowed charging span of at least 2 minutes and 3 points. The range sums each band's fastest and slowest times. Unplugged, the best-covered source type is used.")).toString();
  }

  private String stamp(long time) {
    return clockFormat.format(new Date(time));
  }

  private boolean hasDraft(long now) {
    return CareForecast.validDraft(now, draft.getLong("savedAt", 0),
        draft.getLong("departure", 0), draft.getInt("target", 0));
  }

  private void saveDraft() {
    readAlarm();
    clockFormat.setTimeZone(TimeZone.getDefault());
    render();
    if (!save.isEnabled()) return;
    draft.edit().putLong("savedAt", System.currentTimeMillis()).putLong("departure", departure)
        .putInt("target", target).putBoolean("fromAlarm", fromAlarm).putString("zone", chosenZone).apply();
    render();
    saved.announceForAccessibility(saved.getText());
  }

  public static final class ClockPicker extends DialogFragment {
    @Override public Dialog onCreateDialog(Bundle state) {
      CarePlannerActivity host = (CarePlannerActivity) getActivity();
      Calendar initial = Calendar.getInstance();
      if (host.departure > initial.getTimeInMillis()) initial.setTimeInMillis(host.departure);
      else initial.add(Calendar.HOUR_OF_DAY, 2);
      TimePickerDialog picker = new TimePickerDialog(host, (view, hour, minute) -> {
        long now = System.currentTimeMillis();
        long selected = CareForecast.departure(now, hour, minute, TimeZone.getDefault());
        if (selected <= now) {
          Toast.makeText(host, host.t("本地时区没有这个时刻，请重新选择。",
              "That time does not exist in this time zone."), Toast.LENGTH_LONG).show();
          return;
        }
        host.departure = selected;
        host.chosenAt = now;
        host.chosenZone = TimeZone.getDefault().getID();
        host.fromAlarm = false;
        host.render();
        host.announceResult();
      }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), true);
      picker.setTitle(host.t("下次出发时间", "Next departure"));
      picker.setButton(DialogInterface.BUTTON_POSITIVE, host.t("确定", "OK"), picker);
      picker.setButton(DialogInterface.BUTTON_NEGATIVE, host.t("取消", "Cancel"), picker);
      return picker;
    }
  }

  private void enabled(Button button, boolean enabled) {
    button.setEnabled(enabled);
    button.setAlpha(enabled ? 1f : 0.55f);
  }

  private int dp(int size) { return Math.round(getResources().getDisplayMetrics().density * size); }

  private LinearLayout column() {
    LinearLayout result = new LinearLayout(this);
    result.setOrientation(LinearLayout.VERTICAL);
    return result;
  }

  private LinearLayout card(LinearLayout parent, boolean primary) {
    LinearLayout card = column();
    CareSurface.card(card, theme, primary);
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.topMargin = dp(12);
    parent.addView(card, params);
    return card;
  }

  private TextView text(LinearLayout parent, String value, int size, int color, boolean bold) {
    TextView label = new TextView(this);
    label.setText(value);
    label.setTextSize(size);
    label.setTextColor(simple && color == theme.muted ? theme.ink : color);
    label.setLineSpacing(dp(2), 1f);
    label.setPadding(0, dp(2), 0, dp(4));
    if (bold) label.setTypeface(theme.titleFace);
    if (bold && size == 16 && Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
    parent.addView(label);
    return label;
  }

  private Button button(String label, View.OnClickListener action) {
    Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
    button.setText(label);
    CareSurface.styleButton(button, theme, false);
    button.setOnClickListener(action);
    return button;
  }

  private void actions(LinearLayout parent, Button... buttons) {
    LinearLayout row = new LinearLayout(this);
    row.setGravity(Gravity.CENTER_VERTICAL);
    boolean stack = getResources().getConfiguration().fontScale >= 1.4f
        || getResources().getConfiguration().screenWidthDp < 350;
    if (stack) row.setOrientation(LinearLayout.VERTICAL);
    for (Button button : buttons) {
      LinearLayout.LayoutParams params = stack ? new LinearLayout.LayoutParams(-1, -2)
          : new LinearLayout.LayoutParams(0, -2, 1);
      if (row.getChildCount() > 0) {
        if (stack) params.topMargin = dp(6);
        else params.setMarginStart(dp(6));
      }
      if (parent == levels.getParent()) CareSurface.styleButton(button, theme, true);
      row.addView(button, params);
    }
    parent.addView(row);
  }
}
