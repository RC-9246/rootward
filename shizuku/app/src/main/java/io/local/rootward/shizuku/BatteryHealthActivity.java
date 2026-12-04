package io.local.rootward.shizuku;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import io.github.rootleaf.ui.ThemeHome;
import io.github.rootleaf.ui.ThemePack;
import io.github.rootleaf.ui.UiMotion;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only health details shared by the ACC and Shizuku applications. */
public final class BatteryHealthActivity extends Activity implements ThemePack.Host {
  private static final int MATCH = -1, WRAP = -2;
  private static final String UNKNOWN = "未上报";
  private final ExecutorService historyReader = Executors.newSingleThreadExecutor();
  private final BroadcastReceiver batteryChanges = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) {
      showReading(Reading.fromBatteryIntent(context, intent));
    }
  };
  private ThemePack theme;
  private LinearLayout root, content;
  private ScrollView scroll;
  private TextView title, method;
  private Section condition, gauge, estimate, months;
  private Button back, picker, toggleMethod, refresh;
  private int restoreY;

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

  @Override public void onCreate(Bundle saved) {
    super.onCreate(saved);
    root = column();
    LinearLayout bar = new LinearLayout(this);
    bar.setPadding(dp(12), 0, dp(12), 0);
    back = button("返回首页", v -> finish());
    picker = button("主题包", v -> ThemePack.choose(this));
    bar.addView(back);
    bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    bar.addView(picker);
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
    });
    scroll.addView(content);
    root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
    title = heading("电池健康详情", 26);
    content.addView(title);
    condition = new Section("系统健康状态");
    gauge = new Section("驱动容量与循环");
    estimate = new Section("近 30 天容量估算");
    months = new Section("容量月报与换电记录");
    toggleMethod = button("查看估算依据", v -> {
      boolean expand = method.getVisibility() != View.VISIBLE;
      UiMotion.disclose(method, expand);
      toggleMethod.setText(expand ? "收起估算依据" : "查看估算依据");
    });
    estimate.addView(toggleMethod);
    method = new TextView(this);
    method.setTextSize(14);
    method.setText("每次连续接电最多取一段，电量处于 5%–95%，持续至少 5 分钟并上升至少 20 个百分点。"
        + "用增加的电荷量除以上升的电量占比，剔除回退、不规则及疑似由整数电量换算的读数。"
        + "至少 3 段且至少三分之二的候选值在中位数 ±15% 内，才显示估算容量。");
    boolean expanded = saved != null && saved.getBoolean("method");
    method.setVisibility(expanded ? View.VISIBLE : View.GONE);
    if (expanded) toggleMethod.setText("收起估算依据");
    estimate.addView(method);
    refresh = button("刷新记录", v -> readHistory());
    months.addView(refresh);
    estimate.body.setText("正在读取本机充电记录…");
    months.body.setText("正在读取容量月报…");
    restoreY = saved == null ? 0 : saved.getInt("scroll");
    showGauge(getIntent().getBundleExtra("driver"));
    setContentView(root);
    DisplayLayout.protectContent(this, root);
    onInterfaceThemeChanged();
    if (saved == null) afterLayout(() -> UiMotion.enter(scroll, 1));
  }

  @Override protected void onStart() {
    super.onStart();
    if (ThemePack.load(this, true) != theme) onInterfaceThemeChanged();
    Intent current = registerReceiver(batteryChanges, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    showReading(Reading.fromBatteryIntent(this, current));
    readHistory();
  }

  @Override protected void onStop() {
    unregisterReceiver(batteryChanges);
    super.onStop();
  }

  @Override protected void onDestroy() {
    historyReader.shutdown();
    super.onDestroy();
  }

  @Override protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putInt("scroll", restoreY > 0 ? restoreY : scroll.getScrollY());
    state.putBoolean("method", method.getVisibility() == View.VISIBLE);
  }

  private void showReading(Reading r) {
    String health = r == null ? "未知" : r.healthLabel();
    ThemeHome.setTextIfChanged(condition.value, health.equals("未知") ? UNKNOWN : health);
    String details;
    if (r == null) details = "Android 当前未提供电池读数。";
    else {
      String remaining = r.chargeUah > 0 ? formatCharge(r.chargeUah) : UNKNOWN;
      String volts = r.mv > 0 ? String.format(Locale.CHINA, "%.3f V", r.mv / 1000d) : UNKNOWN;
      details = "Android 报告当前电池状况，容量变化可结合下方的充电记录查看。"
          + "\n当前电量　" + (r.level >= 0 ? r.level + "%" : UNKNOWN) + "　·　" + r.state()
          + "\n温度　" + r.temperature() + "　·　电压　" + volts
          + "\n剩余电荷　" + remaining + "\n系统循环次数　" + count(r.cycles);
    }
    ThemeHome.setTextIfChanged(condition.body, details);
  }

  private void showGauge(Bundle data) {
    boolean acc = getPackageName().equals("io.local.accpanel");
    if (data == null) {
      gauge.value.setText("暂无驱动读数");
      gauge.body.setText(acc ? "如已授权 ACC，可返回首页点「刷新」，再进入此页查看驱动读数。"
          : "如已授权 Shizuku，可在首页的「Shizuku 驱动诊断」读取驱动，再进入此页查看。");
      return;
    }
    int full = data.getInt("fullUah", -1), design = data.getInt("designUah", -1);
    gauge.value.setText(validCapacity(full) && validCapacity(design)
        ? String.format(Locale.CHINA, "满充容量占设计值 %.1f%%", 100d * full / design)
        : "容量比暂不可用");
    gauge.body.setText("满充容量　" + gaugeCharge(full)
        + "\n设计容量　" + gaugeCharge(design)
        + "\n驱动循环次数　" + count(data.getInt("cycles", -1))
        + "\n" + data.getString("source") + " 回读于 "
        + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(new Date(data.getLong("time")))
        + "\n容量比使用同一电池节点的两项读数，双电芯沿用驱动的上报口径。");
  }

  private static boolean validCapacity(int uah) { return uah >= 100_000 && uah <= 100_000_000; }
  private static String gaugeCharge(int uah) {
    if (uah <= 0) return UNKNOWN;
    return validCapacity(uah) ? formatCharge(uah) : "量程异常（" + uah + " µAh）";
  }
  private static String formatCharge(int uah) { return Math.round(uah / 1000d) + " mAh"; }
  private static String count(int cycles) { return cycles < 0 ? UNKNOWN : cycles + " 次"; }

  private void readHistory() {
    if (!refresh.isEnabled()) return;
    refresh.setEnabled(false);
    historyReader.execute(() -> {
      String recent, monthly;
      try (Archive archive = new Archive(getApplicationContext())) {
        BatteryAnalysis report = archive.analysis();
        recent = "当前电池有 " + report.samples + " 个样本，其中 " + report.counterSamples
            + " 个含有效电荷计数。\n" + report.capacityDescription();
        if (report.samples == 0) recent += getPackageName().equals("io.local.accpanel")
            ? "\n可在「巡航检查与养护工具」开启后台养护采样。"
            : "\n可在首页点「开始记录与提醒」积累样本。";
        monthly = LongTerm.report(archive.getReadableDatabase());
      } catch (android.database.SQLException error) {
        recent = monthly = "本机记录暂时无法读取，可点「刷新记录」重试。";
      }
      final String summary = recent, history = monthly;
      runOnUiThread(() -> {
        if (isFinishing() || isDestroyed()) return;
        ThemeHome.setTextIfChanged(estimate.body, summary);
        ThemeHome.setTextIfChanged(months.body, history);
        refresh.setEnabled(true);
        if (restoreY > 0) afterLayout(() -> {
          scroll.scrollTo(0, restoreY);
          restoreY = 0;
        });
      });
    });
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
    title.setTextColor(theme.ink);
    title.setTextSize(theme.titleSize);
    title.setTypeface(theme.titleFace);
    condition.style(true);
    gauge.style(false);
    estimate.style(false);
    months.style(false);
    method.setTextColor(theme.muted);
    picker.setContentDescription("主题包，当前" + theme.design.label);
    for (Button b : new Button[]{back, picker, toggleMethod, refresh}) {
      b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
          new int[]{theme.muted, theme.accent}));
      b.setBackground(new RippleDrawable(ColorStateList.valueOf(theme.rule),
          theme.shape(this, theme.soft, false), null));
    }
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
      setPadding(dp(16), dp(12), dp(16), dp(12));
      label = heading(text, 18);
      addView(label);
      value = new TextView(getContext());
      value.setTextSize(24);
      addView(value);
      body = new TextView(getContext());
      body.setTextSize(15);
      body.setLineSpacing(dp(2), 1f);
      body.setPadding(0, dp(4), 0, dp(5));
      addView(body);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
      lp.topMargin = dp(10);
      content.addView(this, lp);
    }

    void style(boolean primary) {
      setBackground(theme.shape(getContext(), primary ? theme.soft : theme.surface,
          theme.design == ThemePack.Design.INSTRUMENT));
      label.setTextColor(theme.ink);
      label.setTypeface(theme.titleFace);
      value.setVisibility(this == condition || this == gauge ? VISIBLE : GONE);
      value.setTextColor(theme.accent);
      value.setTypeface(theme.titleFace);
      body.setTextColor(theme.ink);
    }
  }
}
