package io.local.rootward.shizuku;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import io.github.rootleaf.ui.CareLanguage;
import io.github.rootleaf.ui.ThemeHome;
import io.github.rootleaf.ui.ThemePack;
import io.github.rootleaf.ui.PerformanceMode;
import io.github.rootleaf.ui.UiMotion;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only health details shared by the ACC and Shizuku applications. */
public final class BatteryHealthActivity extends Activity implements ThemePack.Host {
  private static final int MATCH = -1, WRAP = -2;
  private final ExecutorService historyReader = Executors.newSingleThreadExecutor();
  private final BroadcastReceiver batteryChanges = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) {
      showReading(Reading.fromBatteryIntent(context, intent));
    }
  };
  private ThemePack theme;
  private boolean english, acc;
  private LinearLayout root, bar, content, metrics;
  private boolean healthWarning;
  private BatteryAnalysis.Evidence latestEvidence;
  private ScrollView scroll;
  private TextView title, method, legend;
  private Section condition, gauge, estimate, months;
  private Button back, picker, toggleMethod, refresh;
  private Metric[] readings;
  private CapacityPlot plot;
  private int restoreY, columns;

  public static Bundle driver(String source, long time, int cycles, int fullUah, int designUah) {
    Bundle values = new Bundle();
    values.putString("source", source);
    values.putLong("time", time);
    values.putInt("cycles", cycles);
    values.putInt("fullUah", fullUah);
    values.putInt("designUah", designUah);
    return values;
  }

  public static void open(Activity home, Bundle driver) {
    home.startActivity(new Intent(home, BatteryHealthActivity.class).putExtra("driver", driver));
  }

  private String label(String chinese, String translation) {
    return english ? translation : chinese;
  }

  @Override public void onCreate(Bundle saved) {
    super.onCreate(saved);
    english = CareLanguage.english(this);
    acc = CareSurface.isAcc(this);
    root = column();
    bar = new LinearLayout(this);
    bar.setPadding(dp(16), dp(4), dp(16), dp(4));
    back = button(label("返回首页", "Home"), v -> goHome());
    picker = button(label("主题包", "Theme"), v -> ThemePack.choose(this));

    root.addView(bar);
    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setFocusableInTouchMode(true);
    scroll.setDescendantFocusability(ScrollView.FOCUS_BEFORE_DESCENDANTS);
    content = column();
    content.setPadding(dp(16), dp(8), dp(16), dp(24));
    scroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      int margin = Math.max(dp(16), (r - l - dp(680)) / 2);
      if (content.getPaddingLeft() != margin) content.setPadding(margin, dp(8), margin, dp(24));
      arrangeMetrics(r - l - 2 * margin - dp(32));
    });
    scroll.addView(content);
    root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
    title = heading(label("电池健康详情", "Battery health"), 26);
    setTitle(title.getText());
    content.addView(title);
    condition = new Section(label("系统健康状态", "Android battery status"));
    readings = new Metric[] {
        new Metric(label("温度", "Temperature")), new Metric(label("电压", "Voltage")),
        new Metric(label("电池净功率", "Net power")), new Metric(label("电池电流", "Current")),
        new Metric(label("剩余电荷", "Charge left")), new Metric(label("系统循环次数", "Cycle count"))
    };
    metrics = column();
    condition.addView(metrics);
    arrangeMetrics(getResources().getDisplayMetrics().widthPixels - dp(64));
    estimate = new Section(label("近 30 天容量估算", "Capacity · 30 days"));
    plot = new CapacityPlot();
    estimate.addView(plot, new LinearLayout.LayoutParams(MATCH, Math.max(dp(124), sp(80))));
    legend = paragraph(13);
    legend.setVisibility(View.GONE);
    estimate.addView(legend);
    toggleMethod = button("", v -> {
      boolean expand = method.getVisibility() != View.VISIBLE;
      if (expand) method.setText(evidenceDetails(latestEvidence) + methodText());
      UiMotion.disclose(method, expand);
      setMethodLabel(expand);
    });
    estimate.addView(toggleMethod);
    method = paragraph(14);

    boolean expanded = saved != null && saved.getBoolean("method");
    method.setVisibility(expanded ? View.VISIBLE : View.GONE);
    if (expanded) method.setText(methodText());
    setMethodLabel(expanded);
    estimate.addView(method);
    gauge = new Section(label("驱动容量与循环", "Driver capacity & cycles"));
    months = new Section(label("容量月报与换电记录", "Monthly history & replacements"));
    refresh = button(label("刷新记录", "Refresh history"), v -> readHistory());
    months.addView(refresh, 1);
    estimate.body.setText(label("正在读取本机充电记录…", "Loading charge history…"));
    months.body.setText(label("正在读取容量月报…", "Loading monthly history…"));
    restoreY = saved == null ? 0 : saved.getInt("scroll");
    showGauge(getIntent().getBundleExtra("driver"));
    setContentView(root);
    DisplayLayout.protectContent(this, root);
    onInterfaceThemeChanged();
    if (saved == null) afterLayout(() -> UiMotion.enter(scroll, 1));
  }

  private void goHome() {
    // A widget can open this activity before the launcher activity exists.
    if (isTaskRoot()) {
      Intent home = getPackageManager().getLaunchIntentForPackage(getPackageName());
      if (home != null) startActivity(home.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
          | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
    finish();
  }

  private void setMethodLabel(boolean expanded) {
    toggleMethod.setText(expanded ? label("收起估算依据", "Hide evidence")
        : label("查看估算依据", "How we estimate"));
  }

  @Override protected void onStart() {
    super.onStart();
    if (ThemePack.load(this, true) != theme) onInterfaceThemeChanged();
    Intent current = registerReceiver(batteryChanges, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    if (english != CareLanguage.english(this)) {
      recreate();
      return;
    }
    showReading(Reading.fromBatteryIntent(this, current));
    readHistory();
  }

  @Override protected void onStop() {
    unregisterReceiver(batteryChanges);
    super.onStop();
  }

  @Override protected void onDestroy() {
    historyReader.shutdownNow();
    super.onDestroy();
  }

  @Override protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putInt("scroll", restoreY > 0 ? restoreY : scroll.getScrollY());
    state.putBoolean("method", method.getVisibility() == View.VISIBLE);
  }

  private String missing() { return label("未上报", "Unavailable"); }

  private void showReading(Reading r) {
    condition.showValue(r == null || r.health == BatteryManager.BATTERY_HEALTH_UNKNOWN
        ? missing() : r.healthLabel(english));
    boolean warn = r == null || r.health != BatteryManager.BATTERY_HEALTH_GOOD;
    if (warn != healthWarning) {
      healthWarning = warn;
      CareSurface.warning(condition.value, theme, warn);
      if (!warn) condition.value.setTextColor(theme.accent);
    }
    metrics.setVisibility(r == null ? View.GONE : View.VISIBLE);
    if (r == null) {
      condition.body.setText(label("Android 当前未提供电池读数。", "Android has no current battery reading."));
      return;
    }
    String level = r.level >= 0 ? r.level + "%" : missing();
    ThemeHome.setTextIfChanged(condition.body, label("当前电量　", "Battery level  ") + level + "  ·  " + r.state(english)
        + "  ·  " + r.source(english));
    readings[0].set(r.temperature());
    readings[1].set(r.mv > 0 ? String.format(Locale.ROOT, "%.3f V", r.mv / 1000d) : "—");
    readings[2].set(r.power());
    readings[3].set(r.currentText());
    readings[4].set(r.chargeUah > 0 ? formatCharge(r.chargeUah) : "—");
    readings[5].set(r.cycles >= 0 ? Integer.toString(r.cycles) : "—");
  }

  private void arrangeMetrics(int width) {
    int next = Math.max(1, Math.min(3, width / (8 * sp(14))));
    if (next == columns) return;
    for (int i = 0; i < metrics.getChildCount(); i++)
      ((LinearLayout) metrics.getChildAt(i)).removeAllViews();
    metrics.removeAllViews();
    columns = next;
    for (int i = 0; i < readings.length; i += columns) {
      LinearLayout row = new LinearLayout(this);
      row.setBaselineAligned(false);
      for (int j = i; j < Math.min(i + columns, readings.length); j++)
        row.addView(readings[j], new LinearLayout.LayoutParams(0, WRAP, 1));
      metrics.addView(row);
    }
  }

  private void showGauge(Bundle data) {
    if (data == null) {
      gauge.showValue(label("暂无驱动读数", "No driver snapshot"));
      gauge.body.setText(acc
          ? label("如已授权 ACC，可返回首页点「刷新」，再进入此页查看驱动读数。",
              "If ACC has root access, refresh on the home screen and reopen this page.")
          : label("如已授权 Shizuku，可在首页的「Shizuku 驱动诊断」读取驱动，再进入此页查看。",
              "If Shizuku is authorized, read the driver in Shizuku diagnostics and reopen this page."));
      return;
    }
    int full = data.getInt("fullUah", -1), design = data.getInt("designUah", -1);
    int cycles = data.getInt("cycles", -1);
    gauge.showValue(validCapacity(full) && validCapacity(design)
        ? String.format(Locale.ROOT, label("满充容量占设计值 %.1f%%", "%.1f%% of design capacity"),
            100d * full / design)
        : label("容量比暂不可用", "Ratio unavailable"));
    DateFormat format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM,
        english ? Locale.ENGLISH : Locale.SIMPLIFIED_CHINESE);
    String date = data.getLong("time") > 0 ? format.format(new Date(data.getLong("time"))) : missing();
    long readAt = data.getLong("time", 0);
    long age = System.currentTimeMillis() - readAt;
    boolean old = readAt <= 0 || age < 0 || age > 15 * 60000L;
    gauge.body.setText((old ? label("上次快照，时间异常或超过 15 分钟。请刷新驱动。\n",
        "Snapshot is older than 15 min or its time is invalid. Refresh the driver.\n") : "")
        + label("满充容量　", "Full charge  ") + gaugeCharge(full)
        + label("\n设计容量　", "\nDesign capacity  ") + gaugeCharge(design)
        + label("\n驱动循环次数　", "\nDriver cycles  ")
        + (cycles < 0 ? missing() : cycles + label(" 次", ""))
        + "\n" + data.getString("source", "") + label(" 回读于 ", " · read ") + date
        + label("\n两项容量来自同一电池节点，双电芯沿用驱动的上报口径。",
            "\nBoth values come from one battery node. Dual-cell reporting varies by driver."));
  }

  private static boolean validCapacity(int uah) { return uah >= 100_000 && uah <= 100_000_000; }
  private String gaugeCharge(int uah) {
    if (uah <= 0) return missing();
    return validCapacity(uah) ? formatCharge(uah)
        : label("量程异常（", "Out of range (") + uah + " µAh" + label("）", ")");
  }
  private static String formatCharge(int uah) { return Math.round(uah / 1000d) + " mAh"; }

  private void readHistory() {
    if (!refresh.isEnabled()) return;
    refresh.setEnabled(false);
    historyReader.execute(() -> {
      BatteryAnalysis.Evidence data = null;
      String monthly;
      try (Archive archive = new Archive(getApplicationContext())) {
        data = archive.analysis().evidence();
        monthly = LongTerm.report(archive.getReadableDatabase(), english);
      } catch (android.database.SQLException | IllegalStateException error) {
        monthly = label("本机记录暂时无法读取，可点「刷新记录」重试。",
            "History unavailable. Tap Refresh history to try again.");
      }
      final BatteryAnalysis.Evidence result = data;
      final String history = monthly;
      runOnUiThread(() -> {
        if (isFinishing() || isDestroyed()) return;
        showEvidence(result);
        ThemeHome.setTextIfChanged(months.body, history);
        refresh.setEnabled(true);
        if (restoreY > 0) afterLayout(() -> {
          scroll.scrollTo(0, restoreY);
          restoreY = 0;
        });
      });
    });
  }

  private void showEvidence(BatteryAnalysis.Evidence data) {
    plot.bind(data);
    legend.setVisibility(plot.getVisibility());
    latestEvidence = data;
    if (method.getVisibility() == View.VISIBLE) method.setText(evidenceDetails(data) + methodText());
    if (data == null) {
      estimate.showValue(label("记录读取失败", "History unavailable"));
      estimate.body.setText(label("请点下方「刷新记录」重试。", "Tap Refresh history below to retry."));
    } else if (data.samples == 0) {
      estimate.showValue(label("等待采样", "Waiting for samples"));
      estimate.body.setText(acc ? label("可在「巡航检查与养护工具」开启后台养护采样。",
          "Open care tools and enable background sampling.")
          : label("可在首页点「开始记录与提醒」积累样本。", "Start recording and reminders on the home screen."));
    } else if (data.counters == 0) {
      estimate.showValue(label("缺少电荷计数", "No charge counter"));
      estimate.body.setText(label("当前电池有 " + data.samples + " 个样本，均缺少有效电荷计数。可在上方核对剩余电荷。",
          "None of the " + data.samples + " samples contain a usable charge counter. Check Charge left above."));
    } else if (!data.available()) {
      boolean tooFew = data.runs.size() < 3;
      estimate.showValue(tooFew ? label("还需 " + (3 - data.runs.size()) + " 段合格充电",
          "Qualifying segments · " + data.runs.size() + " of 3")
          : label("各段差异较大", "Readings vary widely"));
      String next = label("\n保持日常充电习惯，连续记录电量上升至少 20 个百分点的充电段。",
          "\nKeep recording normal charges that gain at least 20 percentage points.");
      if (tooFew && data.copiedRuns > 0) {
        next = label("\n有 " + data.copiedRuns + " 个片段的电荷计数疑似由整数电量换算，已排除。可核对下方驱动读数。",
            "\nExcluded " + data.copiedRuns + " segments that mirror rounded battery levels."
                + " Check the driver readings below.");
      }
      estimate.body.setText(data.describe(english) + next);
    } else {
      estimate.showValue("≈ " + Math.round(data.estimate) + " mAh");
      String bounds = Math.round(data.minimum) + "–" + Math.round(data.maximum) + " mAh";
      estimate.body.setText(data.interval(english) + "\n" + data.retained + "/" + data.runs.size()
          + label(" 段一致　·　纳入范围 ", " matching · retained range ") + bounds);
      SimpleDateFormat date = new SimpleDateFormat("MM-dd", Locale.ROOT);
      boolean band = data.hasInterval() && data.low < data.high;
      legend.setText(date.format(new Date(data.first)) + " – " + date.format(new Date(data.last))
          + label("　按采样顺序 · 实心为纳入，空心为剔除，横线为估值。",
              "  In recording order · solid kept, hollow excluded. Line shows the estimate.")
          + (band ? label("底色标出 95% 区间。", " Shading marks the 95% interval.") : ""));
    }
  }

  private String methodText() {
    return label(
        "取当前电池近 30 天的记录。每段须处于 5%–95%，持续充电至少 5 分钟，至少 6 次采样、5 次电量上升且总计上升至少 20 个百分点。"
        + "回退或中断会分段，每段连续接电只取电量跨度最大的合格片段。\n\n"
        + "用增加的电荷量除以上升的电量占比，剔除关系不规则及疑似由整数电量换算的读数。至少 3 段且至少三分之二在中位数 ±15% 内，才显示这些一致片段的中位数。\n\n"
        + "95% 置信区间用剔除离群值前的合格片段估计总体中位数。两次明确离电之间只取一次，至少需要 6 次。"
        + "按二项分布确定区间两端的排序位置，假设各次独立且条件相近。区间仅反映抽样波动，无法涵盖计量偏差。双电芯沿用系统口径，供同机趋势参考。",
        "Only the current battery’s last 30 days count. Each segment must stay within 5–95%, charge for at least 5 minutes and gain 20 percentage points or more across at least 6 readings and 5 rises. "
        + "Gaps or reversals split the data. Only the widest qualifying span per continuous connection counts.\n\n"
        + "Charge gained is divided by the fraction of battery level gained. Irregular counters and copies of rounded levels are excluded. At least 3 segments and two thirds of candidates must be within 15% of the median. The estimate is the median of that group.\n\n"
        + "The 95% confidence interval targets the median before outlier filtering. It uses binomial ranks and at least 6 qualifying charges, counting one between recorded disconnections. "
        + "It assumes independent, comparable charges and covers sampling uncertainty only. Meter bias and dual-cell reporting can affect the estimate.");
  }

  private String evidenceDetails(BatteryAnalysis.Evidence data) {
    if (data == null || data.samples == 0) return "";
    StringBuilder text = new StringBuilder();
    text.append(english ? data.counters + " of " + data.samples + " samples with charge readings."
        : "当前电池有 " + data.samples + " 个样本，其中 " + data.counters + " 个含有效电荷计数。");
    if (data.unstableRuns > 0) text.append(label("\n电荷计数异常，排除 " + data.unstableRuns + " 段。",
        "\nExcluded " + data.unstableRuns + " segments with unstable charge counters."));
    if (!data.available()) return text.append("\n\n").toString();
    text.append(label("\n" + data.segments + " 段接电，" + data.runs.size()
        + " 段通过质量筛查，" + (data.runs.size() - data.retained) + " 段因分歧被剔除。",
        "\n" + data.runs.size() + " of " + data.segments + " powered segments qualified. "
            + (data.runs.size() - data.retained) + " excluded as outliers."));
    text.append(label("\n一致片段上升 " + data.minSpan + "–" + data.maxSpan
        + " 个百分点。区间计算可用 " + data.separate + " 次独立接电。",
        "\nMatching segments gained " + data.minSpan + "–" + data.maxSpan
            + " percentage points. " + data.separate + " separate charges for the interval."));
    text.append(label("\n\n最近的合格片段", "\n\nRecent qualifying segments"));
    SimpleDateFormat date = new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT);
    for (int i = data.runs.size() - 1; i >= Math.max(0, data.runs.size() - 6); i--) {
      BatteryAnalysis.Estimate run = data.runs.get(i);
      text.append("\n").append(date.format(new Date(run.end))).append(" · ")
          .append(Math.round(run.mah)).append(" mAh · +").append(run.span)
          .append(label(" 个百分点 · ", " pp · "))
          .append(data.agrees(run) ? label("纳入", "Kept") : label("剔除", "Excluded"));
    }
    return text.append("\n\n").toString();
  }

  private void afterLayout(Runnable action) {
    scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
      @Override public boolean onPreDraw() {
        scroll.getViewTreeObserver().removeOnPreDrawListener(this);
        action.run();
        return true;
      }
    });
  }

  @Override public View onInterfaceThemeChanged() {
    theme = ThemePack.load(this, true);
    root.setBackgroundColor(theme.page);
    CareSurface.title(title, theme);
    CareSurface.bar(bar, theme, back, null, picker);
    condition.style(true);
    if (healthWarning) CareSurface.warning(condition.value, theme, true);
    gauge.style(false);
    estimate.style(false);
    months.style(false);
    method.setTextColor(theme.ink);
    legend.setTextColor(PerformanceMode.enabled(this) ? theme.ink : theme.muted);
    for (Metric metric : readings) metric.style();
    plot.invalidate();
    picker.setContentDescription(label("主题包，当前", "Theme, currently ")
        + CareLanguage.themeName(this, theme.design));
    CareSurface.styleButton(toggleMethod, theme, false);
    CareSurface.styleButton(refresh, theme, false);
    CareSurface.icon(refresh, theme, CareSurface.REFRESH);
    if (Build.VERSION.SDK_INT < 30) {
      boolean day = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
          != Configuration.UI_MODE_NIGHT_YES;
      getWindow().setStatusBarColor(theme.page);
      View decor = getWindow().getDecorView();
      int bars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
      if (Build.VERSION.SDK_INT >= 26) {
        bars |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().setNavigationBarColor(theme.page);
      }
      int flags = decor.getSystemUiVisibility();
      decor.setSystemUiVisibility(day ? flags | bars : flags & ~bars);
    }
    return scroll;
  }

  private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
  private int sp(int size) {
    return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size,
        getResources().getDisplayMetrics()));
  }

  private LinearLayout column() {
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    return layout;
  }

  private TextView heading(String text, int size) {
    TextView v = new TextView(this);
    v.setText(text);
    v.setTextSize(size);
    if (Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true);
    return v;
  }

  private TextView paragraph(int size) {
    TextView v = new TextView(this);
    v.setTextSize(size);
    v.setLineSpacing(dp(2), 1f);
    v.setPadding(0, dp(5), 0, dp(8));
    return v;
  }

  private Button button(String text, View.OnClickListener click) {
    Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
    b.setText(text);
    b.setAllCaps(false);
    b.setSingleLine(false);
    b.setMinHeight(dp(48));
    b.setPadding(dp(12), dp(6), dp(12), dp(6));
    b.setOnClickListener(click);
    return b;
  }

  private final class Section extends LinearLayout {
    final TextView label, value, body;
    Section(String text) {
      super(BatteryHealthActivity.this);
      setOrientation(VERTICAL);
      setPadding(dp(16), dp(14), dp(16), dp(14));
      label = heading(text, 18);
      addView(label);
      value = new TextView(getContext());
      value.setTextSize(26);
      value.setFontFeatureSettings("tnum");
      value.setVisibility(GONE);
      addView(value);
      body = paragraph(15);
      addView(body);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
      lp.topMargin = dp(12);
      content.addView(this, lp);
    }

    void showValue(String text) {
      value.setVisibility(VISIBLE);
      ThemeHome.setTextIfChanged(value, text);
    }

    void style(boolean primary) {
      CareSurface.card(this, theme, primary);
      CareSurface.section(label, theme, primary ? CareSurface.HEART : this == gauge
          ? CareSurface.DRIVER : this == estimate ? CareSurface.CAPACITY : CareSurface.CALENDAR);
      value.setTextColor(theme.accent);
      value.setTypeface(theme.titleFace);
      body.setTextColor(theme.ink);
    }
  }

  private final class Metric extends LinearLayout {
    final TextView name, value;

    Metric(String text) {
      super(BatteryHealthActivity.this);
      setOrientation(VERTICAL);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
      setPadding(0, dp(4), dp(4), dp(4));
      name = new TextView(getContext());
      name.setTextSize(13);
      name.setText(text);
      value = new TextView(getContext());
      value.setTextSize(16);
      name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
      value.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
      addView(name);
      addView(value);
    }

    void set(String text) {
      ThemeHome.setTextIfChanged(value, text);
      String description = name.getText() + " " + (text.equals("—") ? missing() : text);
      if (!description.equals(getContentDescription())) setContentDescription(description);
    }

    void style() {
      name.setTextColor(theme.ink);
      value.setTextColor(theme.ink);
      value.setTypeface(theme.titleFace);
    }
  }

  /** One dot per qualifying segment. The x-axis is ordinal, so gaps never imply continuity. */
  private final class CapacityPlot extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private BatteryAnalysis.Evidence evidence;
    private double lower, upper;
    private String minText, maxText;

    CapacityPlot() {
      super(BatteryHealthActivity.this);
      setVisibility(GONE);
      paint.setTextSize(sp(12));
    }

    void bind(BatteryAnalysis.Evidence data) {
      evidence = data;
      if (data == null || !data.available()) {
        setVisibility(GONE);
        return;
      }
      lower = upper = data.estimate;
      for (BatteryAnalysis.Estimate run : data.runs) {
        lower = Math.min(lower, run.mah);
        upper = Math.max(upper, run.mah);
      }
      if (lower != upper) {
        lower = Math.floor(lower);
        upper = Math.ceil(upper);
      }
      minText = Long.toString(Math.round(lower));
      maxText = Long.toString(Math.round(upper));
      setContentDescription(label("合格片段容量分布，", "Qualifying capacity readings, ")
          + minText + "–" + maxText + " mAh. " + data.retained + "/" + data.runs.size()
          + label(" 段纳入。", " retained."));
      setVisibility(VISIBLE);
      invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      if (evidence == null || !evidence.available()) return;
      float left = Math.max(paint.measureText(minText), paint.measureText(maxText)) + dp(12);
      float right = getWidth() - dp(6);
      float top = paint.getTextSize(), bottom = getHeight() - top;
      if (right <= left || bottom <= top) return;
      paint.setStyle(Paint.Style.FILL);
      if (evidence.hasInterval() && evidence.low < evidence.high) {
        paint.setColor(theme.soft);
        canvas.drawRect(left, y(evidence.high, top, bottom), right,
            y(evidence.low, top, bottom), paint);
      }
      paint.setColor(theme.muted);
      float offset = -(paint.ascent() + paint.descent()) / 2;
      if (minText.equals(maxText)) {
        canvas.drawText(minText, 0, (top + bottom) / 2 + offset, paint);
      } else {
        canvas.drawText(maxText, 0, top + offset, paint);
        canvas.drawText(minText, 0, bottom + offset, paint);
        paint.setColor(theme.rule);
        paint.setStrokeWidth(dp(1));
        canvas.drawLine(left, top, right, top, paint);
        canvas.drawLine(left, bottom, right, bottom, paint);
      }
      float medianY = y(evidence.estimate, top, bottom);
      paint.setColor(theme.muted);
      paint.setStrokeWidth(dp(1));
      canvas.drawLine(left, medianY, right, medianY, paint);
      float step = (right - left) / (evidence.runs.size() - 1);
      float radius = Math.max(dp(2), Math.min(dp(4), step * .4f));
      for (int i = 0; i < evidence.runs.size(); i++) {
        BatteryAnalysis.Estimate run = evidence.runs.get(i);
        boolean kept = evidence.agrees(run);
        paint.setStyle(kept ? Paint.Style.FILL : Paint.Style.STROKE);
        paint.setColor(kept ? theme.accent : theme.muted);
        paint.setStrokeWidth(dp(2));
        canvas.drawCircle(left + step * i, y(run.mah, top, bottom), radius, paint);
      }
    }

    private float y(double value, float top, float bottom) {
      if (minText.equals(maxText)) return (top + bottom) / 2;
      return bottom - (float) ((value - lower) / (upper - lower)) * (bottom - top);
    }
  }
}
