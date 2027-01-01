package io.local.rootward.shizuku;

import io.github.rootleaf.ui.PerformanceMode;
import android.Manifest;
import io.github.rootleaf.ui.CareLanguage;
import io.github.rootleaf.ui.GlassDock;
import io.github.rootleaf.ui.DockPage;
import android.view.Gravity;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import io.github.rootleaf.ui.UiMotion;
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

public final class MainActivity extends Activity implements io.github.rootleaf.ui.ThemePack.Launcher, ThemePack.Host, HistoryBackup.Listener {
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
  private TextView appTitle, access;
  private GlassDock navigation;
  private FrameLayout stack;
  private final ScrollView[] pages = new ScrollView[4];
  private final LinearLayout[] pageBodies = new LinearLayout[4];
  private final TextView[] titles = new TextView[4];
  private TextView attention;
  private boolean powerSave;
  private int bottomSpace;
  private boolean hasFirstFrame;
  private final Runnable revealSecondary = () -> {
    if (isFinishing() || isDestroyed()) return;
    hasFirstFrame = true;
    if (this.selectedPage == 3) queueRender();
  };
  private int selectedPage;
  private boolean english;
  private String t(String zh, String en) { return english ? en : zh; }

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
    p.setPadding(px(16), px(14), px(16), px(14));
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(px(PerformanceMode.enabled(this)?12:theme.radius));
    p.setBackground(d);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.bottomMargin = px(12);
    root.addView(p, lp);
    TextView heading = text(p, title, 18, ink, true);
    if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    return p;
  }

  private Button btn(LinearLayout p, String s, View.OnClickListener l) {
    Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
    b.setAllCaps(false);
    b.setMinHeight(px(48));
    b.setTextSize(15);
    b.setGravity(Gravity.CENTER);
    b.setPadding(px(12),px(9),px(12),px(9));
    b.setMinWidth(0);
    b.setStateListAnimator(null);
    styleAction(b);

    b.setSingleLine(false);
    b.setMaxLines(Integer.MAX_VALUE);
    b.setText(s);
    b.setOnClickListener(l);
    LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1,-2);
    row.topMargin = px(6);
    p.addView(b,row);
    return b;
  }

  private void styleAction(Button b) {
    boolean danger = b==pauseDriver || b==resumeDriver;
    boolean primary = b==watch;
    boolean dark = Color.red(theme.page) < 128;
    int foregroundColor = danger ? (dark ? 0xffffb9b0 : 0xff8d2519) : theme.accent;
    int fill = danger ? (dark ? 0xff432421 : 0xffffe8e4) : theme.soft;
    if (primary) {
      fill=theme.accent;
      foregroundColor=dark ? 0xff122019 : Color.WHITE;
    }

    GradientDrawable shape=theme.shape(this,fill,false);
    shape.setCornerRadius(px(PerformanceMode.enabled(this)?9:16));
    b.setBackground(new RippleDrawable(ColorStateList.valueOf((foregroundColor & 0xffffff)|0x32000000),shape,null));
    b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},new int[]{theme.muted,foregroundColor}));
  }

  private void confirmDriver(boolean pause) {
    if (shell==null || !shell.canWrite() || prefs.getBoolean("cruise", false)) return;
    new AlertDialog.Builder(this)
        .setTitle(pause ? t("确认暂停充电？","Pause charging?") : t("交还系统控制？","Return control to Android?"))
        .setMessage(pause
          ? t("仅向已识别的开关发送请求。停充可能持续到手动恢复，请保留 Shizuku 授权并核对驱动回读。",
              "A pause can remain in effect until you undo it. Keep Shizuku available and check the driver readback.")
          : t("重新核对保护条件后，请求交还系统。能否开始充电取决于设备和原厂保护。",
              "Rootward will check protection again. Android and the manufacturer decide if charging resumes."))
        .setNegativeButton(t("取消","Cancel"),null)
        .setPositiveButton(pause ? t("确认暂停","Pause") : t("交还系统","Hand back"),(d,w)->{
          if (shell==null || !shell.canWrite() || prefs.getBoolean("cruise",false)
              || shell.mode()!=(pause ? ChargeBehaviour.AUTO : ChargeBehaviour.INHIBITED)) {
            msg(t("连接或状态已改变，请重新检查。","Connection or driver state changed. Check again."));
            return;
          }
          shell.setPaused(pause);
        }).show();
  }

  @Override
  public void onCreate(Bundle b) {
    super.onCreate(b);
    english = CareLanguage.english(this);
    selectedPage = b == null ? 0 : Math.max(0, Math.min(pages.length-1, b.getInt("homePage", 0)));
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
    // Coalesce the initial sticky battery broadcast and resume; the first draw still has live values.
    render();
    stack.postOnAnimation(revealSecondary);
    if (b != null) {
      int[] scrolls=b.getIntArray("scrolls");
      if (scrolls!=null && scrolls.length==pages.length)
        for (int i=0;i<pages.length;i++) restoreScroll(pages[i],scrolls[i]);
    }
    String[] restoredThresholds = b == null ? null : b.getStringArray("thresholdDraft");
    if (restoredThresholds != null && restoredThresholds.length == 3) configure(restoredThresholds);
    if (b == null) {
      String action=getIntent().getAction();
      handleTile(getIntent());
      if (action==null || Intent.ACTION_MAIN.equals(action)) PerformanceMode.offer(this);
    }
    if (b == null && "io.local.rootward.shizuku.OPEN_OUTLET".equals(getIntent().getAction()))
      OutletDialog.show(this, this::refreshWatch);
  }

  private void restoreScroll(ScrollView page, int at) {
    if (at <= 0) return;
    page.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
      @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
        if (b <= t) return;
        v.removeOnLayoutChangeListener(this);
        page.scrollTo(0,at);
      }
    });
  }

  @Override public Object onRetainNonConfigurationInstance() { return homeReadings; }

  @Override public View onInterfaceThemeChanged() {
    // The picker lives in the header. Keep keyboard focus away from reordered sections.
    pageScroll.requestFocus();
    readTheme();
    stack.setBackgroundColor(theme.page);
    for (TextView title:titles) {title.setTextColor(ink);title.setTypeface(theme.titleFace);}
    navigation.setTheme(theme);
    for (LinearLayout section : sections) {
      GradientDrawable background = (GradientDrawable) section.getBackground();
      background.setColor(surface);
      background.setCornerRadius(px(PerformanceMode.enabled(this)?12:theme.radius));
      for (int i = 0; i < section.getChildCount(); i++) {
        View child = section.getChildAt(i);
        if (child instanceof Switch) { ((Switch)child).setTextColor(ink); continue; }
        if (child instanceof Button) {
          styleAction((Button) child);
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
    if (theme.design == ThemePack.Design.CHARGE_OVERVIEW) queueRender();
    graph.invalidate();
    if (theme.design == ThemePack.Design.JOURNAL) {
      ThemeHome page = themeHome;
      files.execute(() -> {
        String event = latestEvent();
        runOnUiThread(() -> {
          if (isFinishing() || isDestroyed() || page != themeHome) return;
          recentThemeEvent = event;
          page.showJournalEvent(event);
        });
      });
    }
    // Let the changing title row settle while the data cards remain stationary.
    queueRender();
    return selectedPage==0 ? themeHome.getChildAt(0) : titles[selectedPage];
  }

  private ThemeHome makeHome() {
    int width = getResources().getConfiguration().screenWidthDp;
    if (width != headerWidthDp) {
      headers.clear();
      headerWidthDp = width;
    }
    ThemeHome page = headers.get(theme);
    if (page == null) {
      page = new ThemeHome(this, theme, homeReadings, true, t("电量与温度阈值", "Set limits"), () -> configure(null),
          t("养护记录", "Care events"), () -> CareEvents.show(this, Long.MAX_VALUE),
          () -> BatteryHealthActivity.open(this, shell.healthSnapshot()));
      page.setPlanner(this::openPlanner);
      headers.put(theme, page);
    }
    return page;
  }

  private void readTheme() {
    theme = ThemePack.load(this, true);
    ink = theme.ink;
    surface = theme.surface;
  }

  private void buildInterface() {
    readTheme();
    stack = new FrameLayout(this);
    stack.setMotionEventSplittingEnabled(false);
    stack.setBackgroundColor(theme.page);
    setContentView(stack);
    DisplayLayout.protectContent(this, stack);
    String[] headings = english ? new String[]{"Rootward · Shizuku","Charging plans","Connected devices","Battery history"}
        : new String[]{"归根 · Shizuku","充电计划","设备与权限","充电记录"};
    for(int i=0;i<pages.length;i++){
      ScrollView scroll=pages[i]=new DockPage(this);
      scroll.setFocusableInTouchMode(true);
      scroll.setDescendantFocusability(ScrollView.FOCUS_BEFORE_DESCENDANTS);
      scroll.setVerticalScrollBarEnabled(false);
      scroll.setClipToPadding(PerformanceMode.enabled(this));
      scroll.setPadding(0,0,0,px(92));
      scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
      LinearLayout body=pageBodies[i]=box();
      body.setPadding(px(16),px(10),px(16),px(8));
      scroll.addOnLayoutChangeListener((v,left,top,right,bottom,ol,ot,or,ob)->{
        int margin=Math.max(px(14), (right-left-px(690))/2);
        if(body.getPaddingLeft()!=margin) body.setPadding(margin,px(10),margin,px(8));
      });
      scroll.addView(body);
      TextView title=titles[i]=text(body,headings[i],i==0?18:29,ink,true);
      title.setLetterSpacing(-.02f);
      title.setPadding(px(4),px(8),0,px(i==0?2:14));
      if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
      scroll.setVisibility(i==selectedPage?View.VISIBLE:View.GONE);
      stack.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    }
    pageScroll=pages[0];
    pageScroll.setId(R.id.observer_scroll);
    appTitle=titles[0];
    LinearLayout root=homeBody=pageBodies[0];
    themeHome = makeHome();
    LinearLayout.LayoutParams homeLayout = new LinearLayout.LayoutParams(-1, -2);
    homeLayout.bottomMargin = px(12);
    root.addView(themeHome, homeLayout);
    attention = text(root, "", 15, ink, true);
    attention.setVisibility(View.GONE);
    attention.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    LinearLayout.LayoutParams warning = new LinearLayout.LayoutParams(-1,-2);
    warning.bottomMargin=px(12);
    attention.setLayoutParams(warning);
    LinearLayout hero = card(root, t("供电详情", "Live readings"), surface);
    state = text(hero, "", 17, ink, true);
    metrics = text(hero, "", 15, ink, false);
    access = text(hero, "", 14, ink, false);
    watch = btn(hero, t("开始记录与提醒", "Start recording and alerts"), v -> toggleWatch());
    reminderSettings = btn(hero, t("打开提醒通知设置", "Notification settings"), v -> openReminderSettings());
    btn(hero, t("供电与散热诊断", "Power and thermal checks"), v -> PowerCareDialog.open(this));
    styleAction(watch);
    LinearLayout control = card(pageBodies[1], t("充电区间", "Charge cycle"), surface);
    limits = text(control, "", 16, ink, true);
    phase = text(control, "", 15, ink, false);
    manual = new Switch(this);
    manual.setText(t("再次提醒我到达上限", "Remind me at the upper limit again"));
    manual.setMinHeight(px(48));
    manual.setTextColor(ink);
    control.addView(manual);
    manual.setOnClickListener(v -> toggleManual());
    appointment = btn(control, t("预约单次补电", "Schedule one top-up"), v -> BoostSetup.open(this, prefs, () -> {
      refreshWatch();
      render();
    }));
    appointmentDetail = text(control, "", 14, ink, false);
    weekly = btn(control, t("每周补电计划", "Weekly top-ups"), v -> WeeklySetup.open(this, prefs, () -> {
      refreshWatch();
      render();
    }));
    departure = btn(control, t("按出发时间补电", "Top up before departure"), v -> DepartureSetup.open(this, prefs, () -> {
      refreshWatch();
      render();
    }));
    btn(control, t("设置电量与温度阈值", "Battery and temperature limits"), v -> configure(null));
    btn(control, t("保存与切换养护方案", "Save or switch profiles"), v -> CareProfiles.show(this, prefs, this::applyLimits));
    btn(control, t("低温保护与闹钟补电", "Temperature and alarms"), v -> ClimatePlan.show(this,this::refreshWatch));
    btn(control, t("打开系统电池设置", "System battery settings"), v -> PowerCareDialog.settings(this, false));
    btn(control, t("打开系统省电设置", "Battery saver settings"), v -> PowerCareDialog.settings(this, true));
    LinearLayout hw = card(pageBodies[2], t("兼容设备充电开关", "Hardware control"), surface);
    hardwareStatus = text(hw, "", 15, ink, false);
    cruise = new Switch(this);
    cruise.setText(t("按阈值自动巡航", "Automatically apply limits"));
    cruise.setMinHeight(px(48));
    cruise.setTextColor(ink);
    hw.addView(cruise);
    cruise.setOnClickListener(v -> toggleCruise());
    pauseDriver = btn(hw, t("手动暂停充电", "Pause charging"), v -> confirmDriver(true));
    resumeDriver = btn(hw, t("恢复系统自动充电", "Return control to Android"), v -> confirmDriver(false));
    styleAction(pauseDriver);
    styleAction(resumeDriver);
    btn(hw,t("按系统版本查看原厂电池保护", "Manufacturer protection"),v->OemDialog.show(this,shell));
    btn(hw, t("查看系统原生限充", "System charge limits"), v -> NativeLimitsDialog.open(this, shell));
    LinearLayout sh = card(pageBodies[2], t("Shizuku 驱动诊断", "Shizuku diagnostics"), surface);
    shizStatus = text(sh, "", 15, ink, false);
    shizStatus.setTextIsSelectable(true);
    shizAction = btn(sh, t("检查连接", "Check connection"), v -> shell.act());
    btn(
        sh,
        t("查看各应用耗电估算", "Battery use by app"),
        v -> {
          AlertDialog dialog =
              new AlertDialog.Builder(this)
                  .setTitle(t("各应用耗电估算", "Battery use by app"))
                  .setMessage(t("正在读取系统统计…", "Reading system statistics…"))
                  .setPositiveButton(t("关闭", "Close"), null)
                  .show();
          shell.appUsage(
              result -> {
                if (!isFinishing() && !isDestroyed() && dialog.isShowing())
                  dialog.setMessage(result);
              });
        });
    btn(
        sh,
        t("打开 Shizuku 管理器", "Open Shizuku Manager"),
        v -> {
          Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
          if (i == null) msg(t("未找到 Shizuku 管理器", "Shizuku Manager is unavailable."));
          else startActivity(i);
        });
    LinearLayout history = card(pageBodies[3], t("本机记录", "Local history"), surface);
    summary = text(history, "", 15, ink, false);
    btn(history, t("历史备份与恢复", "Back up or restore history"), v -> HistoryBackup.show(this));
    btn(history, t("查看趋势图", "Browse trends"), v -> CareTrendsActivity.open(this));
    btn(history, t("添加桌面小组件", "Add a home screen widget"), v -> BatteryWidget.choose(this,
        new String[] {t("电池养护", "Battery care"), t("电池端功率", "Battery power")}, CareWidget.class, PowerWidget.class));
    btn(history, t("查看养护历史与接电记录", "Charging and care history"), v -> historyReport());
    btn(history, t("查看单段电池曲线", "Inspect a session"), v -> SessionHistory.open(this));
    btn(history, t("查看策略与执行记录", "Policy and control events"), v -> CareEvents.show(this, Long.MAX_VALUE));
    btn(history, t("验证本轮跨插拔巡航", "Check the current reconnect cycle"), v -> ObservedCycle.show(this));
    btn(history, t("容量月报、夜间与配件诊断", "Monthly reports, standby and accessories"), v -> AnalysisTools.show(this,shell::nightUsage));
    btn(history, t("用量与容量分析", "Usage and capacity analysis"), v -> batteryAnalysis());
    text(history, t("最近 1 小时电量 · 0–100%", "Last hour · Level, 0–100%"), 13, ink, false);
    graph = new Graph();
    history.addView(graph, new LinearLayout.LayoutParams(-1, px(75)));
    btn(history, t("导出最近 30 天 CSV", "Export 30 days of samples"), v -> chooseExport(EXPORT_SAMPLES, "Rootward-battery.csv"));
    btn(history, t("导出容量与换电记录 CSV", "Export capacity and replacement history"), v -> chooseExport(EXPORT_CAPACITY, "Rootward-capacity.csv"));
    btn(hw, t("连接本机自动化应用", "Local automation"), v -> automationSettings());
    btn(hw, t("充电插座 · Home Assistant / Shelly", "Outlet · Home Assistant / Shelly"), v -> OutletDialog.show(this, this::refreshWatch));
    sections = new LinearLayout[]{hero, control, hw, sh, history};
    buildNavigation();
  }

  private String latestEvent() {
    String event;
    try { event=archive.latestThemeEvent(); }
    catch (RuntimeException storage) {return t("暂时无法读取记录","History unavailable");}
    return english && "尚无养护事件".equals(event) ? "No care events yet" : event;
  }

  private void openPlanner() {
    Reading r = Reading.now(this);
    int low = prefs.getInt("low", 50), high = prefs.getInt("high", 75), heat = prefs.getInt("heat", 40);
    boolean managed = prefs.getBoolean("watch", false) && (prefs.getBoolean("cruise", false)
        || SmartOutlet.prefs(this).getBoolean("active", false));
    boolean paused = !ChargeSafety.check(prefs, r).allowed() || !ClimatePlan.compatible(prefs, heat)
        || prefs.getBoolean("cruiseUncertain", false) || shell.mode() == ChargeBehaviour.INHIBITED
        || managed && ChargeSafety.phase(prefs, r) == ChargePhase.WAIT;
    CarePlannerActivity.open(this, low, high, heat * 10, paused);
  }

  private void buildNavigation() {
    String[] labels=english?new String[]{"Today","Plans","Devices","History"}:new String[]{"概览","计划","设备","记录"};
    navigation=new GlassDock(this,theme,labels,
        new int[]{GlassDock.HOME,GlassDock.PLAN,GlassDock.DEVICE,GlassDock.HISTORY},
        (parent,button,index,id)->selectPage(index,true));
    FrameLayout.LayoutParams bounds=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    boolean solid=PerformanceMode.enabled(this);
    if (!solid) bounds.setMargins(px(12),0,px(12),px(10));
    stack.addView(navigation,bounds);
    stack.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
      if (solid) return;
      int margin=Math.max(px(12),(r-l-v.getPaddingLeft()-v.getPaddingRight()-px(510))/2);
      if(bounds.leftMargin!=margin){
        bounds.setMargins(margin,0,margin,px(10));
        navigation.setLayoutParams(bounds);
      }
    });
    navigation.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
      int reserve=b-t+px(solid ? 8 : 22);
      if(reserve==bottomSpace || reserve<=px(22))return;
      bottomSpace=reserve;
      for(ScrollView page:pages) {
        page.setPadding(0,0,0,solid ? px(8) : reserve);
        if (solid) {
          FrameLayout.LayoutParams fitted=(FrameLayout.LayoutParams)page.getLayoutParams();
          fitted.bottomMargin=b-t;
          page.setLayoutParams(fitted);
        }
      }
    });
    navigation.select(selectedPage,false);
  }

  private void selectPage(int next, boolean animate) {
    if (next < 0 || next >= pages.length) return;
    int previous=selectedPage;
    if(next==previous){
      if (animate && UiMotion.enabled(navigation)) pages[next].smoothScrollTo(0,0);
      else pages[next].scrollTo(0,0);
      navigation.select(next,animate);
      return;
    }
    // Only the committed page participates in focus, accessibility and hit testing.
    ScrollView outgoing=pages[previous], incoming=pages[next];
    outgoing.animate().cancel();
    outgoing.cancelPendingInputEvents();
    outgoing.clearFocus();
    // Reuse measured pages. INVISIBLE keeps the layout but excludes drawing, input and accessibility.
    outgoing.setTranslationX(0f);
    outgoing.setVisibility(View.INVISIBLE);
    selectedPage=next;
    incoming.setVisibility(View.VISIBLE);
    navigation.select(next,animate);
    if(animate)UiMotion.enter(incoming,next>previous?1:-1);
    if(next==3 || next==2)queueRender();
  }

  @Override public void onConfigurationChanged(android.content.res.Configuration config) {
    super.onConfigurationChanged(config);
    if(config.screenWidthDp!=headerWidthDp && stack!=null) onInterfaceThemeChanged();
  }

  @Override public void onHistoryRestored(){
    lastChartRefresh=-60000;
    queueRender();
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
      selectPage(0, false);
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
    else msg(t("开始记录后可设置补电计划", "Start recording before scheduling a top-up."));
  }

  @Override
  protected void onResume() {
    super.onResume();
    foreground = true;
    if (theme.design != ThemePack.selected(this)) onInterfaceThemeChanged();
    if (prefs.getBoolean("watch", false) && !WatchService.running) startWatch();
    IntentFilter changes = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    changes.addAction(WatchService.UPDATE);
    changes.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
    checkPowerSave();
    if (Build.VERSION.SDK_INT >= 33)
      registerReceiver(batteryChanged, changes, Context.RECEIVER_NOT_EXPORTED);
    else registerReceiver(batteryChanged, changes);
    if (hasFirstFrame) queueRender();
    h.postDelayed(refresh,10000);
    if (shell != null) shell.refresh();
    prefs.registerOnSharedPreferenceChangeListener(driverUpdates);
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putInt("homePage", selectedPage);
    int[] positions=new int[pages.length];
    for(int i=0;i<pages.length;i++) positions[i]=pages[i].getScrollY();
    state.putIntArray("scrolls",positions);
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
    stack.removeCallbacks(revealSecondary);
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

  private void checkPowerSave() {
    try {
      PowerManager manager=getSystemService(PowerManager.class);
      powerSave=manager!=null && manager.isPowerSaveMode();
    } catch(RuntimeException unavailable){powerSave=false;}
  }

  private final BroadcastReceiver batteryChanged =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
          if (PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(intent.getAction())) checkPowerSave();
          queueRender();
        }
      };

  private void render() {
    Reading r = Reading.now(this);
    int lo = prefs.getInt("low", 50), hi = prefs.getInt("high", 75), hot = prefs.getInt("heat", 40);
    ResumeGuard guard = ChargeSafety.check(prefs, r);
    boolean compatible = ClimatePlan.compatible(prefs, hot);
    if (r != null) {
      setTextIfChanged(state, r.source(english) + " · " + r.state(english) + " · " + r.temperature());
      String remaining = r.chargeUah > 0 ? Math.round(r.chargeUah / 1000d) + " mAh" : "—";
      String eta = r.fullMs > 0 ? "≈ " + Math.max(1, Math.round(r.fullMs / 60000d)) + t(" 分钟", " min") : "—";
      setTextIfChanged(metrics, t("电池端净功率  ", "Net battery power  ") + r.power()
          + "   ·   " + (r.mv > 0 ? r.mv + " mV" : "—") + "   ·   " + r.currentText()
          + "\n" + t("剩余电荷  ", "Remaining charge  ") + remaining
          + "   ·   " + t("至满充  ", "Until full  ") + eta
          + "\n" + t("系统健康状态  ", "Android health  ") + r.healthLabel(english)
          + (r.cycles >= 0 ? t("   ·   循环 ", "   ·   Cycles ") + r.cycles : ""));
    } else {
      setTextIfChanged(state, t("等待系统电池读数", "Waiting for Android battery data"));
      setTextIfChanged(metrics, "");
    }
    boolean on = prefs.getBoolean("watch", false);
    int p = prefs.getInt("phase", 0);
    setTextIfChanged(watch, on ? t("停止记录与提醒", "Stop recording and alerts") : t("开始记录与提醒", "Start recording and alerts"));
    setTextIfChanged(limits, english ? "Low " + lo + "%   ·   High " + hi + "%   ·   Heat " + hot + " °C"
        : lo + "% 恢复提醒  ·  " + hi + "% 上限提醒  ·  " + hot + "°C 高温提醒");
    NotificationManager notifications = getSystemService(NotificationManager.class);
    boolean appNotifications=false;
    NotificationChannel channel=null;
    try {
      appNotifications=notifications!=null && notifications.areNotificationsEnabled();
      if(appNotifications && Build.VERSION.SDK_INT>=26)channel=notifications.getNotificationChannel(WatchService.ALERT);
    } catch(RuntimeException service) { appNotifications=false; }
    boolean channelBlocked = Build.VERSION.SDK_INT >= 26 && channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE;
    String blocked = !appNotifications ? t("应用通知已关闭。", "App notifications are off.")
        : channelBlocked ? t("电量与温度提醒渠道已关闭。", "Battery alerts are muted.") : "";
    reminderSettings.setVisibility(on && !blocked.isEmpty() ? View.VISIBLE : View.GONE);
    boolean hardware = prefs.getBoolean("cruise", false);
    boolean outlet = SmartOutlet.prefs(this).getBoolean("active", false);
    boolean sharing = !prefs.getString(AutomationSignal.RECIPIENT, "").isEmpty();
    setTextIfChanged(manual, hardware || outlet ? t("手动继续充电一次", "Request a one-time top-up")
        : sharing ? t("手动放行本轮充电建议", "Allow a top-up for this cycle") : t("再次提醒我到达上限", "Remind me at the upper limit again"));
    String controlHint;
    boolean unconfirmed = prefs.getBoolean("cruiseUncertain", false)
        || !hardware && prefs.getBoolean("cruiseOwned", false);
    if (unconfirmed) controlHint = t("上次停充可能仍有效，请到设备页核对驱动状态。",
        "An earlier pause may still apply. Check the driver in Devices.");
    else if (hardware) controlHint = t("已配置硬件巡航，实际状态见设备页。", "Hardware control configured. Check Devices for readback.");
    else if (outlet) controlHint = t("插座联动已配置，供电以插座回读为准。", "Outlet linked. Check its reported power state.");
    else if (sharing) controlHint = t("仅向指定应用报告建议，执行结果由接收方确认。", "Sharing advice with the selected app. It controls the outcome.");
    else controlHint = t("普通模式只记录和提醒，充电由系统管理。", "Monitoring and reminders only. Android manages charging.");
    int observedLevel = r == null ? -1 : r.level;
    BoostWindow.Stage planStage = BoostPlan.stage(prefs, System.currentTimeMillis(), p, observedLevel);
    boolean allowedPlan = planStage == BoostWindow.Stage.OPEN && ClimatePlan.validAlarm(this, prefs)
        && r != null && BoostPlan.permits(prefs, System.currentTimeMillis(), p, r.level, r.temp, !guard.allowed());
    String protection = !compatible ? ClimatePlan.temperatureRange(this, hot) : guard.message(english);
    String rule;
    if (!protection.isEmpty()) rule = protection;
    else if (!on) rule = t("记录已暂停。", "Recording is off.");
    else if (!WatchService.running) rule = t("正在等待记录服务启动。", "Waiting for the recorder to start.");
    else if (hardware && prefs.getBoolean("cruiseUncertain", false))
      rule = t("硬件停充状态待核对，请在设备页刷新。", "Charge control is unconfirmed. Refresh in Devices.");
    else if (allowedPlan) rule = t("当前预约目标 ", "Scheduled target ") + BoostPlan.target(prefs) + "%";
    else if (p == ChargePhase.MANUAL) rule = t("本次提前补电目标 ", "One-time target ") + hi + "%";
    else if (p == ChargePhase.WAIT)
      rule = t("已到上限，等待回落至 " + lo + "%。插拔不会重置。", "Waiting for " + lo + "%. Reconnecting keeps this phase.");
    else rule = t("降到 " + lo + "% 提醒接电，达到 " + hi + "% 提醒拔线。",
        "Lower limit " + lo + "% · Upper limit " + hi + "%");
    if (on && (hardware || outlet) && p == ChargePhase.FILL && protection.isEmpty()
        && WatchService.running && !allowedPlan && !unconfirmed)
      rule = t("养护区间 ", "Charge range ") + lo + "%–" + hi + "%";
    setTextIfChanged(phase, rule + "\n" + controlHint + (p == ChargePhase.WAIT ? "" :
        t(" 插拔不重置阶段。", " The cycle persists across reconnects.")));
    setTextIfChanged(access, controlHint);
    String notice=protection;
    if (notice.isEmpty() && observedLevel>=0 && observedLevel<=15 && r.plug==0)
      notice=t("电量较低，请在保护条件允许时接入电源。","Low battery. Connect power when protection permits.");
    if (on && !blocked.isEmpty()) notice+=(notice.isEmpty()?"":"\n")+blocked;
    if (on && !WatchService.running) notice+=(notice.isEmpty()?"":"\n")+t("记录服务尚未运行，请检查后台限制。","Recorder inactive. Check background restrictions.");
    if(on && powerSave && notice.isEmpty())
      notice=t("系统处于省电模式，后台提醒可能延迟。","Battery Saver is on. Background reminders may be delayed.");
    if (unconfirmed) notice=notice.isEmpty()?controlHint:notice+"\n"+controlHint;
    if (!notice.isEmpty()) {
      boolean dark=Color.red(theme.page)<128;
      if (!notice.contentEquals(attention.getText()) || attention.getTag()!=theme) {
        attention.setText(notice);
        attention.setTag(theme);
        attention.setTextColor(dark ? 0xffffddac : 0xff733009);
        attention.setBackground(theme.shape(this,dark ? 0xff412b17 : 0xffffefda,false));
        attention.setPadding(px(15),px(12),px(15),px(12));
      }
      attention.setVisibility(View.VISIBLE);
    } else attention.setVisibility(View.GONE);
    manual.setChecked(p == ChargePhase.MANUAL);
    manual.setEnabled(p == ChargePhase.MANUAL || on && p == ChargePhase.WAIT && !unconfirmed
        && r != null && r.level > lo && r.level < hi && guard.allowed() && compatible);
    long at = BoostPlan.start(prefs);
    setTextIfChanged(weekly, WeeklyPlan.days(prefs) == 0 ? t("每周补电计划", "Weekly top-ups") : t("每周补电 · ", "Weekly · ") + ScheduleText.weekly(this, prefs));
    weekly.setEnabled(on);
    departure.setEnabled(on);
    setTextIfChanged(appointment, at == 0 ? t("预约单次补电", "Schedule one top-up") : t("取消本轮预约", "Cancel scheduled top-up"));
    appointment.setEnabled(at != 0 || BoostSetup.eligible(prefs, r));
    setTextIfChanged(appointmentDetail, at == 0 ? t("等待下限时可预约提前补电，仍遵守温控。",
        "While waiting for the lower limit, you can schedule a top-up. Thermal limits apply.")
        : t("预约窗口  ", "Window  ") + ScheduleText.window(this, prefs) + t("，目标 ", " · Target ")
            + BoostPlan.target(prefs) + t("%。手动提前一轮会替换预约。", "%. Manual top-up replaces this plan."));
    renderHardware();
    double pct = r == null || r.level < 0 ? Double.NaN : r.level;
    double temperature = r == null || r.temp == Integer.MIN_VALUE ? Double.NaN : r.temp / 10d;
    if (foreground) homeReadings.add(System.currentTimeMillis(), pct, temperature);
    homeLevel = pct;
    homeTemperature = temperature;
    homeState = rule;
    homeDetails = state.getText() + "\n" + limits.getText();
    themeHome.update(pct, temperature, homeState, homeDetails, recentThemeEvent);
    if (theme.design == ThemePack.Design.CHARGE_OVERVIEW) {
      String observed = r == null ? t("状态待确认", "Checking")
          : r.plug == 0 ? t("使用电池", "On battery") : r.state(english);
      if (on && hardware && p == ChargePhase.WAIT && prefs.getBoolean("cruiseOwned", false)
          && !prefs.getBoolean("cruiseUncertain", false) && shell.mode() == ChargeBehaviour.INHIBITED
          && r != null && r.plug > 0 && (r.status == BatteryManager.BATTERY_STATUS_NOT_CHARGING
          || r.status == BatteryManager.BATTERY_STATUS_DISCHARGING)) {
        observed = t("已停充", "Paused");
      }
      themeHome.showChargingOverview(observed, rule);
    }
    long now = SystemClock.elapsedRealtime();
    if ((selectedPage==3 || theme.design==ThemePack.Design.JOURNAL)
        && (now - lastChartRefresh >= 60000 || hi != chartUpper || hot != chartHeat)) {
      chartUpper = hi;
      chartHeat = hot;
      lastChartRefresh = now;
      int request = ++historyRequest;
      files.execute(() -> {
        String lastEvent = latestEvent();
        UsageWindow report;
        ArrayList<PointF> points;
        try {
          report=archive.window(1,hi,hot);
          points=archive.recentLevels();
        } catch (RuntimeException unavailable) {
          runOnUiThread(()->{
            if (!isDestroyed() && request==historyRequest) {
              setTextIfChanged(summary,t("历史库暂时不可读，请检查可用空间。","History unavailable. Check storage."));
              graph.show(new ArrayList<>());
              lastChartRefresh=SystemClock.elapsedRealtime()-50000;
            }
          });
          return;
        }
        runOnUiThread(() -> {
          if (isDestroyed() || isFinishing() || request != historyRequest) return;
          recentThemeEvent = lastEvent;
          themeHome.showJournalEvent(lastEvent);
          setTextIfChanged(summary, english
              ? "Last 24 h · " + report.covered / 60000 + " min recorded · "
                  + report.overlap / 60000 + " min both high and hot"
              : "近 24 小时已记录 " + UsageWindow.duration(report.covered)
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
    resumeDriver.setEnabled(!active && usable && mode == ChargeBehaviour.INHIBITED
        && ChargeSafety.check(prefs, Reading.now(this)).canReleaseToSystem());
    String detail;
    if (active) {
      detail = prefs.getString("cruiseStatus", t("巡航已开启，正在核对驱动。", "Checking charge control status."));
    } else {
      switch (mode) {
        case ChargeBehaviour.AUTO:
          detail = t("上次驱动读数为系统自动充电模式。", "The driver last reported automatic charging.");
          break;
        case ChargeBehaviour.INHIBITED:
          detail = t("上次驱动读数为停充模式。手动暂停后，需手动恢复系统自动充电。", "The driver last reported a pause. A manual pause needs a manual release.");
          break;
        case ChargeBehaviour.DENIED:
          detail = t("ADB shell 无权读写本机标准停充接口。可使用电量提醒和系统电池设置。", "The shell cannot access the charge switch. Alerts and Android settings are available.");
          break;
        case ChargeBehaviour.EXTERNAL:
          detail = t("驱动处于其他充电模式，已保留当前策略。", "The driver is in a different charging mode.");
          break;
        case ChargeBehaviour.UNCONFIRMED:
          detail = t("驱动状态无法确认，请刷新诊断。", "Driver status is unconfirmed. Refresh diagnostics.");
          break;
        default:
          detail = t("点下方 Shizuku 诊断检查本机标准停充接口。未提供可写接口时，可使用提醒和系统电池设置。", "Use Shizuku diagnostics to check whether this device supports a writable charge switch. Alerts work independently.");
          break;
      }
      if ((mode == ChargeBehaviour.AUTO || mode == ChargeBehaviour.INHIBITED) && !watching)
        detail += t(" 开始记录后可启用自动巡航，当前没有上限提醒。", " Start recording to enable automatic control and limit alerts.");
      if (prefs.getBoolean("cruiseOwned", false) || prefs.getBoolean("cruiseUncertain", false))
        detail += t(" 上次巡航可能留有停充设置，请刷新驱动，必要时点「恢复系统自动充电」。", " A previous pause may still apply. Refresh the driver and return control to Android if needed.");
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
        .setTitle(t("启用硬件自动巡航？", "Enable automatic control?"))
        .setMessage(
            english ? "Rootward requests a pause at the upper or heat limit and releases it at the lower limit when temperature permits. Reconnecting keeps the cycle. Android and manufacturer limits still apply. A pause can persist after losing Shizuku, stopping or uninstalling Rootward. Disable automatic control and verify Android has resumed control first."
                : "归根会在达到电量或温度上限时请求驱动停充，回落至恢复下限且温度允许时恢复系统自动充电。插拔保留巡航阶段。系统温控及厂商上限仍然有效。若 Shizuku"
                + " 断开、归根被强制停止或卸载，停充可能仍然有效。请先关闭巡航并确认已恢复系统控制。")
        .setNegativeButton(t("取消", "Cancel"), null)
        .setPositiveButton(
            t("启用巡航", "Enable"),
            (dialog, which) -> {
              if (!prefs.getBoolean("watch", false) || !shell.canWrite()) {
                msg(t("请先开启记录并刷新驱动读数", "Start recording and refresh the driver first."));
                return;
              }
              prefs
                  .edit()
                  .putBoolean("cruise", true)
                  .putString("cruiseStatus", t("正在核对驱动与当前阈值。", "Checking the driver and the current limits."))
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
      msg(t("系统未允许刷新记录服务", "Android blocked the recording service refresh."));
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
            boolean hot = !ChargeSafety.check(prefs, live).allowed()
                || !ClimatePlan.compatible(prefs, prefs.getInt("heat", 40));
            boolean planned = ClimatePlan.validAlarm(this, prefs)
                && BoostPlan.permits(prefs, live.time, phase, live.level, live.temp, hot);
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
                    .setTitle(t("用量与容量分析", "Usage and capacity analysis"))
                    .setMessage(message)
                    .setPositiveButton(t("完成", "Done"), null)
                    .setNeutralButton(
                        t("计算依据", "How it works"),
                        (d, w) ->
                            new AlertDialog.Builder(this)
                                .setTitle(t("计算依据", "How it works"))
                                .setMessage(
                                    "到阈值时间取最近 30 分钟内同一电源、同一状态的连续变化。至少覆盖 5 分钟和 3"
                                        + " 个百分点，只外推观测跨度的三倍以内。实际充电可能因温度、使用和降速变化。\n\n"
                                        + "离电用量来自相邻电量样本的净变化。间隔超过 150 秒、同一间隔跳变超过 5"
                                        + " 个百分点或记录服务中断时跳过该段。设备可交互状态来自 Android；旧记录只计入全部离电。\n\n"
                                        + "容量来自 Android 剩余电荷计数（µAh）与电量百分比。每段接电最多取一段连续充电，限"
                                        + " 5%–95%，需跨越至少 20 个百分点、持续 5 分钟。估算用增加的 mAh"
                                        + " 除以电量占比；检查读数是否回退、是否随电量合理上升，并跳过疑似由整数电量直接换算的计数。\n\n"
                                        + "多段比较时，保留在各段中位数 ±15% 内的结果，至少 3 段且占候选的三分之二，才显示保留结果的中位数。")
                                .setPositiveButton(t("完成", "Done"), null)
                                .show())
                    .show();
              });
        });
  }

  private void historyReport() {
    new AlertDialog.Builder(this).setTitle(t("选择记录范围", "History period"))
        .setItems(new String[]{t("近 24 小时", "24 hours"), t("近 7 天", "7 days"), t("近 30 天", "30 days")}, (dialog, index) -> {
          int days = new int[]{1, 7, 30}[index];
          int hi = prefs.getInt("high", 75), hot = prefs.getInt("heat", 40);
          files.execute(() -> {
            String message = archive.window(days, hi, hot).describe(days)
                + "\n\n按当前阈值统计。记录中断、电源类型变化或采样相隔超过 150 秒会分段，空白时段不计时。";
            runOnUiThread(() -> {
              if (!isDestroyed() && !isFinishing()) new AlertDialog.Builder(this)
                  .setTitle(t("养护历史", "Care history")).setMessage(message).setPositiveButton(t("完成", "Done"), null)
                  .setNeutralButton(t("更改范围", "Change period"), (d, w) -> historyReport()).show();
            });
          });
        }).setNegativeButton(t("取消", "Cancel"), null).show();
  }

  private void automationSettings() {
    LinearLayout panel = box();
    panel.setPadding(px(20), 0, px(20), 0);
    text(panel, t("指定一个接收应用后，它可在记录期间读取当前电量、阈值和充电建议，用于联动自己的智能插座。最终开关状态由接收应用和插座确认。", "During recording, the selected app can read the battery level, limits and charging advice. Check the receiving app and outlet for the actual switch state."), 15, ink, false);
    TextView recipientLabel = text(panel, t("接收应用的 Android 包名", "Receiver package name"), 14, ink, false);
    EditText pkg = new EditText(this);
    DisplayLayout.labelInput(recipientLabel, pkg);
    pkg.setSingleLine(true);
    pkg.setHint(t("Android 包名，例如 net.dinglisch.android.taskerm", "For example, net.dinglisch.android.taskerm"));
    pkg.setText(prefs.getString(AutomationSignal.RECIPIENT, ""));
    panel.addView(pkg);
    AlertDialog dialog = new AlertDialog.Builder(this).setTitle(t("本机自动化", "Local automation"))
        .setView(DisplayLayout.scrollForm(panel)).setPositiveButton(t("保存", "Save"), null)
        .setNegativeButton(t("取消", "Cancel"), null).setNeutralButton(t("关闭共享", "Stop sharing"), (d, w) -> {
          AutomationSignal.select(this, prefs, "");
          msg(t("已关闭共享", "Sharing stopped."));
        }).create();
    dialog.show();
    dialog.getButton(-1).setOnClickListener(v -> {
      String dest = pkg.getText().toString().trim();
      if (dest.length() > 255 || !dest.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
          || dest.equals(getPackageName())) {
        pkg.setError(t("请输入接收应用的完整包名", "Enter the full package name of the receiving app."));
        return;
      }
      AutomationSignal.select(this, prefs, dest);
      refreshWatch();
      dialog.dismiss();
      msg(t("已保存，开启记录后向所选应用共享当前状态", "Saved. The selected app can read the status while recording."));
    });
  }

  private void toggleManual() {
    boolean cancelling = !manual.isChecked();
    int lo = prefs.getInt("low", 50), hi = prefs.getInt("high", 75);
    int current = prefs.getInt("phase", ChargePhase.FILL);
    manual.setChecked(current == ChargePhase.MANUAL);
    // A stale tap must never turn cancellation into a new request or clear a new schedule.
    if (cancelling) {
      if (current == ChargePhase.MANUAL) {
        prefs.edit().putInt("phase", ChargePhase.toggleManual(current, -1, lo, hi)).apply();
        if (prefs.getBoolean("watch", false)) refreshWatch();
      }
      render();
      return;
    }
    if (current != ChargePhase.WAIT) { render(); return; }
    long start = BoostPlan.start(prefs), end = BoostPlan.end(prefs);
    int target = BoostPlan.target(prefs);
    boolean hardware = prefs.getBoolean("cruise", false);
    boolean outlet = SmartOutlet.prefs(this).getBoolean("active", false);
    String sharing = prefs.getString(AutomationSignal.RECIPIENT, "");
    Runnable commit = () -> {
      Reading r = Reading.now(this);
      if (!prefs.getBoolean("watch", false) || prefs.getInt("phase", 0) != ChargePhase.WAIT
          || r == null || r.level <= lo || r.level >= hi || lo != prefs.getInt("low", 50)
          || hi != prefs.getInt("high", 75) || !ChargeSafety.check(prefs, r).allowed()
          || !ClimatePlan.compatible(prefs, prefs.getInt("heat", 40))
          || prefs.getBoolean("cruiseUncertain", false) || !hardware && prefs.getBoolean("cruiseOwned", false)
          || hardware != prefs.getBoolean("cruise", false)
          || outlet != SmartOutlet.prefs(this).getBoolean("active", false)
          || !sharing.equals(prefs.getString(AutomationSignal.RECIPIENT, ""))
          || start != BoostPlan.start(prefs) || end != BoostPlan.end(prefs) || target != BoostPlan.target(prefs)) {
        render();
        msg(t("状态已改变，请核对后再试。","State changed. Check again before retrying."));
        return;
      }
      BoostPlan.clear(prefs.edit()).putInt("phase", ChargePhase.MANUAL).apply();
      getSystemService(NotificationManager.class).cancel(BoostPlan.NOTICE);
      refreshWatch();
      render();
    };
    if (hardware || outlet || !sharing.isEmpty() || start > 0) {
      String effect = hardware || outlet
          ? t("已配置的控制器可能恢复供电，实际状态请查看设备页。","A linked controller may resume power. Check Devices for confirmation.")
          : !sharing.isEmpty() ? t("将向所选应用发送建议。","Advice will be shared with the selected app.")
          : t("此设置只影响提醒。","This only changes reminders.");
      new AlertDialog.Builder(this).setTitle(t("本轮提前补至 ", "Top up once to ")+hi+"%?")
          .setMessage(effect+(start>0?t(" 本次将替换当前预约。"," This replaces the current schedule."):""))
          .setNegativeButton(android.R.string.cancel,null)
          .setPositiveButton(t("确认","Confirm"),(d,which)->commit.run()).show();
    } else commit.run();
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
        Uri.parse("package:" + getPackageName())))) msg(t("请在系统设置中打开归根的通知设置", "Open Rootward notification settings in Android."));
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
        msg(t("系统未允许停止服务，请检查上次驱动读数", "Android blocked the stop request. Check the last driver reading."));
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
    }
  }

  private void startWatch() {
    boolean previouslyEnabled = prefs.getBoolean("watch", false);
    prefs.edit().putBoolean("watch", true).apply();
    try {
      WatchNotices.start(this, new Intent(this, WatchService.class));
    } catch (RuntimeException e) {
      if (!previouslyEnabled) prefs.edit().putBoolean("watch", false).apply();
      msg(previouslyEnabled ? t("系统暂时限制恢复记录，下次打开时会重试。", "Android blocked recording. Rootward will retry when reopened.") : t("系统未允许启动持续记录", "Android could not start recording."));
    }
    render();
  }

  private void applyLimits(int lo, int hi, int hot) {
    if (!ClimatePlan.compatible(prefs, hot)) {
      msg(ClimatePlan.temperatureRange(this, hot));
      return;
    }
    SharedPreferences.Editor edit =
        prefs.edit().putInt("low", lo).putInt("high", hi).putInt("heat", hot);
    if (prefs.getInt("phase", ChargePhase.FILL) == ChargePhase.MANUAL
        && (lo != prefs.getInt("low", 50) || hi != prefs.getInt("high", 75))) {
      edit.putInt("phase", ChargePhase.WAIT);
      msg(t("已改用新电量区间，本次提前补电已结束", "Limits changed. The current top-up has ended."));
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
      thresholdFields = new EditText[] { input(panel, t("恢复提醒电量（%）", "Lower alert (%)"), prefs.getInt("low", 50)),
          input(panel, t("上限提醒电量（%）", "Upper alert (%)"), prefs.getInt("high", 75)),
          input(panel, t("高温提醒（°C）", "Heat alert (°C)"), prefs.getInt("heat", 40)) };
      thresholdForm = DisplayLayout.scrollForm(panel);
      thresholdDialog = new AlertDialog.Builder(this)
          .setTitle(t("电量与温度阈值", "Set limits")).setView(thresholdForm)
          .setPositiveButton(t("保存", "Save"), null).setNegativeButton(t("取消", "Cancel"), null).create();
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
      if (!ClimatePlan.compatible(prefs, hot)) {
        thresholdFields[2].requestFocus();
        thresholdFields[2].setError(ClimatePlan.temperatureRange(this, hot));
        return;
      }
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
    input.setError(t("请输入 " + min + "–" + max + " 范围内的整数",
        "Enter a whole number from " + min + " to " + max + "."));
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
      msg(t("没有可用的文件选择器", "No document picker is available."));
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
            runOnUiThread(() -> msg(t("已导出记录", "History exported.")));
          } catch (IOException | RuntimeException e) {
            runOnUiThread(() -> msg(t("无法写入文件", "Could not save the file.")));
          }
        });
  }

  private final class Graph extends View {
    ArrayList<PointF> data = new ArrayList<>();
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    Graph() {
      super(MainActivity.this);
      setContentDescription(t("最近一小时暂无电量采样", "No level samples in the last hour"));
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
      String description = t("最近一小时暂无电量采样", "No level samples in the last hour");
      if (count == 1) description = t("最近一小时仅一次采样，电量 ", "One reading in the last hour · ") + first + "%";
      if (count > 1) description = "最近一小时的已记录电量，首次 " + first + "%，最近 " + last
          + "%，最低 " + low + "%，最高 " + high + "%";
      if (english && count > 1) description = "Last hour · " + first + "% to " + last + "% · Range " + low + "%–" + high + "%";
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
