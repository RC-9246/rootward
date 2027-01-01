package io.local.accpanel;

import android.app.Activity;
import io.github.rootleaf.ui.CareLanguage;
import io.github.rootleaf.ui.GlassDock;
import io.github.rootleaf.ui.PerformanceMode;
import io.github.rootleaf.ui.DockPage;
import android.widget.FrameLayout;
import io.github.rootleaf.ui.ThemeHome;
import io.github.rootleaf.ui.ThemePack;
import io.github.rootleaf.ui.UiMotion;
import static io.github.rootleaf.ui.ThemeHome.setTextIfChanged;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Phone dashboard. All reads and writes are delegated to the activity. */
public final class BatteryView {
    public interface Actions {
        void refresh();
        void bindControls();
        void apply(int lower, int upper);
        void guide();
        void history();
        void healthDetails();
        void planCharge();
        void bundledAcc();
        void profiles();
        void advanced();
        void careTools();
        void onApplyTemperature(int resume, int pause);
        void toggleCableHold();
        void reloadCableHold();
        void toggleManualResume();
        void startDaemon();
        void schedule();
        void trip();
    }

    public final View root;
    private final Activity activity;
    private final Actions actions;
    private final boolean dark, english, lightweight;
    private final int bg, surface, ink, quiet, line, accent, washed;
    private final ThemePack theme;
    private final ThemeHome themeHome;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private TextView charge, supply, temp, currentValue, condition, driver, configured, diagnostics;
    private TextView voltageValue, powerValue, flowText, policyText, thermalState, markLegend;
    private TextView cableHoldState;
    private Button cableHoldButton, cableHoldReload, startDaemon;
    private Switch manualResumeSwitch;
    private TextView manualResumeHint;
    private Button schedule;
    private TextView scheduleHint, tripHint;
    private Button tripButton;
    private String latestTemp = "—";
    private View holdHeading, thermalHeading;
    private final ScrollView dashboardPage, controlsPage;
    private final GlassDock pageTabs;
    private Button reload, controlReload, diagnosticsButton, settingsButton, limitEntry;
    private TextView controlMessage, dashboardAlert;
    private String priorityWarning = "", observationWarning = "";
    private final int warningInk, warningSurface;
    private boolean controlsReady;
    private int[] chargeDraft, tempDraft;
    private int controlScrollY, dashboardScrollY;
    private boolean settingsExpanded;
    private Meter meter;
    private int deviceLower = -1, deviceUpper = -1;
    private int coldWarm;
    private PairEditor chargeEditor, temperatureEditor;
    private boolean writable, working;

    public BatteryView(Activity activity, Actions actions) {
        this(activity, actions, new ThemeHome.Readings());
    }

    public BatteryView(Activity activity, Actions actions, ThemeHome.Readings readings) {
        this.activity = activity;
        this.actions = actions;
        english = CareLanguage.english(activity);
        lightweight = PerformanceMode.enabled(activity);
        dark = (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        theme = ThemePack.load(activity, true);
        bg = theme.page; surface = theme.surface; ink = theme.ink; quiet = theme.muted;
        line = theme.rule; accent = theme.accent; washed = theme.soft;

        warningInk = color(0xff772711, 0xffffdfd2);
        warningSurface = color(0xffffede3, 0xff56291b);
        LinearLayout dashboard = column();
        dashboard.setPadding(dp(16), dp(8), dp(16), dp(10));
        reload = header(dashboard, false);
        dashboardAlert = notice(dashboard);
        themeHome = new ThemeHome(activity, theme, readings, true,
                t("充电控制", "Charge controls"), this::openChargeControls, t("查看趋势", "Live graph"), actions::history, actions::healthDetails);
        themeHome.setPlanner(actions::planCharge);
        dashboard.addView(themeHome, block());
        gap(dashboard, 12);
        addChargingRange(dashboard);
        gap(dashboard, 12);
        addVitals(dashboard);
        gap(dashboard, 12);
        addElectrical(dashboard);
        gap(dashboard, 8);
        addFooter(dashboard);
        dashboardPage = page(dashboard);
        controlsPage = page(null);
        controlsPage.setVisibility(View.GONE);
        pageTabs = new GlassDock(activity, theme,
                new String[]{t("仪表盘", "Dashboard"), t("充电控制", "Charge controls")},
                new int[]{GlassDock.HOME, GlassDock.CONTROL},
                (parent, view, index, id) -> selectPage(index == 1));
        pageTabs.select(0, false);
        Pages frame = new Pages();
        frame.setBackgroundColor(bg);
        frame.addView(dashboardPage);
        frame.addView(controlsPage);
        frame.addView(pageTabs);
        root = frame;
    }

    // Both pages keep their own scroll state. Only the visible page takes input.
    // The first committed dashboard frame never waits for threshold controls.
    private void prepareControls() {
        if (controlsReady) return;
        controlsReady = true;
        LinearLayout controls = column();
        controls.setPadding(dp(16), dp(8), dp(16), dp(10));
        controlReload = header(controls, true);
        controlMessage = notice(controls);
        LinearLayout quick = adaptiveRow(english ? 300 : 240);
        Button hold = actionButton(t("跨插拔", "Hold"), bg, accent);
        hold.setOnClickListener(v -> scrollToSection(holdHeading));
        quick.addView(hold, weight());
        Button thermal = actionButton(t("温度保护", "Temperature"), bg, accent);
        thermal.setOnClickListener(v -> scrollToSection(thermalHeading));
        quick.addView(thermal, weight());
        Button themePicker = actionButton(t("主题包", "Themes"), bg, accent);
        themePicker.setContentDescription(t("主题包，当前", "Current theme, ") + CareLanguage.themeName(activity, theme.design));
        themePicker.setOnClickListener(v -> ThemePack.choose(activity));
        quick.addView(themePicker, weight());
        for (int i = 0; i < quick.getChildCount(); i++) {
            View item = quick.getChildAt(i);
            item.setPadding(dp(6), dp(6), dp(6), dp(6));
            item.setBackground(actionSurface(surface, 20, 0x22888888));
        }
        quick.setBackground(shape(surface, 23, 0));
        controls.addView(quick, block());
        gap(controls, 12);
        addControls(controls);
        gap(controls, 18);
        controls.addView(heading(t("养护与工具", "Care tools"), 19), block());
        gap(controls, 9);
        Button profiles = actionButton(t("电量与温控方案", "Charge and temperature profiles"), washed, accent);
        profiles.setOnClickListener(v -> actions.profiles());
        menuRow(controls, profiles);
        Button tools = actionButton(t("巡航检查与养护工具", "Rule checks and care tools"), washed, accent);
        tools.setOnClickListener(v -> actions.careTools());
        menuRow(controls, tools);
        Button advanced = actionButton(t("ACC 高级诊断", "ACC diagnostics"), washed, accent);
        advanced.setOnClickListener(v -> actions.advanced());
        menuRow(controls, advanced);
        Button guide = actionButton(t("养护指南与初始设置", "Guide and original settings"), bg, accent);
        guide.setOnClickListener(v -> actions.guide());
        gap(controls, 8);
        menuRow(controls, guide);
        Button widgets = actionButton(t("添加桌面小组件", "Add a widget"), bg, accent);
        widgets.setOnClickListener(v -> io.local.rootward.shizuku.BatteryWidget.choose(activity,
                new String[] {t("ACC 充电控制", "ACC controls"), t("电池端功率", "Battery power")}, io.local.rootward.shizuku.AccWidget.class,
                io.local.rootward.shizuku.AccPowerWidget.class));
        menuRow(controls, widgets);
        Button module = actionButton(t("内置 ACC 模块", "Bundled ACC module"), bg, accent);
        module.setOnClickListener(v -> actions.bundledAcc());
        menuRow(controls, module);
        controlsPage.addView(controls, new ScrollView.LayoutParams(MATCH, WRAP));
        chargeEditor.pendingDraft = chargeDraft;
        temperatureEditor.pendingDraft = tempDraft;
        chargeDraft = tempDraft = null;
        actions.bindControls();
    }

    private Button header(LinearLayout body, boolean control) {
        LinearLayout row = adaptiveRow(english ? 225 : 174);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brand = row();
        brand.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = heading(control ? t("充电控制", "Controls") : t("归根", "Rootward"), 23);
        brand.addView(title);
        TextView badge = label("ACC", 12, accent, true);
        badge.setPadding(dp(9), dp(4), dp(9), dp(4));
        badge.setBackground(shape(washed, 16, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.setMarginStart(dp(8));
        brand.addView(badge, lp);
        row.addView(brand, weight());
        Button button = actionButton(t("刷新", "Refresh"), surface, accent);
        button.setContentDescription(t("刷新电池状态和 ACC 配置", "Refresh battery and ACC settings"));
        button.setOnClickListener(v -> actions.refresh());
        row.addView(button);
        body.addView(row, block());
        gap(body, 8);
        return button;
    }

    private TextView notice(LinearLayout body) {
        TextView note = label("", 15, warningInk, true);
        note.setVisibility(View.GONE);
        note.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (Build.VERSION.SDK_INT >= 28) note.setAccessibilityHeading(true);
        note.setBackground(shape(warningSurface, 17, 0));
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams lp = block();
        lp.bottomMargin = dp(12);
        body.addView(note, lp);
        return note;
    }

    private void menuRow(LinearLayout parent, Button item) {
        item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        item.setTextSize(16);
        item.setTextColor(ink);
        item.setBackground(actionSurface(surface, 18, 0x22888888));
        item.setPadding(dp(18), dp(12), dp(18), dp(12));
        item.setMinHeight(dp(54));
        LinearLayout.LayoutParams lp = block();
        lp.bottomMargin = dp(5);
        parent.addView(item, lp);
    }

    private final class Pages extends FrameLayout {
        Pages() {
            super(activity);
            setClipChildren(lightweight);
            // Keep a second pointer on the original gesture. A dock drag must never
            // hand an independent tap to a charge action under the moving lens.
            setMotionEventSplittingEnabled(false);
        }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
            setMeasuredDimension(w, h);
            int avail = Math.max(0, w - getPaddingLeft() - getPaddingRight());
            int height = Math.max(0, h - getPaddingTop() - getPaddingBottom());
            int width = Math.min(avail, dp(716));
            // The solid tab bar spans the whole safe area even on a tablet. The
            // reading column keeps its width cap. Never draw content behind this bar.
            int dockWidth = lightweight ? avail
                    : Math.min(dp(540), Math.max(0, width - dp(width < dp(330) ? 20 : 40)));
            pageTabs.measure(MeasureSpec.makeMeasureSpec(dockWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
            int reserve = lightweight ? 0 : pageTabs.getMeasuredHeight() + dp(26);
            if (lightweight) height = Math.max(0, height - pageTabs.getMeasuredHeight());
            int exactWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
            int exactHeight = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
            measurePage(dashboardPage, exactWidth, exactHeight, reserve);
            measurePage(controlsPage, exactWidth, exactHeight, reserve);
        }
        private void measurePage(ScrollView page, int width, int height, int bottom) {
            if (page.getVisibility() == GONE) return;
            if (bottom != page.getPaddingBottom()) page.setPadding(0, 0, 0, bottom);
            page.measure(width, height);
        }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int center = (getWidth() + getPaddingLeft() - getPaddingRight()) / 2;
            place(dashboardPage, center, getPaddingTop());
            place(controlsPage, center, getPaddingTop());
            // ScrollView clamps to zero until the actual child has been measured.
            if (dashboardScrollY > 0 && dashboardPage.getHeight() > 0) {
                dashboardPage.scrollTo(0, dashboardScrollY);
                dashboardScrollY = 0;
            }
            if (controlScrollY > 0 && controlsReady && controlsPage.getHeight() > 0) {
                controlsPage.scrollTo(0, controlScrollY);
                controlScrollY = 0;
            }
            int barBottom = getHeight() - getPaddingBottom() - (lightweight ? 0 : dp(12));
            place(pageTabs, center, barBottom - pageTabs.getMeasuredHeight());
        }
        private void place(View v, int center, int top) {
            if (v.getVisibility() == GONE) return;
            int left = center - v.getMeasuredWidth() / 2;
            v.layout(left, top, left + v.getMeasuredWidth(), top + v.getMeasuredHeight());
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            // Warm the hidden page once after the first frame, outside active input.
            postOnAnimation(() -> android.os.Looper.myQueue().addIdleHandler(() -> {
                if (isAttachedToWindow() && !controlsReady && isShown()) {
                    prepareControls();
                    controlsPage.setVisibility(INVISIBLE);
                }
                return false;
            }));
        }
    }

    private String t(String zh, String en) { return english ? en : zh; }

    boolean hasCurrentTheme() {
        return theme.design == ThemePack.selected(activity) && english == CareLanguage.english(activity)
                && lightweight == PerformanceMode.enabled(activity);
    }

    void updateThemeHome(int level, float temperature, String status, String diagnostic, String event) {
        themeHome.update(level < 0 ? Double.NaN : level, temperature, status, diagnostic, event);
    }

    void showChargingOverview(AccBackend.State state, int plug, int status, int level,
                              float temperature, boolean reading, int health) {
        // Keep these in the scrolling page, above every theme's summary. Android
        // faults or an unverified write take priority over a low-battery reminder.
        String notice = "";
        if (level < 0 || level > 100)
            notice = t("电量未知，请刷新核对。", "Battery level unavailable. Refresh to check.");
        else if (level <= 15 && plug == 0)
            notice = t("电量较低，请在保护条件允许时接入电源。", "Low battery. Connect power when protection permits.");
        else if (plug < 0 || status == android.os.BatteryManager.BATTERY_STATUS_UNKNOWN)
            notice = t("充电状态未知，请检查连接并刷新。", "Charging status unknown. Check the connection and refresh.");
        if (!notice.equals(observationWarning)) {
            observationWarning = notice;
            if (priorityWarning.isEmpty()) displayWarning(notice);
        }
        if (theme.design != ThemePack.Design.CHARGE_OVERVIEW) return;
        AccHomeSummary summary = AccHomeSummary.read(state, plug, status, level, temperature,
                reading, System.currentTimeMillis(), health, english);
        themeHome.showChargingOverview(summary.status, summary.detail);
    }

    private ScrollView page(LinearLayout body) {
        ScrollView scroll = new DockPage(activity);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        if (body != null) scroll.addView(body, new ScrollView.LayoutParams(MATCH, WRAP));
        return scroll;
    }

    private void selectPage(boolean controls) {
        if (controls == (controlsPage.getVisibility() == View.VISIBLE)) return;
        if (controls) prepareControls();
        ScrollView leaving = controls ? dashboardPage : controlsPage;
        ScrollView entering = controls ? controlsPage : dashboardPage;
        boolean animate = root.isLaidOut();
        leaving.animate().cancel();
        leaving.setTranslationX(0f);
        leaving.cancelPendingInputEvents();
        leaving.clearFocus();
        leaving.setVisibility(View.INVISIBLE);
        entering.setVisibility(View.VISIBLE);
        pageTabs.select(controls ? 1 : 0, animate);
        if (animate) UiMotion.enter(entering, controls ? 1 : -1);
    }

    View themeTransitionView() {
        return controlsPage.getVisibility() == View.VISIBLE ? controlsPage : themeHome;
    }

    private ScrollView activeScroll() {
        return controlsPage.getVisibility() == View.VISIBLE ? controlsPage : dashboardPage;
    }

    void save(Bundle state) {
        state.putBoolean("controls", controlsPage.getVisibility() == View.VISIBLE);
        state.putBoolean("details", diagnostics.getVisibility() == View.VISIBLE);
        state.putBoolean("settings", settingsExpanded);
        state.putInt("dashboardY", dashboardScrollY > 0 ? dashboardScrollY : dashboardPage.getScrollY());
        state.putInt("controlsY", controlScrollY > 0 ? controlScrollY : controlsPage.getScrollY());
        if (controlsReady) {
            chargeEditor.saveDraft(state, "chargeDraft");
            temperatureEditor.saveDraft(state, "tempDraft");
        } else {
            state.putIntArray("chargeDraft", chargeDraft);
            state.putIntArray("tempDraft", tempDraft);
        }
    }

    void restore(Bundle state) {
        if (state == null) return;
        settingsExpanded = state.getBoolean("settings");
        if (state.getBoolean("details")) {
            diagnostics.setVisibility(View.VISIBLE);
            diagnosticsButton.setText(t("收起诊断", "Hide diagnostics"));
        }
        chargeDraft = state.getIntArray("chargeDraft");
        tempDraft = state.getIntArray("tempDraft");
        boolean controls = state.getBoolean("controls");
        controlScrollY = state.getInt("controlsY", controls ? state.getInt("scrollY") : 0);
        dashboardScrollY = state.getInt("dashboardY", !controls ? state.getInt("scrollY") : 0);
        selectPage(controls);
    }

    void openChargeControls() {
        controlScrollY = 0;
        selectPage(true);
        controlsPage.scrollTo(0, 0);
    }

    private void scrollToSection(View heading) {
        ScrollView scroll = activeScroll();
        if (!heading.isInTouchMode()) {
            heading.setFocusable(true);
            heading.requestFocus();
        }
        heading.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        android.graphics.Rect target = new android.graphics.Rect();
        heading.getDrawingRect(target);
        scroll.offsetDescendantRectToMyCoords(heading, target);
        int y = Math.max(0, target.top - dp(12));
        if (UiMotion.enabled(scroll)) scroll.smoothScrollTo(0, y);
        else scroll.scrollTo(0, y);
    }

    private void addChargingRange(LinearLayout body) {
        LinearLayout hero = column();
        int x = dp(lightweight ? 16 : 20), y = dp(lightweight ? 14 : 18);
        hero.setPadding(x, y, x, y);
        hero.setBackground(shape(lightweight ? surface : washed, Math.max(theme.radius, 21), 0));
        LinearLayout state = adaptiveRow(english ? 255 : 175);
        state.setGravity(Gravity.CENTER_VERTICAL);
        state.addView(heading(t("充电区间", "Charge range"), 18), weight());
        charge = label("—", 13, ink, true);
        charge.setBackground(shape(lightweight ? washed : surface, 12, 0));
        charge.setPadding(dp(10), dp(5), dp(10), dp(5));
        state.addView(charge);
        hero.addView(state, block());
        gap(hero, 10);
        meter = new Meter();
        hero.addView(meter, new LinearLayout.LayoutParams(MATCH, dp(23)));
        markLegend = label("", 12, quiet, false);
        markLegend.setVisibility(View.GONE);
        hero.addView(markLegend, block());
        gap(hero, 6);
        LinearLayout foot = adaptiveRow(190);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        supply = label("—", 13, quiet, false);
        foot.addView(supply, weight());
        limitEntry = actionButton(t("上限  ›", "Limit  ›"), surface, accent);
        limitEntry.setVisibility(View.GONE);
        limitEntry.setOnClickListener(v -> openChargeControls());
        foot.addView(limitEntry);
        hero.addView(foot, block());
        body.addView(hero, block());
    }

    private void addVitals(LinearLayout body) {
        LinearLayout panel = card(14);
        LinearLayout metrics = adaptiveRow(english ? 290 : 246);
        metrics.setBaselineAligned(false);
        temp = metric(metrics, t("电池温度", "Temperature"));
        dividerBetween(metrics);
        currentValue = metric(metrics, t("电池电流", "Current"));
        dividerBetween(metrics);
        condition = metric(metrics, t("健康状态", "Health"));
        panel.addView(metrics, block());
        body.addView(panel, block());
    }

    private void addElectrical(LinearLayout body) {
        LinearLayout panel = card(16);
        panel.addView(heading(t("供电流向", "Power flow"), 19));
        gap(panel, 8);
        flowText = label(t("方向未知", "Direction unknown"), 16, accent, true);
        flowText.setPadding(dp(12), dp(9), dp(12), dp(9));
        flowText.setBackground(shape(washed, 10, 0));
        panel.addView(flowText, block());
        gap(panel, 12);
        LinearLayout metrics = adaptiveRow(220);
        metrics.setBaselineAligned(false);
        voltageValue = metric(metrics, t("电池端电压", "Battery voltage"));
        dividerBetween(metrics);
        powerValue = metric(metrics, t("电池端功率（估算）", "Battery power (est.)"));
        panel.addView(metrics, block());
        body.addView(panel, block());
        gap(body, 12);
        LinearLayout explanation = card(16);
        LinearLayout heading = adaptiveRow(225);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(heading(t("当前充电策略", "Charging policy"), 19), weight());
        Button editPolicy = actionButton(t("调整策略", "Edit policy"), washed, accent);
        editPolicy.setOnClickListener(v -> openChargeControls());
        heading.addView(editPolicy);
        explanation.addView(heading, block());
        gap(explanation, 6);
        policyText = label(t("ACC 策略读取中", "Reading ACC policy…"), 15, quiet, false);
        explanation.addView(policyText, block());
        body.addView(explanation, block());
    }

    public void setElectrical(String voltage, String batteryPower, String flow, String policy) {
        setTextIfChanged(voltageValue, display(voltage));
        setTextIfChanged(powerValue, display(batteryPower));
        setTextIfChanged(flowText, display(flow));
        setTextIfChanged(policyText, display(policy));
    }

    private TextView metric(LinearLayout metrics, String name) {
        LinearLayout cell = column();
        if (Build.VERSION.SDK_INT >= 28) cell.setScreenReaderFocusable(true);
        cell.setGravity(Gravity.CENTER);
        cell.addView(label(name, 12, quiet, false));
        gap(cell, 4);
        TextView value = label("—", 17, ink, true);
        value.setGravity(Gravity.CENTER);
        cell.addView(value, block());
        metrics.addView(cell, weight());
        return value;
    }

    private void dividerBetween(LinearLayout metrics) {
        View separator = new View(activity);
        separator.setBackgroundColor(line);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(1), dp(36));
        size.gravity = Gravity.CENTER_VERTICAL;
        metrics.addView(separator, size);
    }

    private void addControls(LinearLayout body) {
        LinearLayout panel = card(16);
        panel.addView(heading(t("充电上限与回落", "Charge and resume limits"), 21));
        gap(panel, 5);
        driver = label("—", 13, quiet, false);
        configured = label("—", 14, ink, false);
        panel.addView(driver, block());
        configured.setMaxLines(2);
        configured.setEllipsize(android.text.TextUtils.TruncateAt.END);
        panel.addView(configured, block());
        settingsButton = actionButton(settingsExpanded ? t("收起完整设置", "Hide settings")
                : t("查看完整设置", "Show full settings"), surface, accent);
        settingsButton.setVisibility(View.GONE);
        settingsButton.setOnClickListener(v -> {
            settingsExpanded = !settingsExpanded;
            UiMotion.resize(configured);
            configured.setMaxLines(settingsExpanded ? Integer.MAX_VALUE : 2);
            settingsButton.setText(settingsExpanded ? t("收起完整设置", "Hide settings") : t("查看完整设置", "Show full settings"));
        });
        panel.addView(settingsButton);
        startDaemon = actionButton(t("启动 ACC 守护进程", "Start ACC daemon"), washed, accent);
        startDaemon.setVisibility(View.GONE);
        startDaemon.setOnClickListener(v -> actions.startDaemon());
        panel.addView(startDaemon);
        gap(panel, 12);
        chargeEditor = new PairEditor(panel, false);
        body.addView(panel, block());
        gap(body, 12);
        panel = card(16);
        holdHeading = heading(t("跨插拔保持停充", "Keep the hold on reconnect"), 18);
        panel.addView(holdHeading, block());
        gap(panel, 4);
        cableHoldState = label(t("等待读取 ACC 配置。", "Waiting for ACC settings."), 14, quiet, false);
        panel.addView(cableHoldState, block());
        gap(panel, 6);
        cableHoldButton = actionButton(t("开启跨插拔保持停充", "Keep the hold on reconnect"), washed, accent);
        cableHoldButton.setEnabled(false);
        cableHoldButton.setOnClickListener(v -> actions.toggleCableHold());
        panel.addView(cableHoldButton, block());
        cableHoldReload = actionButton(t("重新载入并沿用已保存阶段", "Reload and keep this cycle"), washed, accent);
        cableHoldReload.setOnClickListener(v -> actions.reloadCableHold());
        cableHoldReload.setVisibility(View.GONE);
        panel.addView(cableHoldReload, block());
        gap(panel, 10);
        manualResumeSwitch = new Switch(activity);
        setTextIfChanged(manualResumeSwitch, t("本次继续充电", "Top up once"));
        manualResumeSwitch.setTextSize(17);
        manualResumeSwitch.setTextColor(ink);
        manualResumeSwitch.setMinHeight(dp(48));
        manualResumeSwitch.setOnClickListener(v -> actions.toggleManualResume());
        panel.addView(manualResumeSwitch, block());
        manualResumeHint = label("", 14, quiet, false);
        panel.addView(manualResumeHint, block());
        gap(panel, 12);
        schedule = actionButton(t("预约单次补电", "Schedule a top-up"), washed, accent);
        schedule.setOnClickListener(v -> actions.schedule());
        panel.addView(schedule, block());
        gap(panel, 5);
        scheduleHint = label("", 14, quiet, false);
        panel.addView(scheduleHint, block());
        gap(panel, 12);
        tripButton = actionButton(t("设置一次出行目标", "Set a trip target"), washed, accent);
        tripButton.setOnClickListener(v -> actions.trip());
        panel.addView(tripButton, block());
        gap(panel, 5);
        tripHint = label("", 14, quiet, false);
        panel.addView(tripHint, block());
        body.addView(panel, block());

        gap(body, 12);
        LinearLayout thermal = card(16);
        thermalHeading = heading(t("温度保护", "Temperature protection"), 21);
        thermal.addView(thermalHeading);
        gap(thermal, 5);
        thermalState = label(t("电池温度待获取", "Waiting for a battery temperature"), 14, accent, true);
        thermalState.setPadding(dp(11), dp(8), dp(11), dp(8));
        thermalState.setBackground(shape(washed, 10, 0));
        thermal.addView(thermalState, block());
        gap(thermal, 12);
        temperatureEditor = new PairEditor(thermal, true);
        body.addView(thermal, block());
    }

    private final class PairEditor {
        private final boolean thermal;
        private final String unit;
        private final int presetLow, presetHigh;
        private int lower, upper;
        private Integer savedLower, savedUpper;
        private int[] pendingDraft;

        void saveDraft(Bundle bundle, String key) {
            if (pendingDraft != null) bundle.putIntArray(key, pendingDraft);
            else if (savedLower != null && savedUpper != null && hasChanges())
                bundle.putIntArray(key, new int[]{savedLower, savedUpper, lower, upper});
        }
        private final TextView lowValue, highValue, summary;
        private final ThresholdSlider lowBar, highBar;
        private final Button commit, preset, discard;

        PairEditor(LinearLayout panel, boolean thermal) {
            this.thermal = thermal;
            unit = thermal ? "°C" : "%";
            presetLow = thermal ? 35 : 45;
            presetHigh = thermal ? 38 : 55;
            lower = presetLow;
            upper = presetHigh;
            highValue = valueLine(panel, thermal ? t("暂停温度", "Pause at") : t("停充上限", "Stop at"));
            highBar = bar(panel, false);
            lowValue = valueLine(panel, thermal ? t("恢复温度", "Resume at") : t("自然回落幅度", "Drop before resuming"));
            lowBar = bar(panel, true);
            summary = label("", 14, quiet, false);
            if (!thermal) panel.addView(summary, block());
            gap(panel, 4);
            LinearLayout buttons = adaptiveRow(english ? 280 : 240);
            preset = actionButton(presetLow + "–" + presetHigh + unit + t(" 预设", " preset"), washed, accent);
            preset.setContentDescription(t("将待应用区间设为 ", "Preview limits ") + presetLow + t(" 至 ", " to ") + presetHigh + unit);
            preset.setOnClickListener(v -> setDraft(presetLow, presetHigh));
            buttons.addView(preset);
            LinearLayout.LayoutParams commitSize = weight();
            commitSize.leftMargin = dp(8);
            commit = actionButton(t("应用区间", "Apply range"), accent,
                    color(Color.WHITE, 0xff0c1d18));
            commit.setOnClickListener(v -> {
                if (writable && !working && hasChanges() && validDraft()) {
                    if (thermal) actions.onApplyTemperature(lower, upper);
                    else actions.apply(lower, upper);
                }
            });
            buttons.addView(commit, commitSize);
            panel.addView(buttons, block());
            discard = actionButton(t("撤回草稿", "Discard edits"), surface, accent);
            discard.setOnClickListener(v -> {
                if (savedLower != null && savedUpper != null) setDraft(savedLower, savedUpper);
            });
            panel.addView(discard, block());
            setDraft(lower, upper);
        }

        private TextView valueLine(LinearLayout panel, String title) {
            LinearLayout row = adaptiveRow(english ? 300 : 215);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(label(title, 15, ink, true), weight());
            TextView number = label("—", 17, accent, true);
            row.addView(number);
            panel.addView(row, block());
            return number;
        }

        private ThresholdSlider bar(LinearLayout panel, boolean isLower) {
            String label = thermal ? (isLower ? t("恢复温度", "Resume at") : t("暂停温度", "Pause at"))
                    : (isLower ? t("自然回落幅度", "Drop before resuming") : t("停止充电上限", "Stop charging at"));
            ThresholdSlider bar = new ThresholdSlider(activity, isLower ? 1 : (thermal ? 35 : 6),
                    thermal ? (isLower ? 49 : 50) : (isLower ? 95 : 100), label,
                    thermal ? "°C" : (isLower ? t(" 个百分点", " percentage points") : "%"));
            bar.setPadding(dp(10), 0, dp(10), 0);
            bar.setProgressTintList(ColorStateList.valueOf(accent));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(line));
            bar.setThumbTintList(ColorStateList.valueOf(accent));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
                @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    int value = bar.value();
                    if (isLower) {
                        lower = thermal ? value : upper - value;
                    } else {
                        int previousDifference = upper - lower;
                        upper = value;
                        if (!thermal) lower = Math.max(5, upper - previousDifference);
                    }
                    setDraft(lower, upper);
                }
            });
            panel.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(48)));
            return bar;
        }

        void setSaved(int lower, int upper) {
            savedLower = lower;
            savedUpper = upper;
            if (pendingDraft != null && pendingDraft.length == 4
                    && pendingDraft[0] == lower && pendingDraft[1] == upper) {
                setDraft(pendingDraft[2], pendingDraft[3]);
            } else setDraft(lower, upper);
            pendingDraft = null;
        }

        private void setDraft(int lower, int upper) {
            this.lower = lower;
            this.upper = upper;
            if (fitsSliders()) {
                if (!thermal) lowBar.setUpperBound(upper - 5);
                lowBar.setValue(thermal ? lower : upper - lower);
                highBar.setValue(upper);
            }
            update();
        }

        private void updateThermalState(boolean showDraft) {
            String prefix = t("当前电池温度  ", "Battery  ") + latestTemp;
            int low, high;
            if (showDraft && validDraft()) {
                low = lower;
                high = upper;
            } else {
                setTextIfChanged(thermalState, prefix);
                return;
            }
            try {
                float t = Float.parseFloat(latestTemp.replace("°C", "").trim());
                String position = t >= high ? t("已达暂停阈值", "at or above pause limit")
                        : t <= low ? t("已降至恢复阈值以内", "within resume limit") : t("位于两阈值之间", "between limits");
                String context = hasChanges() ? t("按预览设置", "preview") : t("按当前设置", "saved");
                setTextIfChanged(thermalState, prefix + "  ·  " + context + t("，", ", ") + position);
            } catch (NumberFormatException ignored) {
                setTextIfChanged(thermalState, prefix);
            }
        }

        private boolean fitsSliders() {
            return thermal ? lower >= 1 && lower <= 49 && upper >= 35 && upper <= 50
                    : lower >= 5 && lower < upper && upper <= 100;
        }
        private boolean validDraft() {
            return fitsSliders() && lower < upper && (!thermal || coldWarm >= 0 && lower >= coldWarm);
        }
        private boolean hasChanges() {
            return savedLower == null || savedUpper == null || savedLower != lower || savedUpper != upper;
        }

        void update() {
            boolean editing = writable && !working;
            boolean active = editing && validDraft() && hasChanges();
            boolean showDraft = writable || (working && savedLower != null);
            String lowDisplay = thermal ? lower + unit : (upper - lower) + t(" 个百分点", " percentage points");
            setTextIfChanged(lowValue, showDraft ? lowDisplay : "—");
            if (thermal) updateThermalState(showDraft);
            else if (showDraft) {
                String label = hasChanges() ? t("预览 · 降到 ", "Preview · Resume at ") : t("降到 ", "Resume at ");
                setTextIfChanged(summary, label + lower + t("% 恢复", "%"));
            } else setTextIfChanged(summary, t("恢复电量待 ACC 回读。", "Waiting for the ACC resume level."));
            setTextIfChanged(highValue, showDraft ? upper + unit : "—");
            boolean slidersVisible = showDraft && fitsSliders();
            lowBar.setVisibility(slidersVisible ? View.VISIBLE : View.GONE);
            highBar.setVisibility(slidersVisible ? View.VISIBLE : View.GONE);
            boolean hasDraft = showDraft && savedLower != null && hasChanges();
            discard.setVisibility(hasDraft ? View.VISIBLE : View.GONE);
            discard.setEnabled(hasDraft && editing);
            commit.setEnabled(active);
            commit.setAlpha(active ? 1f : 0.65f);
            preset.setEnabled(editing);
            preset.setAlpha(editing ? 1f : 0.65f);
            lowBar.setEnabled(editing);
            highBar.setEnabled(editing);
            String title = thermal ? t("应用温控", "Apply limits") : t("应用区间", "Apply range");
            if (working) title = t("处理中", "Working…");
            else if (!writable) title = t("仅可查看", "Read only");
            else if (!fitsSliders()) title = t("超出可编辑范围", "Out of range");
            else if (thermal && coldWarm < 0) title = t("请先核对回温线", "Check cold limits");
            else if (thermal && lower < coldWarm) title = t("恢复温度至少 ", "Resume at ≥ ") + coldWarm + " °C";
            else if (!validDraft()) title = t("下限须小于上限", "Lower limit must be smaller");
            else if (!hasChanges()) title = t("已应用", "Applied");
            setTextIfChanged(commit, title);
        }
    }

    private void addFooter(LinearLayout body) {
        LinearLayout footer = adaptiveRow(260);
        Button guide = actionButton(t("养护指南", "Care guide"), bg, accent);
        guide.setOnClickListener(v -> actions.guide());
        diagnosticsButton = actionButton(t("展开诊断", "Show diagnostics"), bg, quiet);
        diagnostics = label("", 13, quiet, false);
        diagnostics.setTypeface(Typeface.MONOSPACE);
        diagnostics.setTextIsSelectable(true);
        diagnostics.setBackground(shape(surface, 12, line));
        diagnostics.setPadding(dp(14), dp(14), dp(14), dp(14));
        diagnostics.setVisibility(View.GONE);
        diagnosticsButton.setOnClickListener(v -> {
            boolean show = diagnostics.getVisibility() != View.VISIBLE;
            UiMotion.disclose(diagnostics, show);
            diagnosticsButton.setText(show ? t("收起诊断", "Hide diagnostics") : t("展开诊断", "Show diagnostics"));
        });
        footer.addView(guide, weight());
        footer.addView(diagnosticsButton, weight());
        body.addView(footer, block());
        body.addView(diagnostics, block());
    }

    public void render(String percent, String charging, String power, String temperature,
                       String current, String health, String controller, String settings,
                       String details, boolean canApply, boolean busy) {
        String p = display(percent).replace("%", "").trim();
        int level;
        try {
            level = Integer.parseInt(p);
        } catch (NumberFormatException ignored) {
            level = -1;
        }
        boolean known = level >= 0 && level <= 100;
        meter.setLevel(known ? level : -1);
        setTextIfChanged(charge, display(charging));
        setTextIfChanged(supply, t("电源  ·  ", "Source  ·  ") + display(power));
        latestTemp = display(temperature);
        setTextIfChanged(temp, latestTemp);
        setTextIfChanged(currentValue, display(current));
        setTextIfChanged(condition, display(health));
        if (controlsReady) {
            setTextIfChanged(driver, display(controller));
            String config = display(settings);
            setTextIfChanged(configured, config);
            boolean longConfig = canApply && (config.length() > 38 || config.indexOf('\n') >= 0);
            settingsButton.setVisibility(longConfig ? View.VISIBLE : View.GONE);
            int lines = canApply && longConfig && !settingsExpanded ? 2 : Integer.MAX_VALUE;
            if (configured.getMaxLines() != lines) configured.setMaxLines(lines);
            controlReload.setEnabled(!busy);
            setTextIfChanged(controlReload, busy ? t("处理中", "Working…") : t("刷新", "Refresh"));
        }
        setTextIfChanged(diagnostics, display(details));
        writable = canApply;
        working = busy;
        boolean markersAvailable = canApply && deviceLower >= 0 && deviceLower < deviceUpper && deviceUpper <= 100;
        if (markersAvailable) {
            meter.setMarks(deviceLower, deviceUpper);
            setTextIfChanged(markLegend, english
                    ? "Dashes  " + deviceLower + "% resume    ·    Solid  " + deviceUpper + "% stop"
                    : "虚线  " + deviceLower + "% 恢复    ·    实线  " + deviceUpper + "% 停充");
            setTextIfChanged(limitEntry, t("上限 ", "Limit ") + deviceUpper + "%  ›");
            limitEntry.setContentDescription(t("停充上限 ", "Charge limit ") + deviceUpper + t("%，打开充电控制", "%, open charge controls"));
        } else {
            meter.setMarks(-1, -1);
        }
        markLegend.setVisibility(markersAvailable ? View.VISIBLE : View.GONE);
        limitEntry.setVisibility(markersAvailable ? View.VISIBLE : View.GONE);
        reload.setEnabled(!busy);
        setTextIfChanged(reload, busy ? t("处理中", "Working…") : t("刷新", "Refresh"));
        if (controlsReady) {
            chargeEditor.update();
            temperatureEditor.update();
        }
    }

    public void setThresholds(int lower, int upper) {
        deviceLower = lower;
        deviceUpper = upper;
        if (controlsReady) chargeEditor.setSaved(lower, upper);
    }

    public void setTemperatures(int resume, int pause) { if (controlsReady) temperatureEditor.setSaved(resume, pause); }

    void setWarning(String warning) {
        priorityWarning = warning;
        displayWarning(warning.isEmpty() ? observationWarning : warning);
    }

    private void displayWarning(String warning) {
        setTextIfChanged(dashboardAlert, warning);
        dashboardAlert.setVisibility(warning.isEmpty() ? View.GONE : View.VISIBLE);
        if (controlsReady) {
            setTextIfChanged(controlMessage, warning);
            controlMessage.setVisibility(warning.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    public void setDaemonStopped(boolean stopped) {
        if (!controlsReady) return;
        startDaemon.setVisibility(stopped ? View.VISIBLE : View.GONE);
        startDaemon.setEnabled(stopped && !working);
    }

    void setCableHold(AccBackend.State state, String checked, String window, String protective, boolean mayTopUp) {
        if (!controlsReady) return;
        int warm = state == null ? 0 : state.coldWarm;
        if (coldWarm != warm) {
            coldWarm = warm;
            temperatureEditor.update();
        }
        Boolean enabled = state == null ? null : state.cableHold;
        boolean on = Boolean.TRUE.equals(enabled);
        boolean loaded = on && state.holdLoaded;
        boolean update = on && state.holdUpdate;
        boolean holding = on && state.holding;
        boolean manualResume = on && state.manualResume;
        boolean temperatureOverride = state != null && state.resumeOverridesCapacity;
        int level = state == null || state.driverLevel == null ? -1 : state.driverLevel;
        String text;
        if (enabled == null) {
            text = t("尚未读到兼容的 ACC 插件环境。", "No compatible ACC plugin detected.");
        } else if (on) {
            String phase = manualResume ? t("本次提前补至原上限", "one-time top-up")
                    : holding ? t("等恢复下限", "waiting for the resume level") : t("允许充向上限", "normal charging cycle");
            text = checked + " · " + (loaded ? t("插件已载入", "Plugin loaded")
                    : t("当前守护进程尚未载入插件", "Plugin not loaded by this daemon"))
                    + t("。已保存阶段为", ". Saved phase · ") + phase;
            if (update) text += t("。更新插件后可新增临时补电，原有阶段和截止时间会保留。",
                    ". Update for new top-ups. Existing phases and deadlines are kept.");
        } else {
            text = t("已关闭。开启会安装归根的 ACC 插件并重启 ACC 守护进程。",
                    "Off. Enabling installs the Rootward plugin and restarts the ACC daemon.");
            if (deviceLower >= 0 && deviceUpper <= 100 && deviceLower < deviceUpper) {
                text += english ? " After stopping at " + deviceUpper + "%, reconnecting still requires "
                        + deviceLower + "% or less and a safe temperature to resume."
                        : "到 " + deviceUpper + "% 停充后，即使拔线再接，也要降至 " + deviceLower + "% 或以下且满足温控才复充。";
            }
        }
        if (enabled != null && temperatureOverride)
            text += t(" 当前恢复温度带 r，允许越过电量下限，与此策略冲突。",
                    " The temperature override (r) conflicts with the resume level.");
        setTextIfChanged(cableHoldState, text);
        setTextIfChanged(cableHoldButton, on ? t("关闭跨插拔保持停充", "Disable hold on reconnect")
                : t("开启跨插拔保持停充", "Keep the hold on reconnect"));
        boolean canEnable = writable && !working && !temperatureOverride && protective.isEmpty();
        boolean available = !working && enabled != null && (on || canEnable);
        cableHoldButton.setEnabled(available);
        cableHoldButton.setAlpha(available ? 1f : 0.65f);
        cableHoldReload.setVisibility(on && (!loaded || update) ? View.VISIBLE : View.GONE);
        cableHoldReload.setEnabled(canEnable);
        setTextIfChanged(cableHoldReload, update ? t("更新保护插件并沿用已保存阶段", "Update plugin and keep this cycle")
                : t("重新载入并沿用已保存阶段", "Reload and keep this cycle"));
        manualResumeSwitch.setChecked(manualResume);
        boolean planned = !window.isEmpty();
        boolean topUp = canEnable && mayTopUp && !planned;
        setTextIfChanged(schedule, planned ? t("取消本轮预约", "Cancel top-up") : t("预约单次补电", "Schedule a top-up"));
        schedule.setEnabled(!working && (planned || topUp));
        setTextIfChanged(scheduleHint, planned
                ? t("已预约 ", "Scheduled · ") + window + t("。到原上限或窗口结束恢复巡航。", ". Ends at the limit or after one hour.")
                : t("等待回落时可选一个开始时间，届时温控允许才提前补电，窗口为 1 小时。",
                    "While on hold, schedule a one-hour top-up subject to thermal limits."));
        manualResumeSwitch.setEnabled(!working && (manualResume || topUp));
        String hint;
        if (!protective.isEmpty()) hint = protective;
        else if (manualResume) hint = english ? "Top up to " + deviceUpper + "%. Cancel to resume the hold."
                : "本次允许补到 " + deviceUpper + "%，到上限自动关闭。提前关闭会恢复等待下限。";
        else if (planned) hint = t("已预约补电。如需立即申请，请先取消预约。",
                "Cancel the scheduled window before requesting an immediate top-up.");
        else if (!on) hint = t("开启跨插拔保持后，可以在回落途中提前补一次电。",
                "Enable hold on reconnect to allow one-time top-ups during a hold.");
        else if (update) hint = t("请先更新保护插件。", "Update the protection plugin first.");
        else if (!loaded) hint = t("先重新载入巡航插件，再使用本次补电。", "Reload the plugin before topping up.");
        else if (level < 0) hint = t("尚未读到 ACC 控制使用的电量，请刷新后重试。", "Refresh to read the ACC battery level.");
        else if (state.driverTempTenths == null) hint = t("请刷新并核对驱动温度。", "Refresh to check the driver temperature.");
        else if (level >= deviceUpper) hint = t("驱动电量已到上限，回落到区间内后可手动补电。",
                "At the limit. A top-up is available after the level drops inside the range.");
        else if (temperatureOverride) hint = t("当前温度恢复规则与严格回落冲突。", "The temperature override conflicts with the hold.");
        else if (holding) hint = english ? "Top up to " + deviceUpper + "% under ACC thermal limits."
                : "提前补到原上限 " + deviceUpper + "%，全程沿用 ACC 温控。";
        else hint = t("当前已允许向上充电，无需提前补电。", "Regular charging is already allowed.");
        setTextIfChanged(manualResumeHint, hint);
    }

    void setTrip(boolean active, String status, boolean available) {
        if (!controlsReady) return;
        setTextIfChanged(tripButton, active ? t("取消本次出行目标", "Cancel trip target") : t("设置一次出行目标", "Set a trip target"));
        tripButton.setEnabled(!working && (active || available));
        setTextIfChanged(tripHint, status);
        if (active) {
            manualResumeSwitch.setEnabled(false);
            manualResumeHint.setText(t("结束本次出行目标后，可使用普通的提前补电。", "End the trip to use a regular top-up."));
            schedule.setEnabled(false);
            setTextIfChanged(scheduleHint, t("结束本次出行目标后，可预约按常规上限补电。", "End the trip to schedule a regular top-up."));
        }
    }

    private class Meter extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int level = -1, lower = -1, upper = -1;
        private float drawnLevel = -1;
        private final ValueAnimator fillAnimator = lightweight ? null : new ValueAnimator();
        Meter() {
            super(activity);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (fillAnimator == null) return;
            fillAnimator.setDuration(180);
            fillAnimator.addUpdateListener(animation -> {
                drawnLevel = (float) animation.getAnimatedValue();
                invalidate();
            });
        }
        void setLevel(int value) {
            if (value == level) return;
            if (fillAnimator != null) fillAnimator.cancel();
            level = value;
            if (fillAnimator != null && drawnLevel >= 0 && value >= 0 && isLaidOut() && UiMotion.enabled(this)) {
                fillAnimator.setFloatValues(drawnLevel, value);
                fillAnimator.start();
            } else {
                drawnLevel = value;
                invalidate();
            }
        }
        @Override protected void onDetachedFromWindow() {
            if (fillAnimator != null) fillAnimator.cancel();
            drawnLevel = level;
            super.onDetachedFromWindow();
        }
        void setMarks(int lower, int upper) {
            if (this.lower == lower && this.upper == upper) return;
            this.lower = lower;
            this.upper = upper;
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (lightweight) {
                float radius = dp(3);
                rect.set(0, dp(7), getWidth(), getHeight() - dp(7));
                paint.setColor(line);
                canvas.drawRoundRect(rect, radius, radius, paint);
                if (level > 0) {
                    rect.right = getWidth() * (level / 100f);
                    paint.setColor(accent);
                    canvas.drawRoundRect(rect, radius, radius, paint);
                }
            } else drawSegments(canvas);
            if (lower >= 0 && upper >= 0) {
                drawMark(canvas, lower, true);
                drawMark(canvas, upper, false);
            }
        }
        private void drawSegments(Canvas canvas) {
            int segments = 40;
            float space = dp(2);
            float unit = (getWidth() - space * (segments - 1)) / segments;
            if (unit <= 0) return;
            for (int i = 0; i < segments; i++) {
                float x = i * (unit + space);
                rect.set(x, dp(5), x + unit, getHeight() - dp(5));
                float fill = Math.min(1f, Math.max(0f, drawnLevel * segments / 100f - i));
                paint.setColor(fill == 1f ? accent : line);
                canvas.drawRoundRect(rect, dp(2), dp(2), paint);
                if (fill > 0 && fill < 1f) {
                    canvas.save();
                    canvas.clipRect(x, 0, x + unit * fill, getHeight());
                    paint.setColor(accent);
                    canvas.drawRoundRect(rect, dp(2), dp(2), paint);
                    canvas.restore();
                }
            }
        }
        private void drawMark(Canvas canvas, int percent, boolean dashed) {
            float x = Math.max(dp(1), Math.min(getWidth() - dp(1), percent / 100f * getWidth()));
            int end = getHeight() - dp(1);
            for (int y = dp(1); y < end; y += dashed ? dp(8) : getHeight()) {
                int bottom = dashed ? Math.min(y + dp(5), end) : end;
                paint.setColor(washed);
                paint.setStrokeWidth(dp(4));
                canvas.drawLine(x, y, x, bottom, paint);
                paint.setColor(dashed ? ink : color(0xff8f3300, 0xffffcb78));
                paint.setStrokeWidth(dp(2));
                canvas.drawLine(x, y, x, bottom, paint);
            }
        }
    }

    private LinearLayout card(int padding) {
        LinearLayout card = column();
        card.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        card.setBackground(shape(surface, Math.max(theme.radius, 21), 0));
        return card;
    }

    private Button actionButton(String title, int fill, int foreground) {
        Button button = new Button(activity);
        button.setText(title);
        button.setTextColor(foreground);
        button.setTextSize(15);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setAllCaps(false);
        button.setSingleLine(false);
        button.setMaxLines(Integer.MAX_VALUE);
        button.setEllipsize(null);
        button.setMinWidth(dp(48));
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(14), dp(6), dp(14), dp(6));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setBackground(actionSurface(fill, 22, 0x33888888));
        return button;
    }

    private TextView heading(String title, int size) {
        TextView heading = label(title, size, ink, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        return heading;
    }

    private TextView label(String text, int size, int color, boolean medium) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (medium) {
            view.setTypeface(theme.titleFace);
            view.setFontFeatureSettings("tnum");
        }
        return view;
    }

    private Drawable actionSurface(int fill, int radius, int ripple) {
        if (!lightweight) return new RippleDrawable(ColorStateList.valueOf(ripple), shape(fill, radius, 0), null);
        // Keep immediate pressed feedback and the platform keyboard focus highlight.
        int hint = dark ? 255 : 0;
        int pressed = Color.rgb((Color.red(fill) * 7 + hint) / 8,
                (Color.green(fill) * 7 + hint) / 8, (Color.blue(fill) * 7 + hint) / 8);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, shape(pressed, radius, 0));
        states.addState(new int[0], shape(fill, radius, 0));
        return states;
    }

    private GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(lightweight ? Math.min(11, radius) : radius));
        if (!lightweight && stroke != 0) shape.setStroke(Math.max(1, dp(.5f)), stroke);
        return shape;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }
    private LinearLayout row() { return new LinearLayout(activity); }

    // Measure the card's actual width, including in freeform windows or next to a cutout.
    // Use the rendered size of a 14sp label so Android's nonlinear font scaling is respected.
    private LinearLayout adaptiveRow(int minDp) {
        return new LinearLayout(activity) {
            private LinearLayout.LayoutParams[] horizontal;
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                float labelSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                        14, getResources().getDisplayMetrics());
                boolean stack = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                        && MeasureSpec.getSize(widthSpec) < minDp * labelSize / 14f;
                int orientation = stack ? VERTICAL : HORIZONTAL;
                if (getOrientation() != orientation) {
                    if (horizontal == null) {
                        horizontal = new LinearLayout.LayoutParams[getChildCount()];
                        for (int i = 0; i < horizontal.length; i++)
                            horizontal[i] = new LinearLayout.LayoutParams((LinearLayout.LayoutParams) getChildAt(i).getLayoutParams());
                    }
                    setOrientation(orientation);
                    for (int i = 0; i < horizontal.length; i++) {
                        View child = getChildAt(i);
                        boolean divider = child.getClass() == View.class;
                        LinearLayout.LayoutParams layout = stack
                                ? new LinearLayout.LayoutParams(MATCH, divider ? dp(1) : WRAP)
                                : new LinearLayout.LayoutParams(horizontal[i]);
                        if (stack && i > 0) layout.topMargin = dp(6);
                        child.setLayoutParams(layout);
                    }
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
    }
    private void gap(LinearLayout column, int size) {
        column.addView(new View(activity), new LinearLayout.LayoutParams(1, dp(size)));
    }
    private static LinearLayout.LayoutParams block() { return new LinearLayout.LayoutParams(MATCH, WRAP); }
    private static LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, WRAP, 1); }
    private int color(int light, int night) { return dark ? night : light; }
    private int dp(float raw) { return Math.round(raw * activity.getResources().getDisplayMetrics().density); }
    private static String display(String s) { return s == null || s.trim().isEmpty() ? "—" : s.trim(); }
}
