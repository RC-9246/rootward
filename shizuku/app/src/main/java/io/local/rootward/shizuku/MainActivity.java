package io.local.rootward.shizuku;

import android.Manifest;
import io.github.rootleaf.ui.ThemeHome;
import static io.github.rootleaf.ui.ThemeHome.setTextIfChanged;
import io.github.rootleaf.ui.ThemePack;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.*;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements ThemePack.Host {
  private ThemePack theme;
  private ThemeHome themeHome;
  private int headerWidthDp = -1;
  private final java.util.Map<ThemePack, ThemeHome> headers = new java.util.HashMap<>();
  private ScrollView pageScroll;
  private ThemeHome.Readings homeReadings;
  private String recentThemeEvent = "";
  private boolean foreground, renderQueued;
  private LinearLayout homeBody;
  private LinearLayout[] sections;
  private TextView appTitle;
  private android.content.res.ColorStateList buttonFill, buttonText;
  private double homeLevel = Double.NaN, homeTemperature = Double.NaN;
  private String homeState = "", homeDetails = "";
  private int historyRequest;
  private final Runnable renderFrame = () -> {
    renderQueued = false;
    if (foreground) render();
  };

  private void queueRender() {
    if (!foreground || renderQueued) return;
    renderQueued = true;
    pageScroll.postOnAnimation(renderFrame);
  }
  private static final int EXPORT_SAMPLES = 9, EXPORT_CAPACITY = 10;
  private int ink, surface;
  private SharedPreferences prefs;
  private TextView state, metrics, limits, summary, phase, shizStatus, hardwareStatus;
  private Button watch, reminderSettings, shizAction, pauseDriver, resumeDriver;
  private Switch manual, cruise;
  private Button appointment, weekly, departure;
  private TextView appointmentDetail;
  private AlertDialog thresholdDialog;
  private ThemePack thresholdTheme;
  private ScrollView thresholdForm;
  private EditText[] thresholdFields;
  private Graph graph;
  private Archive archive;
  private long lastChartRefresh = -60000;
  private int chartUpper = -1, chartHeat = -1;
  private ShellLink shell;
  private final Handler h = new Handler(Looper.getMainLooper());
  private final ExecutorService files = Executors.newSingleThreadExecutor();
  private final Runnable refresh =
      new Runnable() {
        public void run() {
          render();
          h.postDelayed(this, 10000);
        }
      };

  private int px(int dp) {
    return (int) (getResources().getDisplayMetrics().density * dp + .5);
  }

  private LinearLayout box() {
    LinearLayout p = new LinearLayout(this);
    p.setOrientation(1);
    return p;
  }

  private TextView text(LinearLayout p, String s, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setPadding(0, px(4), 0, px(4));
    if (bold) t.setTypeface(theme.titleFace);
    p.addView(t);
    return t;
  }

  private LinearLayout card(LinearLayout root, String title, int color) {
    LinearLayout p = box();
    p.setPadding(px(16), px(12), px(16), px(12));
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(px(theme.radius));
    p.setBackground(d);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.bottomMargin = px(12);
    root.addView(p, lp);
    TextView heading = text(p, title, 18, ink, true);
    if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    return p;
  }

  private Button btn(LinearLayout p, String s, View.OnClickListener l) {
    Button b = new Button(this);
    b.setAllCaps(false);
    b.setBackgroundTintList(buttonFill);
    b.setTextColor(buttonText);
    b.setSingleLine(false);
    b.setMaxLines(Integer.MAX_VALUE);
    b.setText(s);
    b.setOnClickListener(l);
    p.addView(b);
    return b;
  }

  @Override
  public void onCreate(Bundle b) {
    super.onCreate(b);
    prefs = ObserverApp.prefs(this);
    archive = new Archive(this);
    Object retained = getLastNonConfigurationInstance();
    homeReadings = retained instanceof ThemeHome.Readings ? (ThemeHome.Readings) retained : new ThemeHome.Readings();
    buildInterface();
    shell =
        new ShellLink(
            this,
            (detail, action, enabled) -> {
              shizStatus.setText(detail);
              shizAction.setText(action);
              shizAction.setEnabled(enabled);
              renderHardware();
            });
    shell.open();
    render();
    String[] restoredThresholds = b == null ? null : b.getStringArray("thresholdDraft");
    if (restoredThresholds != null && restoredThresholds.length == 3) configure(restoredThresholds);
    if (b == null) handleTile(getIntent());
    if (b == null && "io.local.rootward.shizuku.OPEN_OUTLET".equals(getIntent().getAction()))
      OutletDialog.show(this, this::refreshWatch);
  }

  @Override public Object onRetainNonConfigurationInstance() { return homeReadings; }

  @Override public View onInterfaceThemeChanged() {
    // The picker lives in the header. Keep keyboard focus away from reordered sections.
    pageScroll.requestFocus();
    readTheme();
    pageScroll.setBackgroundColor(theme.page);
    appTitle.setTextColor(ink);
    appTitle.setTypeface(theme.titleFace);
    for (LinearLayout section : sections) {
      GradientDrawable background = (GradientDrawable) section.getBackground();
      background.setColor(surface);
      background.setCornerRadius(px(theme.radius));
      for (int i = 0; i < section.getChildCount(); i++) {
        View child = section.getChildAt(i);
        if (child instanceof Switch) continue; // Switches use the platform color state list.
        if (child instanceof Button) {
          ((Button) child).setTextColor(buttonText);
          child.setBackgroundTintList(buttonFill);
        } else if (child instanceof TextView) {
          TextView label = (TextView) child;
          label.setTextColor(ink);
          if (label.getTypeface() != null && label.getTypeface().isBold()) label.setTypeface(theme.titleFace);
        }
      }
    }
    LinearLayout.LayoutParams layout = (LinearLayout.LayoutParams) themeHome.getLayoutParams();
    int at = homeBody.indexOfChild(themeHome);
    homeBody.removeView(themeHome);
    themeHome = makeHome();
    homeBody.addView(themeHome, at, layout);
    orderSections();
    if (!pageScroll.isInTouchMode()) themeHome.requestFocus(View.FOCUS_FORWARD);
    // ScrollView can jump to a newly focused off-screen control during its next layout.
    ThemeHome selectedHeader = themeHome;
    pageScroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
      @Override public boolean onPreDraw() {
        pageScroll.getViewTreeObserver().removeOnPreDrawListener(this);
        if (themeHome == selectedHeader) pageScroll.scrollTo(0, 0);
        return true;
      }
    });
    themeHome.update(homeLevel, homeTemperature, homeState, homeDetails, recentThemeEvent);
    graph.invalidate();
    if (theme.design == ThemePack.Design.JOURNAL) {
      ThemeHome page = themeHome;
      files.execute(() -> {
        String event = archive.latestThemeEvent();
        runOnUiThread(() -> {
          if (isFinishing() || isDestroyed() || page != themeHome) return;
          recentThemeEvent = event;
          page.showJournalEvent(event);
        });
      });
    }
    // Let the changing title row settle while the data cards remain stationary.
    return themeHome.getChildAt(0);
  }

  private ThemeHome makeHome() {
    int width = getResources().getConfiguration().screenWidthDp;
    if (width != headerWidthDp) {
      headers.clear();
      headerWidthDp = width;
    }
    ThemeHome page = headers.get(theme);
    if (page == null) {
      page = new ThemeHome(this, theme, homeReadings, true, "电量与温度阈值", () -> configure(null),
          "养护记录", () -> CareEvents.show(this, Long.MAX_VALUE),
          () -> BatteryHealthActivity.open(this, shell.healthSnapshot()));
      headers.put(theme, page);
    }
    return page;
  }

  private void readTheme() {
    theme = ThemePack.load(this, true);
    ink = theme.ink;
    surface = theme.surface;
    buttonFill = android.content.res.ColorStateList.valueOf(theme.soft);
    buttonText = new android.content.res.ColorStateList(new int[][]{
        new int[]{-android.R.attr.state_enabled}, new int[]{}}, new int[]{theme.muted, theme.accent});
  }

  private void buildInterface() {
    ScrollView scroll = new ScrollView(this);
    pageScroll = scroll;
    scroll.setFocusableInTouchMode(true);
    scroll.setDescendantFocusability(ScrollView.FOCUS_BEFORE_DESCENDANTS);
    readTheme();
    scroll.setId(R.id.observer_scroll);
    scroll.setBackgroundColor(theme.page);
    LinearLayout root = box();
    homeBody = root;
    root.setPadding(px(16), px(12), px(16), px(8));
    scroll.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
      int width = right - left - scroll.getPaddingLeft() - scroll.getPaddingRight();
      int margin = Math.max(px(16), (width - px(680)) / 2);
      if (root.getPaddingLeft() != margin) root.setPadding(margin, px(12), margin, px(8));
    });
    scroll.addView(root);
    setContentView(scroll);
    DisplayLayout.protectContent(this, scroll);
    appTitle = text(root, "归根 · Shizuku", 27, ink, true);
    themeHome = makeHome();
    LinearLayout.LayoutParams homeLayout = new LinearLayout.LayoutParams(-1, -2);
    homeLayout.bottomMargin = px(12);
    root.addView(themeHome, homeLayout);
    LinearLayout hero = card(root, "供电详情", surface);
    state = text(hero, "", 17, ink, false);
    metrics = text(hero, "", 15, ink, false);
    btn(hero, "供电与散热诊断", v -> PowerCareDialog.open(this));
    LinearLayout control = card(root, "充电区间", surface);
    limits = text(control, "", 16, ink, true);
    phase = text(control, "", 15, ink, false);
    manual = new Switch(this);
    manual.setText("再次提醒我到达上限");
    manual.setMinHeight(px(48));
    control.addView(manual);
    manual.setOnClickListener(v -> toggleManual());
    appointment = btn(control, "预约单次补电", v -> BoostSetup.open(this, prefs, () -> {
      refreshWatch();
      render();
    }));
    appointmentDetail = text(control, "", 14, ink, false);
    weekly = btn(control, "每周补电计划", v -> WeeklySetup.open(this, prefs, () -> {
      refreshWatch();
      render();
    }));
    departure = btn(control, "按出发时间补电", v -> DepartureSetup.open(this, prefs, () -> {
      refreshWatch();
      render();
    }));
    watch = btn(control, "开始记录与提醒", v -> toggleWatch());
    reminderSettings = btn(control, "打开提醒通知设置", v -> openReminderSettings());
    btn(control, "设置电量与温度阈值", v -> configure(null));
    btn(control, "保存与切换养护方案", v -> CareProfiles.show(this, prefs, this::applyLimits));
    btn(control, "低温保护与闹钟补电", v -> ClimatePlan.show(this,this::refreshWatch));
    btn(control, "打开系统电池设置", v -> PowerCareDialog.settings(this, false));
    btn(control, "打开系统省电设置", v -> PowerCareDialog.settings(this, true));
    LinearLayout hw = card(root, "兼容设备充电开关", surface);
    hardwareStatus = text(hw, "", 15, ink, false);
    cruise = new Switch(this);
    cruise.setText("按阈值自动巡航");
    cruise.setMinHeight(px(48));
    hw.addView(cruise);
    cruise.setOnClickListener(v -> toggleCruise());
    pauseDriver = btn(hw, "手动暂停充电", v -> shell.setPaused(true));
    resumeDriver = btn(hw, "恢复系统自动充电", v -> shell.setPaused(false));
    btn(hw,"按系统版本查看原厂电池保护",v->OemDialog.show(this,shell));
    btn(hw, "查看系统原生限充", v -> NativeLimitsDialog.open(this, shell));
    LinearLayout sh = card(root, "Shizuku 驱动诊断", surface);
    shizStatus = text(sh, "", 15, ink, false);
    shizStatus.setTextIsSelectable(true);
    shizAction = btn(sh, "检查连接", v -> shell.act());
    btn(
        sh,
        "查看各应用耗电估算",
        v -> {
          AlertDialog dialog =
              new AlertDialog.Builder(this)
                  .setTitle("各应用耗电估算")
                  .setMessage("正在读取系统统计…")
                  .setPositiveButton("关闭", null)
                  .show();
          shell.appUsage(
              result -> {
                if (!isFinishing() && !isDestroyed() && dialog.isShowing())
                  dialog.setMessage(result);
              });
        });
    btn(
        sh,
        "打开 Shizuku 管理器",
        v -> {
          Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
          if (i == null) msg("未找到 Shizuku 管理器");
          else startActivity(i);
        });
    LinearLayout history = card(root, "本机记录", surface);
    summary = text(history, "", 15, ink, false);
    btn(history, "添加桌面小组件", v -> BatteryWidget.choose(this,
        new String[] {"电池养护", "电池端功率"}, CareWidget.class, PowerWidget.class));
    btn(history, "查看养护历史与接电记录", v -> historyReport());
    btn(history, "查看单段电池曲线", v -> SessionHistory.open(this));
    btn(history, "查看策略与执行记录", v -> CareEvents.show(this, Long.MAX_VALUE));
    btn(history, "验证本轮跨插拔巡航", v -> ObservedCycle.show(this));
    btn(history, "容量月报、夜间与配件诊断", v -> AnalysisTools.show(this,shell::nightUsage));
    btn(history, "用量与容量分析", v -> batteryAnalysis());
    text(history, "最近 1 小时电量 · 0–100%", 13, ink, false);
    graph = new Graph();
    history.addView(graph, new LinearLayout.LayoutParams(-1, px(75)));
    btn(history, "导出最近 30 天 CSV", v -> chooseExport(EXPORT_SAMPLES, "Rootward-battery.csv"));
    btn(history, "导出容量与换电记录 CSV", v -> chooseExport(EXPORT_CAPACITY, "Rootward-capacity.csv"));
    btn(history, "连接本机自动化应用", v -> automationSettings());
    btn(history, "充电插座 · Home Assistant / Shelly", v -> OutletDialog.show(this, this::refreshWatch));
    sections = new LinearLayout[]{hero, control, hw, sh, history};
    orderSections();
  }

  private void orderSections() {
    LinearLayout first = sections[0];
    switch (theme.design) {
      case SETTINGS: first = sections[1]; break;
      case JOURNAL: case STOCKS: first = sections[4]; break;
      case INSTRUMENT: first = sections[3]; break;
      default: break;
    }
    if (homeBody.getChildAt(homeBody.indexOfChild(themeHome) + 1) == first) return;
    // Reorder attached sections without detaching their controls or invalidating every display list.
    homeBody.bringChildToFront(first);
    for (LinearLayout section : sections) {
      if (section != first) homeBody.bringChildToFront(section);
    }
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    handleTile(intent);
  }

  private void handleTile(Intent intent) {
    if (CareWidget.OPEN.equals(intent.getAction())) {
      intent.setAction(null);
      pageScroll.scrollTo(0, 0);
      return;
    }
    if (BatteryWidget.ANALYSIS.equals(intent.getAction())) {
      intent.setAction(null);
      AnalysisTools.show(this, shell::nightUsage);
      return;
    }
    if (!CareTile.OPEN.equals(intent.getAction())) return;
    if (prefs.getBoolean("watch", false)) departure.performClick();
    else msg("开始记录后可设置补电计划");
  }

  @Override
  protected void onResume() {
    super.onResume();
    foreground = true;
    if (theme.design != ThemePack.selected(this)) onInterfaceThemeChanged();
    if (prefs.getBoolean("watch", false) && !WatchService.running) startWatch();
    IntentFilter changes = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    changes.addAction(WatchService.UPDATE);
    if (Build.VERSION.SDK_INT >= 33)
      registerReceiver(batteryChanged, changes, Context.RECEIVER_NOT_EXPORTED);
    else registerReceiver(batteryChanged, changes);
    h.post(refresh);
    if (shell != null) shell.refresh();
    prefs.registerOnSharedPreferenceChangeListener(driverUpdates);
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    if (thresholdDialog != null && thresholdDialog.isShowing()) {
      String[] values = new String[thresholdFields.length];
      for (int i = 0; i < values.length; i++) values[i] = thresholdFields[i].getText().toString();
      state.putStringArray("thresholdDraft", values);
    }
  }

  @Override
  protected void onPause() {
    foreground = false;
    pageScroll.removeCallbacks(renderFrame);
    renderQueued = false;
    prefs.unregisterOnSharedPreferenceChangeListener(driverUpdates);
    unregisterReceiver(batteryChanged);
    h.removeCallbacks(refresh);
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    if (thresholdDialog != null && thresholdDialog.isShowing()) thresholdDialog.dismiss();
    shell.close();
    files.execute(archive::close);
    files.shutdown();
    super.onDestroy();
  }

  private final SharedPreferences.OnSharedPreferenceChangeListener driverUpdates =
      (store, key) -> {
        if ("cruiseStatus".equals(key)
            || "cruiseOwned".equals(key)
            || "cruiseUncertain".equals(key)
            || "cruise".equals(key)
            || "watch".equals(key)
            || BoostPlan.START.equals(key) || "phase".equals(key)) queueRender();
      };

  private final BroadcastReceiver batteryChanged =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
          queueRender();
        }
      };

  private void render() {
    Reading r = Reading.now(this);
    int lo = prefs.getInt("low", 50), hi = prefs.getInt("high", 75), hot = prefs.getInt("heat", 40);
    if (r != null) {
      setTextIfChanged(state, r.source() + " · " + r.state() + " · " + r.temperature());
      String remaining = r.chargeUah > 0 ? Math.round(r.chargeUah / 1000d) + " mAh" : "—";
      setTextIfChanged(metrics,
          "电池端  "
              + (r.mv > 0 ? r.mv + " mV" : "—")
              + "  ·  "
              + r.currentText()
              + "  ·  "
              + r.power()
              + "\n预计至满充  "
              + (r.fullMs > 0
                  ? "约 " + Math.max(1, Math.round(r.fullMs / 60000d)) + " 分钟"
                  : "暂无系统估计")
              + "\n剩余电荷  "
              + remaining
              + "  ·  健康状态  "
              + r.healthLabel()
              + (r.cycles >= 0 ? "  ·  循环 " + r.cycles + " 次" : ""));
    } else {
      setTextIfChanged(state, "等待系统电池读数");
      setTextIfChanged(metrics, "");
    }
    boolean on = prefs.getBoolean("watch", false);
    int p = prefs.getInt("phase", 0);
    setTextIfChanged(watch, on ? "停止记录与提醒" : "开始记录与提醒");
    setTextIfChanged(limits, lo + "% 恢复提醒  ·  " + hi + "% 上限提醒  ·  " + hot + "°C 高温提醒");
    NotificationManager notifications = getSystemService(NotificationManager.class);
    boolean appNotifications = notifications.areNotificationsEnabled();
    NotificationChannel channel = Build.VERSION.SDK_INT >= 26
        ? notifications.getNotificationChannel(WatchService.ALERT) : null;
    boolean channelBlocked = Build.VERSION.SDK_INT >= 26 && channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE;
    String blocked = !appNotifications ? "应用通知已关闭。" : channelBlocked ? "电量与温度提醒渠道已关闭。" : "";
    reminderSettings.setVisibility(on && !blocked.isEmpty() ? View.VISIBLE : View.GONE);
    boolean hardware = prefs.getBoolean("cruise", false);
    boolean outlet = SmartOutlet.prefs(this).getBoolean("active", false);
    boolean sharing = !prefs.getString(AutomationSignal.RECIPIENT, "").isEmpty();
    setTextIfChanged(manual, hardware || outlet ? "手动继续充电一次"
        : sharing ? "手动放行本轮充电建议" : "再次提醒我到达上限");
    String controlHint;
    if (hardware) controlHint = "硬件状态见下方巡航读数，提前补电仍受温控约束。";
    else if (outlet) controlHint = "本轮建议用于智能插座联动，供电状态以插座回读为准。";
    else if (sharing) controlHint = "归根将本轮建议共享给指定应用，实际动作由接收方确认。";
    else controlHint = "开关可重新安排上限提醒，实际充电由系统决定。";
    BoostWindow.Stage planStage = BoostPlan.stage(prefs, System.currentTimeMillis(), p, r == null ? -1 : r.level);
    String waiting = planStage == BoostWindow.Stage.OPEN
        ? "预约窗口内按目标 " + BoostPlan.target(prefs) + "% 和温控处理。"
        : "已到上限，记录回落至 " + lo + "%。";
    setTextIfChanged(phase,
        (on
                ? (p == ChargePhase.WAIT
                    ? waiting
                    : p == ChargePhase.MANUAL
                        ? "本次已继续，达到 " + hi + "% 时再次提醒。"
                        : "正在等候到达 " + hi + "%。")
                : "记录已暂停。")
            + " 插拔不重置阶段。" + controlHint
            + (on && !WatchService.running ? " 正在等待记录服务启动。" : "")
            + (on && ClimatePlan.cold(prefs, r==null?Integer.MIN_VALUE:r.temp) ? " 低温保护生效，等待回温。" : "")
            + (on && r != null && r.healthHold(prefs) ? " 系统电池保护生效，自动补电暂停。" : "")
            + (on && !blocked.isEmpty() ? " " + blocked : ""));
    manual.setChecked(p == ChargePhase.MANUAL);
    manual.setEnabled(
        on
            && r != null
            && r.level > lo
            && r.level < hi
            && (p == ChargePhase.WAIT || p == ChargePhase.MANUAL));
    long at = BoostPlan.start(prefs);
    setTextIfChanged(weekly, WeeklyPlan.days(prefs) == 0 ? "每周补电计划" : "每周补电 · " + WeeklyPlan.describe(prefs));
    weekly.setEnabled(on);
    departure.setEnabled(on);
    setTextIfChanged(appointment, at == 0 ? "预约单次补电" : "取消本轮预约");
    appointment.setEnabled(at != 0 || BoostSetup.eligible(prefs, r));
    setTextIfChanged(appointmentDetail, at == 0 ? "等待下限时可预约今天或明天提前补电，仍遵守原上限与温控。"
        : "预约窗口　" + BoostPlan.window(prefs) + "，目标 " + BoostPlan.target(prefs) + "%。手动提前一轮会替换预约。");
    renderHardware();
    double pct = r == null || r.level < 0 ? Double.NaN : r.level;
    double temperature = r == null || r.temp == Integer.MIN_VALUE ? Double.NaN : r.temp / 10d;
    if (foreground) homeReadings.add(System.currentTimeMillis(), pct, temperature);
    String controller = !on ? "记录与提醒已停止" : hardware ? "已启用硬件巡航"
        : outlet ? "已启用插座联动" : sharing ? "对外报告充电建议" : "仅提醒，到 " + hi + "% 提醒拔线";
    homeLevel = pct;
    homeTemperature = temperature;
    homeState = controller;
    homeDetails = state.getText() + "\n" + limits.getText();
    themeHome.update(pct, temperature, homeState, homeDetails, recentThemeEvent);
    long now = SystemClock.elapsedRealtime();
    if (now - lastChartRefresh >= 60000 || hi != chartUpper || hot != chartHeat) {
      chartUpper = hi;
      chartHeat = hot;
      lastChartRefresh = now;
      int request = ++historyRequest;
      files.execute(() -> {
        String lastEvent = archive.latestThemeEvent();
        UsageWindow report = archive.window(1, hi, hot);
        ArrayList<PointF> points = archive.recentLevels();
        runOnUiThread(() -> {
          if (isDestroyed() || isFinishing() || request != historyRequest) return;
          recentThemeEvent = lastEvent;
          themeHome.showJournalEvent(lastEvent);
          setTextIfChanged(summary, "近 24 小时已记录 " + UsageWindow.duration(report.covered)
              + "，高电量与高温重叠 " + UsageWindow.duration(report.overlap));
          graph.show(points);
        });
      });
    }
  }

  private void renderHardware() {
    if (shell == null || cruise == null) return;
    boolean active = prefs.getBoolean("cruise", false);
    boolean watching = prefs.getBoolean("watch", false);
    int mode = shell.mode();
    boolean usable = shell.canWrite();
    cruise.setChecked(active);
    cruise.setEnabled(active || (usable && watching));
    pauseDriver.setEnabled(!active && usable && mode == ChargeBehaviour.AUTO);
    resumeDriver.setEnabled(!active && usable && mode == ChargeBehaviour.INHIBITED);
    String detail;
    if (active) {
      detail = prefs.getString("cruiseStatus", "巡航已开启，正在核对驱动。");
    } else {
      switch (mode) {
        case ChargeBehaviour.AUTO:
          detail = "上次驱动读数为系统自动充电模式。";
          break;
        case ChargeBehaviour.INHIBITED:
          detail = "上次驱动读数为停充模式。手动暂停后，需手动恢复系统自动充电。";
          break;
        case ChargeBehaviour.DENIED:
          detail = "ADB shell 无权读写本机标准停充接口。可使用电量提醒和系统电池设置。";
          break;
        case ChargeBehaviour.EXTERNAL:
          detail = "驱动处于其他充电模式，已保留当前策略。";
          break;
        case ChargeBehaviour.UNCONFIRMED:
          detail = "驱动状态无法确认，请刷新诊断。";
          break;
        default:
          detail = "点下方 Shizuku 诊断检查本机标准停充接口。未提供可写接口时，可使用提醒和系统电池设置。";
          break;
      }
      if ((mode == ChargeBehaviour.AUTO || mode == ChargeBehaviour.INHIBITED) && !watching)
        detail += " 开始记录后可启用自动巡航，当前没有上限提醒。";
      if (prefs.getBoolean("cruiseOwned", false) || prefs.getBoolean("cruiseUncertain", false))
        detail += " 上次巡航可能留有停充设置，请刷新驱动，必要时点「恢复系统自动充电」。";
    }
    setTextIfChanged(hardwareStatus, detail);
  }

  private void toggleCruise() {
    boolean active = prefs.getBoolean("cruise", false);
    cruise.setChecked(active);
    if (active) {
      prefs.edit().putBoolean("cruise", false).apply();
      refreshWatch();
      render();
      return;
    }
    if (!prefs.getBoolean("watch", false) || !shell.canWrite()) return;
    new AlertDialog.Builder(this)
        .setTitle("启用硬件自动巡航？")
        .setMessage(
            "归根会在达到电量或温度上限时请求驱动停充，回落至恢复下限且温度允许时恢复系统自动充电。插拔保留巡航阶段。系统温控及厂商上限仍然有效。若 Shizuku"
                + " 断开、归根被强制停止或卸载，停充可能仍然有效。请先关闭巡航并确认已恢复系统控制。")
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "启用巡航",
            (dialog, which) -> {
              if (!prefs.getBoolean("watch", false) || !shell.canWrite()) {
                msg("请先开启记录并刷新驱动读数");
                return;
              }
              prefs
                  .edit()
                  .putBoolean("cruise", true)
                  .putString("cruiseStatus", "正在核对驱动与当前阈值。")
                  .apply();
              refreshWatch();
              render();
            })
        .show();
  }

  private void refreshWatch() {
    if (!prefs.getBoolean("watch", false)) return;
    try {
      WatchNotices.start(this, new Intent(this, WatchService.class));
    } catch (RuntimeException e) {
      msg("系统未允许刷新记录服务");
    }
  }

  private void batteryAnalysis() {
    files.execute(
        () -> {
          BatteryAnalysis report = archive.analysis();
          Reading live = Reading.now(this);
          int lo = prefs.getInt("low", 50), hi = prefs.getInt("high", 75);
          String eta = "开启记录后可使用最新采样。";
          if (prefs.getBoolean("watch", false) && live != null) {
            int phase =
                ChargePhase.sample(prefs.getInt("phase", ChargePhase.FILL), live.level, lo, hi);
            boolean hot =
                HardwareCruise.hot(
                    prefs.getBoolean("thermal", false), live.temp, prefs.getInt("heat", 40)) || ClimatePlan.cold(prefs,live.temp) || live.healthHold(prefs);
            boolean planned = BoostPlan.permits(prefs, live.time, phase, live.level, live.temp, hot);
            boolean held =
                hot || live.temp == Integer.MIN_VALUE || (phase == ChargePhase.WAIT && !planned);
            eta = report.pace.describe(live.time, live.level, live.plug, live.status, lo, planned ? BoostPlan.target(prefs) : hi, held);
            if (planned && live.plug > 0) eta += " 预约窗口结束后将恢复原策略。";
          }
          String message = "按当前速率估算\n" + eta + "\n\n" + report.describe();
          runOnUiThread(
              () -> {
                if (isDestroyed() || isFinishing()) return;
                new AlertDialog.Builder(this)
                    .setTitle("用量与容量分析")
                    .setMessage(message)
                    .setPositiveButton("完成", null)
                    .setNeutralButton(
                        "计算依据",
                        (d, w) ->
                            new AlertDialog.Builder(this)
                                .setTitle("计算依据")
                                .setMessage(
                                    "到阈值时间取最近 30 分钟内同一电源、同一状态的连续变化。至少覆盖 5 分钟和 3"
                                        + " 个百分点，只外推观测跨度的三倍以内。实际充电可能因温度、使用和降速变化。\n\n"
                                        + "离电用量来自相邻电量样本的净变化。间隔超过 150 秒、同一间隔跳变超过 5"
                                        + " 个百分点或记录服务中断时跳过该段。设备可交互状态来自 Android；旧记录只计入全部离电。\n\n"
                                        + "容量来自 Android 剩余电荷计数（µAh）与电量百分比。每段接电最多取一段连续充电，限"
                                        + " 5%–95%，需跨越至少 20 个百分点、持续 5 分钟。估算用增加的 mAh"
                                        + " 除以电量占比；检查读数是否回退、是否随电量合理上升，并跳过疑似由整数电量直接换算的计数。\n\n"
                                        + "多段比较时，保留在各段中位数 ±15% 内的结果，至少 3 段且占候选的三分之二，才显示保留结果的中位数。")
                                .setPositiveButton("完成", null)
                                .show())
                    .show();
              });
        });
  }

  private void historyReport() {
    new AlertDialog.Builder(this).setTitle("选择记录范围")
        .setItems(new String[]{"近 24 小时", "近 7 天", "近 30 天"}, (dialog, index) -> {
          int days = new int[]{1, 7, 30}[index];
          int hi = prefs.getInt("high", 75), hot = prefs.getInt("heat", 40);
          files.execute(() -> {
            String message = archive.window(days, hi, hot).describe(days)
                + "\n\n按当前阈值统计。记录中断、电源类型变化或采样相隔超过 150 秒会分段，空白时段不计时。";
            runOnUiThread(() -> {
              if (!isDestroyed() && !isFinishing()) new AlertDialog.Builder(this)
                  .setTitle("养护历史").setMessage(message).setPositiveButton("完成", null)
                  .setNeutralButton("更改范围", (d, w) -> historyReport()).show();
            });
          });
        }).setNegativeButton("取消", null).show();
  }

  private void automationSettings() {
    LinearLayout panel = box();
    panel.setPadding(px(20), 0, px(20), 0);
    text(panel, "指定一个接收应用后，它可在记录期间读取当前电量、阈值和充电建议，用于联动自己的智能插座。最终开关状态由接收应用和插座确认。", 15, ink, false);
    TextView recipientLabel = text(panel, "接收应用的 Android 包名", 14, ink, false);
    EditText pkg = new EditText(this);
    DisplayLayout.labelInput(recipientLabel, pkg);
    pkg.setSingleLine(true);
    pkg.setHint("Android 包名，例如 net.dinglisch.android.taskerm");
    pkg.setText(prefs.getString(AutomationSignal.RECIPIENT, ""));
    panel.addView(pkg);
    AlertDialog dialog = new AlertDialog.Builder(this).setTitle("本机自动化")
        .setView(DisplayLayout.scrollForm(panel)).setPositiveButton("保存", null)
        .setNegativeButton("取消", null).setNeutralButton("关闭共享", (d, w) -> {
          AutomationSignal.select(this, prefs, "");
          msg("已关闭共享");
        }).create();
    dialog.show();
    dialog.getButton(-1).setOnClickListener(v -> {
      String dest = pkg.getText().toString().trim();
      if (dest.length() > 255 || !dest.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
          || dest.equals(getPackageName())) {
        pkg.setError("请输入接收应用的完整包名");
        return;
      }
      AutomationSignal.select(this, prefs, dest);
      refreshWatch();
      dialog.dismiss();
      msg("已保存，开启记录后向所选应用共享当前状态");
    });
  }

  private void toggleManual() {
    Reading r = Reading.now(this);
    if (r == null) return;
    int lo = prefs.getInt("low", 50), hi = prefs.getInt("high", 75);
    int p = ChargePhase.toggleManual(prefs.getInt("phase", 0), r.level, lo, hi);
    BoostPlan.clear(prefs.edit()).putInt("phase", p).apply();
    getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
    refreshWatch();
    render();
  }

  private void openReminderSettings() {
    NotificationManager manager = getSystemService(NotificationManager.class);
    if (Build.VERSION.SDK_INT >= 26) {
      if (manager.areNotificationsEnabled() && manager.getNotificationChannel(WatchService.ALERT) != null) {
        Intent channel = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
            .putExtra(Settings.EXTRA_CHANNEL_ID, WatchService.ALERT);
        if (openSettings(channel)) return;
      }
      if (openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
          .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))) return;
    }
    if (!openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:" + getPackageName())))) msg("请在系统设置中打开归根的通知设置");
  }

  private boolean openSettings(Intent intent) {
    try {
      startActivity(intent);
      return true;
    } catch (ActivityNotFoundException | SecurityException unavailable) {
      return false;
    }
  }

  private void toggleWatch() {
    if (prefs.getBoolean("watch", false)) {
      WeeklyPlan.disable(BoostPlan.clear(prefs.edit())).putBoolean("watch", false).putBoolean("cruise", false).apply();
      try {
        WatchNotices.start(this, new Intent(this, WatchService.class).setAction("stop"));
      } catch (RuntimeException e) {
        msg("系统未允许停止服务，请检查上次驱动读数");
      }
      render();
      return;
    }
    if (Build.VERSION.SDK_INT >= 33
        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
      requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 5);
      return;
    }
    startWatch();
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] perm, int[] result) {
    super.onRequestPermissionsResult(code, perm, result);
    if (code == 5 && result.length > 0) {
      startWatch();
      if (result[0] != PackageManager.PERMISSION_GRANTED) msg("已开始本地记录；系统通知关闭时无法弹出提醒");
    }
  }

  private void startWatch() {
    boolean previouslyEnabled = prefs.getBoolean("watch", false);
    prefs.edit().putBoolean("watch", true).apply();
    try {
      WatchNotices.start(this, new Intent(this, WatchService.class));
    } catch (RuntimeException e) {
      if (!previouslyEnabled) prefs.edit().putBoolean("watch", false).apply();
      msg(previouslyEnabled ? "系统暂时限制恢复记录，下次打开时会重试。" : "系统未允许启动持续记录");
    }
    render();
  }

  private void applyLimits(int lo, int hi, int hot) {
    SharedPreferences.Editor edit =
        prefs.edit().putInt("low", lo).putInt("high", hi).putInt("heat", hot);
    if (prefs.getInt("phase", ChargePhase.FILL) == ChargePhase.MANUAL
        && (lo != prefs.getInt("low", 50) || hi != prefs.getInt("high", 75))) {
      edit.putInt("phase", ChargePhase.WAIT);
      msg("已改用新电量区间，本次提前补电已结束");
    }
    if (lo != prefs.getInt("low", 50) || hi != prefs.getInt("high", 75)
        || hot != prefs.getInt("heat", 40)) {
      WeeklyPlan.disable(BoostPlan.clear(edit));
      getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
    }
    edit.apply();
    CareWidget.refresh(this);
    refreshWatch();
    render();
  }

  private void configure(String[] values) {
    if (thresholdDialog != null && thresholdDialog.isShowing()) return;
    if (thresholdDialog == null || thresholdTheme != theme) {
      LinearLayout panel = box();
      panel.setPadding(px(20), 0, px(20), 0);
      thresholdFields = new EditText[] { input(panel, "恢复提醒电量（%）", prefs.getInt("low", 50)),
          input(panel, "上限提醒电量（%）", prefs.getInt("high", 75)),
          input(panel, "高温提醒（°C）", prefs.getInt("heat", 40)) };
      thresholdForm = DisplayLayout.scrollForm(panel);
      thresholdDialog = new AlertDialog.Builder(this)
          .setTitle("电量与温度阈值").setView(thresholdForm)
          .setPositiveButton("保存", null).setNegativeButton("取消", null).create();
      thresholdTheme = theme;
    }
    if (values == null) values = new String[] {String.valueOf(prefs.getInt("low", 50)),
        String.valueOf(prefs.getInt("high", 75)), String.valueOf(prefs.getInt("heat", 40))};
    for (int i = 0; i < thresholdFields.length; i++) {
      EditText field = thresholdFields[i];
      if (field.getError() != null) field.setError(null);
      if (!values[i].contentEquals(field.getText())) field.setText(values[i]);
    }
    thresholdFields[0].requestFocus();
    thresholdForm.scrollTo(0, 0);
    thresholdDialog.show();
    thresholdDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      int lo = thresholdValue(thresholdFields[0], 0, 99);
      if (lo < 0) return;
      int hi = thresholdValue(thresholdFields[1], lo + 1, 100);
      if (hi < 0) return;
      int hot = thresholdValue(thresholdFields[2], 20, 65);
      if (hot < 0) return;
      thresholdDialog.dismiss();
      applyLimits(lo, hi, hot);
    });
  }

  private int thresholdValue(EditText input, int min, int max) {
    try {
      int value = Integer.parseInt(input.getText().toString());
      if (value >= min && value <= max) return value;
    } catch (NumberFormatException ignored) {
      // A partially entered value stays available for correction.
    }
    input.requestFocus();
    input.setError("请输入 " + min + "–" + max + " 范围内的整数");
    return -1;
  }

  private EditText input(LinearLayout p, String label, int n) {
    TextView fieldLabel = text(p, label, 14, ink, false);
    EditText e = new EditText(this);
    DisplayLayout.labelInput(fieldLabel, e);
    e.setSingleLine(true);
    e.setInputType(InputType.TYPE_CLASS_NUMBER);
    e.setText(String.valueOf(n));
    p.addView(e);
    return e;
  }

  private void msg(String m) {
    Toast.makeText(this, m, Toast.LENGTH_LONG).show();
  }

  private void chooseExport(int requestCode, String name) {
    Intent document = new Intent(Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("text/csv")
        .putExtra(Intent.EXTRA_TITLE, name);
    try {
      startActivityForResult(document, requestCode);
    } catch (ActivityNotFoundException unavailable) {
      msg("没有可用的文件选择器");
    }
  }

  @Override
  protected void onActivityResult(int code, int result, Intent d) {
    super.onActivityResult(code, result, d);
        if (code == io.local.rootward.shizuku.AnalysisTools.EXPORT_HISTORY) {
            if (result == RESULT_OK && d != null && d.getData() != null)
                io.local.rootward.shizuku.AnalysisTools.saveHistory(this, d.getData());
            return;
        }
    if ((code != EXPORT_SAMPLES && code != EXPORT_CAPACITY)
        || result != RESULT_OK || d == null || d.getData() == null) return;
    Uri uri = d.getData();
    files.execute(
        () -> {
          try (Archive store = new Archive(getApplicationContext());
              OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (code == EXPORT_CAPACITY) LongTerm.exportCsv(store.getReadableDatabase(), out);
            else store.exportCsv(out);
            runOnUiThread(() -> msg("已导出记录"));
          } catch (IOException | RuntimeException e) {
            runOnUiThread(() -> msg("无法写入文件"));
          }
        });
  }

  private final class Graph extends View {
    ArrayList<PointF> data = new ArrayList<>();
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    Graph() {
      super(MainActivity.this);
      setContentDescription("最近一小时暂无电量采样");
    }

    void show(ArrayList<PointF> points) {
      data = points;
      int first = -1, last = -1, low = 100, high = 0, count = 0;
      for (PointF point : points) {
        if (point == null) continue;
        int percent = Math.round(point.y * 100);
        if (count == 0) first = percent;
        last = percent;
        low = Math.min(low, percent);
        high = Math.max(high, percent);
        count++;
      }
      String description = "最近一小时暂无电量采样";
      if (count == 1) description = "最近一小时仅一次采样，电量 " + first + "%";
      if (count > 1) description = "最近一小时的已记录电量，首次 " + first + "%，最近 " + last
          + "%，最低 " + low + "%，最高 " + high + "%";
      setContentDescription(description);
      invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight() - 4;
      paint.setStrokeWidth(px(1));
      paint.setColor(theme.rule);
      for (int i = 0; i < 3; i++) c.drawLine(0, 2 + i * h / 2, w, 2 + i * h / 2, paint);
      paint.setColor(theme.accent);
      paint.setStrokeWidth(px(2));
      PointF last = null;
      for (PointF p : data) {
        if (p != null) {
          float y = 2 + (1 - p.y) * h;
          if (last != null) c.drawLine(last.x * w, 2 + (1 - last.y) * h, p.x * w, y, paint);
          else c.drawCircle(p.x * w, y, px(2), paint);
        }
        last = p;
      }
    }
  }
}
