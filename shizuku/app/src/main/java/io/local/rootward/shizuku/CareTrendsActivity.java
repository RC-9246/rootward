package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.database.SQLException;
import android.net.Uri;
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
import io.github.rootleaf.ui.SlidingSelection;
import io.github.rootleaf.ui.ThemePack;
import io.github.rootleaf.ui.PerformanceMode;
import io.github.rootleaf.ui.ThemeHome;
import io.github.rootleaf.ui.UiMotion;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Both editions read their own local archive. Opening the page never enables recording or control. */
public final class CareTrendsActivity extends Activity implements ThemePack.Host, HistoryBackup.Listener {
  private static final int MATCH = -1, WRAP = -2, EXPORT = 810;
  private static final int[] HOURS = {1, 24, 168, 720};
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private final SimpleDateFormat clock = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT);
  private boolean english, failed, pickingFile, exporting;
  private int period = 1, selected = -1, first = 0, second = 1, restoreY;
  private long until;
  private TrendHistory.Metric metric = TrendHistory.Metric.LEVEL;
  private CancellationSignal pending;
  private ThemePack theme;
  private TrendHistory history;
  private LinearLayout root, toolbar, content, results;
  private ScrollView scroll;
  private TextView metricValue, detail, spread, comparison;
  private Button export, pickA, pickB;
  private TrendChart chart;
  private SeekBar seek;
  private SlidingSelection periods, measures;
  private boolean inspectionPosted, simple;
  private static final TrendHistory.Metric[] METRICS = TrendHistory.Metric.values();
  private final String[] cursorLabels = new String[METRICS.length];
  private final String[] rangeLabels = new String[METRICS.length];
  private final Date cursorDate = new Date();
  private int formattedIndex = -1;
  private String formattedTime;
  private final Runnable inspectFrame = () -> {
    inspectionPosted = false;
    if (history != null && chart != null && !isDestroyed()) inspect();
  };

  public static void open(Activity home) {
    home.startActivity(new Intent(home, CareTrendsActivity.class));
  }

  @Override public void onCreate(Bundle saved) {
    super.onCreate(saved);
    simple = PerformanceMode.enabled(this);
    english = CareLanguage.english(this);
    until = System.currentTimeMillis();
    if (saved != null) {
      period = saved.getInt("period", period);
      metric = TrendHistory.Metric.values()[saved.getInt("metric")];
      until = saved.getLong("until", until);
      history = (TrendHistory) getLastNonConfigurationInstance();
      if (history != null) {
        selected = saved.getInt("selected", -1);
        first = saved.getInt("first", 0);
        second = saved.getInt("second", 1);
        pickingFile = saved.getBoolean("pickingFile");
      }
      restoreY = saved.getInt("scroll");
    }
    setTitle(tr("历史趋势", "Trends"));
    root = column();
    toolbar = new LinearLayout(this);
    toolbar.setGravity(Gravity.CENTER_VERTICAL);
    toolbar.setPadding(dp(12), dp(4), dp(12), dp(4));
    root.addView(toolbar);
    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setFocusableInTouchMode(true);
    scroll.setDescendantFocusability(ScrollView.FOCUS_BEFORE_DESCENDANTS);
    content = column();
    content.setPadding(dp(16), dp(6), dp(16), dp(24));
    scroll.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
      int margin = Math.max(dp(16), (r - l - dp(720)) / 2);
      if (content.getPaddingLeft() != margin) content.setPadding(margin, dp(6), margin, dp(24));
    });
    scroll.addView(content);
    root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
    setContentView(root);
    DisplayLayout.protectContent(this, root);
    onInterfaceThemeChanged();
    if (history == null) load();
    if (saved == null) scroll.post(() -> UiMotion.enter(scroll, 1));
  }

  @Override protected void onStart() {
    super.onStart();
    if (theme != ThemePack.load(this, true) || english != CareLanguage.english(this))
      onInterfaceThemeChanged();
  }

  @Override public Object onRetainNonConfigurationInstance() {
    return history;
  }

  @Override protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putInt("metric", metric.ordinal());
    state.putInt("period", period);
    state.putLong("until", until);
    state.putInt("selected", selected);
    state.putInt("first", first);
    state.putInt("second", second);
    state.putBoolean("pickingFile", pickingFile);
    state.putInt("scroll", scroll.getScrollY());
  }

  @Override protected void onDestroy() {
    if (pending != null) pending.cancel();
    io.shutdown();
    super.onDestroy();
  }

  @Override public View onInterfaceThemeChanged() {
    if (scroll.getScrollY() > 0) restoreY = scroll.getScrollY();
    english = CareLanguage.english(this);
    theme = ThemePack.load(this, true);
    root.setBackgroundColor(theme.page);
    if (Build.VERSION.SDK_INT < 30) {
      boolean day = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
          != Configuration.UI_MODE_NIGHT_YES;
      int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
      getWindow().setStatusBarColor(theme.page);
      if (Build.VERSION.SDK_INT >= 26) {
        flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().setNavigationBarColor(theme.page);
      }
      View decor = getWindow().getDecorView();
      int before = decor.getSystemUiVisibility();
      decor.setSystemUiVisibility(day ? before | flags : before & ~flags);
    }
    Button back = button(tr("返回", "Back"), this::goHome);
    Button refresh = button(tr("刷新", "Refresh"), () -> changePeriod(period));
    Button picker = button(tr("主题包", "Themes"), () -> ThemePack.choose(this));
    picker.setContentDescription(tr("主题包，当前", "Theme, current ") + CareLanguage.themeName(this, theme.design));
    CareSurface.bar(toolbar, theme, back, refresh, picker);
    content.removeAllViews();
    CareSurface.title(label(content, tr("历史趋势", "Trends"), theme.titleSize, theme.ink, true), theme);
    String[] durations = english ? new String[]{"1 h", "24 h", "7 d", "30 d"}
        : new String[]{"1 小时", "24 小时", "7 天", "30 天"};
    Configuration config = getResources().getConfiguration();
    boolean tight = config.screenWidthDp < 225 * config.fontScale;
    periods = selector(tight ? (english ? new String[]{"1h","24h","7d","30d"}
        : new String[]{"1时","24时","7天","30天"}) : durations, period, this::changePeriod);
    for (int i = 0; i < durations.length; i++)
      periods.getChildAt(i).setContentDescription(durations[i]);
    content.addView(periods, spaced(8));
    results = column();
    content.addView(results);
    render();
    return scroll;
  }

  private void goHome() {
    if (isTaskRoot()) {
      Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
      if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
          | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
    finish();
  }

  @Override public void onHistoryRestored() {
    if (!isFinishing() && !isDestroyed()) changePeriod(period);
  }

  private void changePeriod(int index) {
    periods.select(index);
    period = index;
    until = System.currentTimeMillis();
    restoreY = 0;
    selected = -1;
    scroll.scrollTo(0, 0);
    load();
  }

  private void load() {
    if (pending != null) pending.cancel();
    CancellationSignal signal = new CancellationSignal();
    pending = signal;
    failed = false;
    history = null;
    if (results.getChildCount() == 0 || chart != null || results.getChildCount() > 1) render();
    long end = until;
    long start = end - HOURS[period] * 3600000L;
    Context context = getApplicationContext();
    io.execute(() -> {
      if (signal.isCanceled()) return;
      TrendHistory value;
      try (Archive archive = new Archive(context)) {
        value = query(archive, start, end, signal);
      } catch (OperationCanceledException cancelled) {
        return;
      } catch (SQLException | IllegalStateException problem) {
        value = null;
      }
      TrendHistory loaded = value;
      runOnUiThread(() -> {
        if (isDestroyed() || isFinishing() || signal != pending) return;
        pending = null;
        history = loaded;
        failed = loaded == null;
        if (!failed) {
          first = loaded.suggestedA;
          second = loaded.suggestedB;
        }
        render();
        UiMotion.enter(results, 0);
      });
    });
  }

  private static TrendHistory query(Archive archive, long start, long end, CancellationSignal signal) {
    String sql = "SELECT s.id,s.ts,s.session,s.pct,s.temp,s.ua,s.plugged,s.status,s.charge_uah,"
        + "s.interactive,s.mv,s.policy_allow,a.label FROM samples s LEFT JOIN accessories a"
        + " ON a.first_id=s.id AND a.first_ts=s.ts WHERE s.ts BETWEEN ? AND ?"
        + " AND s.id >= (SELECT first_sample FROM batteries ORDER BY generation DESC LIMIT 1)"
        + " ORDER BY s.id DESC LIMIT " + (TrendHistory.MAX_ROWS + 1);
    ArrayList<TrendHistory.Row> rows = new ArrayList<>();
    boolean clipped = false;
    try (Cursor c = archive.getReadableDatabase().rawQuery(sql,
        new String[]{Long.toString(start), Long.toString(end)}, signal)) {
      while (c.moveToNext()) {
        signal.throwIfCanceled();
        if (rows.size() == TrendHistory.MAX_ROWS) {
          clipped = true;
          break;
        }
        SessionSeries.Sample p = new SessionSeries.Sample(c.getLong(0), c.getLong(1),
            c.isNull(2) ? Long.MIN_VALUE : c.getLong(2), reported(c, 3), reported(c, 4),
            reported(c, 5), reported(c, 6), reported(c, 7), reported(c, 8), reported(c, 9), reported(c, 10));
        rows.add(new TrendHistory.Row(p, reported(c, 11), c.getString(12)));
      }
    }
    signal.throwIfCanceled();
    Collections.reverse(rows);
    return new TrendHistory(rows, clipped);
  }

  private static int reported(Cursor c, int column) {
    return c.isNull(column) ? SessionSeries.UNKNOWN : c.getInt(column);
  }

  private void render() {
    scroll.removeCallbacks(inspectFrame);
    inspectionPosted = false;
    results.removeAllViews();
    formattedIndex = -1;
    java.util.Arrays.fill(rangeLabels, null);
    chart = null;
    seek = null;
    metricValue = detail = spread = comparison = null;
    measures = null;
    export = pickA = pickB = null;
    if (history == null) {
      label(results, failed ? tr("读取失败，请点「刷新」重试。", "Could not read history. Tap Refresh to retry.")
          : tr("正在读取本机记录…", "Loading local history…"), 15, theme.muted, false);
      if (failed) addBackup(results);
      return;
    }
    if (history.rows.isEmpty()) {
      showEmpty();
      return;
    }
    int n = history.rows.size();
    if (selected < 0 || selected >= n) selected = n - 1;
    String count = tr("当前电池 · " + n + " 个样本 · 观测 ", "Current battery · " + n + " samples · observed ")
        + elapsed(history.overall.duration);
    label(results, count, 14, theme.muted, false);
    if (history.clipped) label(results,
        tr("仅显示并导出最近 60,000 条记录。", "Showing and exporting the latest 60,000 records."),
        14, theme.accent, false);
    showPlot();
    showThermal();
    showComparison();
    if (restoreY > 0) {
      int y = restoreY;
      restoreY = 0;
      scroll.post(() -> scroll.scrollTo(0, y));
    }
  }

  private void showEmpty() {
    LinearLayout box = card();
    CareSurface.section(label(box, tr("这段时间还没有记录", "No records in this period"),
        20, theme.ink, true), theme, CareSurface.CALENDAR);
    boolean acc = CareSurface.isAcc(this);
    label(box, acc
        ? tr("在首页的养护工具中开启后台采样，再回来刷新。换电后只统计新电池。",
            "Enable background sampling in the care tools on Home, then refresh. Only the current battery is included.")
        : tr("在首页开启记录与提醒，再回来刷新。换电后只统计新电池。",
            "Start recording and reminders on Home, then refresh. Only the current battery is included."),
        15, theme.muted, false);
    if (period < HOURS.length - 1) box.addView(button(tr("查看近 30 天", "View 30 days"),
        () -> changePeriod(HOURS.length - 1)), spaced(8));
    addBackup(box);
    Reading current = Reading.now(this);
    if (current != null) {
      LinearLayout now = card();
      label(now, tr("当前系统读数", "System reading now"), 17, theme.ink, true);
      label(now, (current.level < 0 ? "—" : current.level + "%") + "   ·   "
          + current.temperature() + "   ·   " + current.power(), 20, theme.accent, true);
      label(now, clock.format(new Date(current.time)) + tr(" · 临时读数，未写入历史", " · Preview only"),
          14, theme.muted, false);
    }
  }

  private void showPlot() {
    LinearLayout box = card();
    String[] names = english ? new String[]{"Level", "Temp", "Power", "Current"}
        : new String[]{"电量", "温度", "功率", "电流"};
    boolean compact = getResources().getConfiguration().screenWidthDp
        < (english ? 354 : 280) * getResources().getConfiguration().fontScale;
    measures = selector(compact ? new String[]{"%", "°C", "W", "mA"} : names,
        metric.ordinal(), index -> {
          metric = METRICS[index];
          updateMetric();
          UiMotion.enter(chart, 0);
        });
    for (int i = 0; i < names.length; i++) measures.getChildAt(i).setContentDescription(names[i]);
    box.addView(measures);
    metricValue = label(box, "", 28, theme.accent, true);
    metricValue.setFontFeatureSettings("tnum");
    spread = label(box, "", 14, theme.muted, false);
    seek = new SeekBar(this);
    seek.setMax(history.rows.size() - 1);
    seek.setKeyProgressIncrement(1);
    seek.setProgress(selected);
    seek.setMinimumHeight(dp(48));
    seek.setProgressTintList(ColorStateList.valueOf(theme.accent));
    seek.setProgressBackgroundTintList(ColorStateList.valueOf(theme.rule));
    seek.setThumbTintList(ColorStateList.valueOf(theme.accent));
    chart = new TrendChart(this, history, theme, seek);
    int height = dp(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 152 : 208);
    box.addView(chart, new LinearLayout.LayoutParams(MATCH, height));
    box.addView(seek);
    if (history.rows.size() == 1) seek.setVisibility(View.GONE);
    detail = label(box, "", 15, theme.ink, false);
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
        if (selected == value) return;
        selected = value;
        if (!inspectionPosted) {
          inspectionPosted = true;
          scroll.postOnAnimation(inspectFrame);
        }
      }
      @Override public void onStartTrackingTouch(SeekBar bar) {}
      @Override public void onStopTrackingTouch(SeekBar bar) {}
    });
    updateMetric();
    export = button(tr("导出 CSV", "Export CSV"), this::chooseFile);
    CareSurface.icon(export, theme, CareSurface.EXPORT);
    export.setEnabled(!exporting && !pickingFile);
    box.addView(export, spaced(8));
    label(box, tr("导出所选时段的全部指标，缺测值留空。", "All metrics for this period. Missing values stay blank."),
        13, theme.muted, false);
    addBackup(box);
  }

  private void addBackup(LinearLayout box) {
    Button backup = button(tr("历史备份与恢复", "Back up or restore history"),
        () -> HistoryBackup.show(this));
    CareSurface.icon(backup, theme, CareSurface.ARCHIVE);
    box.addView(backup, spaced(8));
  }

  private void updateMetric() {
    if (inspectionPosted) {
      scroll.removeCallbacks(inspectFrame);
      inspectionPosted = false;
    }
    chart.setMetric(metric);
    String range = rangeLabels[metric.ordinal()];
    if (range == null) {
      TrendHistory.Range bounds = history.range(metric);
      String low = metric.display(bounds.low), high = metric.display(bounds.high);
      range = bounds.count == 0 ? tr("该时段没有此项读数", "No readings for this metric")
        : (low.equals(high) ? low : low + " – " + high)
            + "   ·   " + bounds.count + "/" + history.rows.size() + tr(" 个有效值", " available");
      rangeLabels[metric.ordinal()] = range;
    }
    ThemeHome.setTextIfChanged(spread, range);
    inspect();
  }

  private void inspect() {
    SessionSeries.Sample p = history.point(selected);
    if (formattedIndex != selected) {
      formattedIndex = selected;
      cursorDate.setTime(p.time);
      formattedTime = clock.format(cursorDate);
      for (TrendHistory.Metric item : METRICS)
        cursorLabels[item.ordinal()] = item.display(item.value(p));
    }
    String reading = cursorLabels[metric.ordinal()];
    ThemeHome.setTextIfChanged(metricValue, reading);
    String state;
    switch (p.status) {
      case 2: state = tr("正在充电", "Charging"); break;
      case 3: state = tr("正在放电", "Discharging"); break;
      case 4: state = tr("未充电", "Not charging"); break;
      case 5: state = tr("已充满", "Full"); break;
      default: state = tr("状态未知", "Unknown status");
    }
    String time = formattedTime;
    StringBuilder line = new StringBuilder(time).append("   ·   ").append(state).append('\n');
    for (TrendHistory.Metric item : METRICS) {
      if (item == metric) continue;
      if (line.charAt(line.length() - 1) != '\n') line.append("   ·   ");
      line.append(cursorLabels[item.ordinal()]);
    }
    ThemeHome.setTextIfChanged(detail, line.toString());
    seek.setContentDescription(tr("选择采样点 ", "Inspect sample ") + (selected + 1) + "/"
        + history.rows.size() + "   " + time + "   " + reading);
    chart.moveCursor();
  }

  private void showThermal() {
    LinearLayout box = card();
    CareSurface.section(label(box, tr("温度与充电表现", "Temperature & charging"),
        18, theme.ink, true), theme, CareSurface.TEMPERATURE);
    SessionStats charging = history.charging;
    String power = charging.powerTime == 0 ? "—"
        : String.format(Locale.ROOT, "%+.2f W", charging.powerArea / charging.powerTime);
    label(box, power + tr("  平均充电净功率", "  Mean net charging power"), 19, theme.accent, true);
    String temp = TrendHistory.Metric.TEMP.display(history.range(TrendHistory.Metric.TEMP).high);
    String warm = history.temperatureTime == 0 ? "—" : elapsed(history.warmTime);
    label(box, tr("接电 ", "Connected ") + elapsed(history.connectedTime)
        + tr(" · 充电 ", " · Charging ") + elapsed(charging.duration)
        + tr("\n功率有效时长 ", "\nPower coverage ") + elapsed(charging.powerTime)
        + tr("\n最高温度 ", "\nPeak ") + temp + "   ·   ≥" + TrendHistory.REFERENCE_C + " °C  " + warm
        + tr("\n温度有效时长 ", "\nTemperature coverage ") + elapsed(history.temperatureTime),
        15, theme.ink, false);
    SessionStats.Rate idle = history.unplugged.noninteractive;
    if (idle.duration > 0) {
      label(box, tr("离电息屏时电量变化 ", "Unplugged, screen off ")
          + String.format(Locale.ROOT, "%+.1f", idle.netPct * 3600000d / idle.duration)
          + tr(" 个百分点/小时 · ", " percentage points/h · ") + elapsed(idle.duration), 15, theme.ink, false);
    }
    label(box, tr("按相邻读数的时长加权。功率来自电池端电流和电压，正值表示流入电池。温度计时要求两端均达到参考值。",
        "Time-weighted from consecutive readings. Positive net power flows into the battery. Heat time counts intervals with both ends at or above the reference."),
        13, theme.muted, false);
    String gaps = tr("分段 ", "Breaks ") + history.breaks + tr(" 次，含时间回拨或重复 ", ", including clock repeats or reversals ")
        + history.clockChanges + tr(" 次。更换电源、采样重启或间隔超过 150 秒时断开曲线。",
            ". A supply change, recording restart or gap over 150 s breaks the line.");
    label(box, gaps, 13, theme.muted, false);
    int peak = history.range(TrendHistory.Metric.TEMP).peakIndex;
    if (peak >= 0 && history.rows.size() > 1) {
      box.addView(button(tr("定位最高温度", "Inspect peak temperature"), () -> {
        metric = TrendHistory.Metric.TEMP;
        measures.select(metric.ordinal());
        seek.setProgress(peak);
        updateMetric();
        int y = results.getTop() + ((View) measures.getParent()).getTop();
        if (UiMotion.enabled(scroll)) scroll.smoothScrollTo(0, y);
        else scroll.scrollTo(0, y);
        seek.announceForAccessibility(seek.getContentDescription());
      }), spaced(8));
    }
  }

  private void showComparison() {
    LinearLayout box = card();
    CareSurface.section(label(box, tr("充电器与线材对比", "Chargers & cables"),
        18, theme.ink, true), theme, CareSurface.COMPARE);
    if (history.trials.size() < 2) {
      label(box, tr("需要两段接电记录。分别使用两套配件，在相近电量和温度下息屏充电，或选择更长时段。",
          "Two plug-in sessions are needed. Record each setup with the screen off at similar levels and temperatures, or choose a longer period."),
          15, theme.muted, false);
      return;
    }
    label(box, tr("可在最近 " + history.trials.size() + " 段中更换对比对象，默认选取匹配时间最长的两段。",
        "Choose from the last " + history.trials.size() + " sessions. The default pair has the longest matching time."),
        14, theme.muted, false);
    pickA = button("", () -> chooseTrial(true));
    pickB = button("", () -> chooseTrial(false));
    box.addView(pickA, spaced(6));
    box.addView(pickB, spaced(6));
    comparison = label(box, "", 16, theme.ink, false);
    compare();
    label(box, tr("仅比较策略允许、息屏且正在充电的区间。每 5% 电量和 2 °C 分档，按两段的共同观测时长加权。结果为电池净电流。",
        "Only screen-off charging intervals allowed by policy qualify. Net battery current is weighted by shared time within matching 5% charge and 2 °C temperature bands."),
        13, theme.muted, false);
  }

  private String trialName(TrendHistory.Trial trial) {
    String text = clock.format(new Date(trial.first.time)) + "  ·  " + elapsed(trial.last.time - trial.first.time);
    return trial.label == null || trial.label.isEmpty() ? text : trial.label + "\n" + text;
  }

  private void chooseTrial(boolean a) {
    String[] labels = new String[history.trials.size()];
    for (int i = 0; i < labels.length; i++) labels[i] = trialName(history.trials.get(i));
    new AlertDialog.Builder(this).setTitle(tr("选择接电记录 ", "Select session ") + (a ? "A" : "B"))
        .setSingleChoiceItems(labels, a ? first : second, (dialog, index) -> {
          if (a) {
            if (index == second) second = first;
            first = index;
          } else {
            if (index == first) first = second;
            second = index;
          }
          dialog.dismiss();
          compare();
          UiMotion.enter(comparison, 0);
        }).setNegativeButton(tr("取消", "Cancel"), null).show();
  }

  private void compare() {
    TrendHistory.Trial a = history.trials.get(first), b = history.trials.get(second);
    pickA.setText("A   ·   " + trialName(a));
    pickB.setText("B   ·   " + trialName(b));
    TrendHistory.Comparison match = new TrendHistory.Comparison(a, b);
    String result = Double.isNaN(match.firstMa)
        ? tr("共同观测不足 3 分钟，暂不能比较", "At least 3 matched minutes are needed")
        : String.format(Locale.ROOT, "A  %.0f mA    ·    B  %.0f mA", match.firstMa, match.secondMa);
    comparison.setText(result + tr("\n匹配 ", "\nMatched ") + elapsed(match.duration)
        + "   ·   " + match.bins + tr(" 个相同条件档", " shared bands")
        + tr("\n条件不符的间隔  A ", "\nExcluded intervals  A ") + a.data.rejected + "   ·   B " + b.data.rejected);
  }

  private void chooseFile() {
    if (pickingFile || exporting || history == null) return;
    Intent document = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("text/csv").putExtra(Intent.EXTRA_TITLE, "Rootward-" + HOURS[period] + "h-"
            + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(new Date(until)) + ".csv");
    try {
      pickingFile = true;
      export.setEnabled(false);
      startActivityForResult(document, EXPORT);
    } catch (ActivityNotFoundException | SecurityException unavailable) {
      pickingFile = false;
      export.setEnabled(true);
      toast(tr("无法打开系统文件选择器。", "The system file picker is unavailable."));
    }
  }

  @Override protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request != EXPORT) return;
    boolean retained = pickingFile && history != null;
    pickingFile = false;
    if (export != null) export.setEnabled(true);
    if (result != RESULT_OK) return;
    Uri uri = data == null ? null : data.getData();
    if (!retained || uri == null || !"content".equals(uri.getScheme())) {
      toast(tr("请重新选择时段并导出。", "Select the period and export again."));
      return;
    }
    export.setEnabled(false);
    exporting = true;
    TrendHistory snapshot = history;
    Context context = getApplicationContext();
    io.execute(() -> {
      String message;
      try (OutputStream stream = context.getContentResolver().openOutputStream(uri, "wt")) {
        if (stream == null) throw new IOException();
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
          snapshot.writeCsv(writer);
        }
        message = tr("已导出 " + snapshot.rows.size() + " 条记录", "Exported " + snapshot.rows.size() + " records");
      } catch (IOException | RuntimeException problem) {
        message = tr("导出未完成，请检查文件位置和可用空间。", "Export incomplete. Check the destination and available space.");
      }
      String feedback = message;
      runOnUiThread(() -> {
        exporting = false;
        if (!isDestroyed() && export != null) export.setEnabled(true);
        toast(feedback);
      });
    });
  }

  private String elapsed(long ms) {
    if (ms > 0 && ms < 1000) return ms + " ms";
    long seconds = ms / 1000;
    if (seconds < 60) return seconds + tr(" 秒", " s");
    if (seconds < 3600) return (seconds / 60) + tr(" 分 ", " m ") + seconds % 60 + tr(" 秒", " s");
    return seconds / 3600 + tr(" 小时 ", " h ") + seconds / 60 % 60 + tr(" 分", " m");
  }

  private void toast(String text) { Toast.makeText(getApplicationContext(), text, Toast.LENGTH_LONG).show(); }
  private String tr(String zh, String en) { return english ? en : zh; }
  private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

  private LinearLayout.LayoutParams spaced(int margin) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
    lp.topMargin = dp(margin);
    return lp;
  }

  private LinearLayout column() {
    LinearLayout view = new LinearLayout(this);
    view.setOrientation(LinearLayout.VERTICAL);
    return view;
  }

  private LinearLayout card() {
    LinearLayout box = column();
    CareSurface.card(box, theme, false);
    results.addView(box, spaced(12));
    return box;
  }

  private TextView label(LinearLayout parent, String text, int size, int color, boolean bold) {
    TextView label = new TextView(this);
    label.setText(text);
    label.setTextSize(size);
    label.setTextColor(simple && color == theme.muted ? theme.ink : color);
    label.setPadding(0, dp(5), 0, dp(2));
    label.setLineSpacing(dp(2), 1f);
    if (bold) label.setTypeface(theme.titleFace);
    if (Build.VERSION.SDK_INT >= 28 && bold && parent.getChildCount() == 0) label.setAccessibilityHeading(true);
    parent.addView(label);
    return label;
  }

  private Button button(String text, Runnable onClick) {
    Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
    button.setText(text);
    CareSurface.styleButton(button, theme, false);
    button.setOnClickListener(v -> onClick.run());
    return button;
  }

  private interface Choice { void choose(int index); }

  private SlidingSelection selector(String[] titles, int current, Choice onSelect) {
    SlidingSelection row = new SlidingSelection(this, theme.surface, simple ? 7 : Math.max(10, theme.radius - 4),
        ColorStateList.valueOf(theme.rule));
    android.graphics.drawable.GradientDrawable track = theme.shape(this, theme.soft, false);
    if (simple) track.setCornerRadius(dp(10));
    row.setBackground(track);
    row.setPadding(dp(3), dp(3), dp(3), dp(3));
    for (int i = 0; i < titles.length; i++) {
      final int index = i;
      Button option = button(titles[i], () -> {
        if (row.getChildAt(index).isSelected()) return;
        row.select(index);
        onSelect.choose(index);
      });
      option.setTextSize(14);
      option.setPadding(0, dp(4), 0, dp(4));
      option.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}},
          new int[]{theme.accent, theme.muted}));
      row.addOption(option);
    }
    row.select(current);
    return row;
  }
}
