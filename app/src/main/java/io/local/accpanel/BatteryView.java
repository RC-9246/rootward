package io.local.accpanel;

import android.app.Activity;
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
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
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
        void apply(int lower, int upper);
        void guide();
        void history();
        void healthDetails();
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
    private final boolean dark;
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
    private View dashboardPage, controlsPage;
    private ScrollView shortWindowScroll;
    private Button dashboardTab, controlsTab, reload, diagnosticsButton, settingsButton, limitEntry;
    private boolean settingsExpanded;
    private Meter meter;
    private int deviceLower = -1, deviceUpper = -1;
    private PairEditor chargeEditor, temperatureEditor;
    private boolean writable, working;

    public BatteryView(Activity activity, Actions actions) {
        this(activity, actions, new ThemeHome.Readings());
    }

    public BatteryView(Activity activity, Actions actions, ThemeHome.Readings readings) {
        this.activity = activity;
        this.actions = actions;
        dark = (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        theme = ThemePack.load(activity, true);
        bg = theme.page; surface = theme.surface; ink = theme.ink; quiet = theme.muted;
        line = theme.rule; accent = theme.accent; washed = theme.soft;

        LinearLayout shell = column();
        shell.setBackgroundColor(bg);
        Configuration config = activity.getResources().getConfiguration();
        boolean shortWindow = config.screenHeightDp < 460 || config.fontScale >= 1.5f && config.screenHeightDp < 700;
        LinearLayout top = column();
        top.setPadding(dp(18), dp(8), dp(18), dp(10));
        LinearLayout header = adaptiveRow(210);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label(activity.getString(R.string.app_name), 26, ink, true), weight());
        reload = actionButton("刷新", washed, accent);
        reload.setContentDescription("刷新电池状态和 ACC 配置");
        reload.setOnClickListener(v -> actions.refresh());
        header.addView(reload);
        top.addView(header, block());
        gap(top, 8);
        LinearLayout switcher = row();
        switcher.setPadding(dp(3), dp(3), dp(3), dp(3));
        switcher.setBackground(shape(washed, 14, 0));
        dashboardTab = actionButton("仪表盘", washed, accent);
        controlsTab = actionButton("充电控制", washed, accent);
        configureTab(dashboardTab);
        configureTab(controlsTab);
        dashboardTab.setPadding(dp(4), dp(6), dp(4), dp(6));
        controlsTab.setPadding(dp(4), dp(6), dp(4), dp(6));
        dashboardTab.setOnClickListener(v -> selectPage(false));
        controlsTab.setOnClickListener(v -> selectPage(true));
        switcher.addView(dashboardTab, weight());
        switcher.addView(controlsTab, weight());
        top.addView(switcher, block());
        shell.addView(top, block());

        LinearLayout dashboard = column();
        themeHome = new ThemeHome(activity, theme, readings, true,
                "充电控制", this::openChargeControls, "查看趋势", actions::history, actions::healthDetails);
        dashboard.addView(themeHome, block());
        gap(dashboard, 12);
        addChargingRange(dashboard);
        gap(dashboard, 12);
        addVitals(dashboard);
        gap(dashboard, 12);
        addElectrical(dashboard);
        gap(dashboard, 8);
        addFooter(dashboard);
        dashboardPage = page(dashboard, shortWindow);
        LinearLayout controls = column();
        Button themePicker = actionButton("主题包", washed, accent);
        themePicker.setContentDescription("主题包，当前" + theme.design.label);
        themePicker.setOnClickListener(v -> ThemePack.choose(activity));
        controls.addView(themePicker, block());
        addControls(controls);
        Button profiles = actionButton("电量与温控方案", washed, accent);
        profiles.setOnClickListener(v -> actions.profiles());
        controls.addView(profiles, block());
        Button tools = actionButton("巡航检查与养护工具", washed, accent);
        tools.setOnClickListener(v -> actions.careTools());
        controls.addView(tools, block());
        Button advanced = actionButton("ACC 高级诊断", washed, accent);
        advanced.setOnClickListener(v -> actions.advanced());
        controls.addView(advanced, block());
        Button guide = actionButton("养护指南与初始设置", bg, accent);
        guide.setOnClickListener(v -> actions.guide());
        gap(controls, 8);
        controls.addView(guide, block());
        Button widgets = actionButton("添加桌面小组件", bg, accent);
        widgets.setOnClickListener(v -> io.local.rootward.shizuku.BatteryWidget.choose(activity,
                new String[] {"ACC 充电控制", "电池端功率"}, io.local.rootward.shizuku.AccWidget.class,
                io.local.rootward.shizuku.AccPowerWidget.class));
        controls.addView(widgets, block());
        Button module = actionButton("内置 ACC 模块", bg, accent);
        module.setOnClickListener(v -> actions.bundledAcc());
        controls.addView(module, block());
        controlsPage = page(controls, shortWindow);
        if (shortWindow) {
            shell.addView(dashboardPage, block());
            shell.addView(controlsPage, block());
            shortWindowScroll = new ScrollView(activity);
            shortWindowScroll.setBackgroundColor(bg);
            shortWindowScroll.setFillViewport(true);
            shortWindowScroll.addView(shell);
        } else {
            shell.addView(dashboardPage, new LinearLayout.LayoutParams(MATCH, 0, 1));
            shell.addView(controlsPage, new LinearLayout.LayoutParams(MATCH, 0, 1));
        }
        selectPage(false);
        root = shortWindow ? shortWindowScroll : shell;
        render("—", "正在读取", "—", "—", "—", "—", "正在读取", "—", "—", false, true);
    }

    boolean hasCurrentTheme() { return theme.design == ThemePack.selected(activity); }

    void updateThemeHome(int level, float temperature, String status, String diagnostic, String event) {
        themeHome.update(level < 0 ? Double.NaN : level, temperature, status, diagnostic, event);
    }

    private View page(LinearLayout content, boolean shortWindow) {
        content.setPadding(dp(18), dp(2), dp(18), dp(20));
        if (shortWindow) return content;
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content, new ScrollView.LayoutParams(MATCH, WRAP));
        return scroll;
    }

    private void selectPage(boolean controls) {
        if (controlsPage.getVisibility() == (controls ? View.VISIBLE : View.GONE)
                && dashboardPage.getVisibility() == (controls ? View.GONE : View.VISIBLE)) return;
        controlsPage.setVisibility(controls ? View.VISIBLE : View.GONE);
        dashboardPage.setVisibility(controls ? View.GONE : View.VISIBLE);
        controlsTab.setSelected(controls);
        dashboardTab.setSelected(!controls);
        if (root != null && root.isLaidOut()) UiMotion.enter(controls ? controlsPage : dashboardPage, controls ? 1 : -1);
    }

    View themeTransitionView() {
        return controlsPage.getVisibility() == View.VISIBLE ? controlsPage : themeHome;
    }

    private ScrollView activeScroll() {
        if (shortWindowScroll != null) return shortWindowScroll;
        return (ScrollView) (controlsPage.getVisibility() == View.VISIBLE ? controlsPage : dashboardPage);
    }

    void save(Bundle state) {
        state.putBoolean("controls", controlsPage.getVisibility() == View.VISIBLE);
        state.putBoolean("details", diagnostics.getVisibility() == View.VISIBLE);
        state.putBoolean("settings", settingsExpanded);
        state.putInt("scrollY", activeScroll().getScrollY());
        chargeEditor.saveDraft(state, "chargeDraft");
        temperatureEditor.saveDraft(state, "tempDraft");
    }

    void restore(Bundle state) {
        if (state == null) return;
        selectPage(state.getBoolean("controls"));
        settingsExpanded = state.getBoolean("settings");
        settingsButton.setText(settingsExpanded ? "收起完整设置" : "查看完整设置");
        if (state.getBoolean("details")) {
            diagnostics.setVisibility(View.VISIBLE);
            diagnosticsButton.setText("收起诊断");
        }
        chargeEditor.pendingDraft = state.getIntArray("chargeDraft");
        temperatureEditor.pendingDraft = state.getIntArray("tempDraft");
        ScrollView scroll = activeScroll();
        scroll.post(() -> scroll.scrollTo(0, state.getInt("scrollY")));
    }

    void openChargeControls() {
        selectPage(true);
        ScrollView active = activeScroll();
        active.post(() -> active.scrollTo(0, 0));
    }

    private void configureTab(Button button) {
        int[] selected = {android.R.attr.state_selected};
        int[] other = {};
        button.setTextColor(new ColorStateList(new int[][]{selected, other}, new int[]{accent, quiet}));
        StateListDrawable fills = new StateListDrawable();
        fills.addState(selected, shape(surface, 11, 0));
        fills.addState(other, shape(washed, 11, 0));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22888888),
                fills, null));
    }

    private void addChargingRange(LinearLayout body) {
        LinearLayout hero = column();
        hero.setPadding(dp(20), dp(18), dp(20), dp(18));
        hero.setBackground(shape(washed, theme.radius, 0));
        LinearLayout state = adaptiveRow(175);
        state.setGravity(Gravity.CENTER_VERTICAL);
        state.addView(heading("充电区间", 18), weight());
        charge = label("—", 13, ink, true);
        charge.setBackground(shape(surface, 12, 0));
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
        limitEntry = actionButton("上限  ›", surface, accent);
        limitEntry.setVisibility(View.GONE);
        limitEntry.setOnClickListener(v -> openChargeControls());
        foot.addView(limitEntry);
        hero.addView(foot, block());
        body.addView(hero, block());
    }

    private void addVitals(LinearLayout body) {
        LinearLayout panel = card(14);
        LinearLayout metrics = adaptiveRow(246);
        metrics.setBaselineAligned(false);
        temp = metric(metrics, "电池温度");
        dividerBetween(metrics);
        currentValue = metric(metrics, "电池电流");
        dividerBetween(metrics);
        condition = metric(metrics, "健康状态");
        panel.addView(metrics, block());
        body.addView(panel, block());
    }

    private void addElectrical(LinearLayout body) {
        LinearLayout panel = card(16);
        panel.addView(heading("供电流向", 19));
        gap(panel, 8);
        flowText = label("方向未知", 16, accent, true);
        flowText.setPadding(dp(12), dp(9), dp(12), dp(9));
        flowText.setBackground(shape(washed, 10, 0));
        panel.addView(flowText, block());
        gap(panel, 12);
        LinearLayout metrics = adaptiveRow(220);
        metrics.setBaselineAligned(false);
        voltageValue = metric(metrics, "电池端电压");
        dividerBetween(metrics);
        powerValue = metric(metrics, "电池端功率（估算）");
        panel.addView(metrics, block());
        body.addView(panel, block());
        gap(body, 12);
        LinearLayout explanation = card(16);
        LinearLayout heading = adaptiveRow(225);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(heading("当前充电策略", 19), weight());
        Button editPolicy = actionButton("调整策略", washed, accent);
        editPolicy.setOnClickListener(v -> openChargeControls());
        heading.addView(editPolicy);
        explanation.addView(heading, block());
        gap(explanation, 6);
        policyText = label("ACC 策略读取中", 15, quiet, false);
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
        panel.addView(heading("充电上限与回落", 21));
        gap(panel, 5);
        driver = label("—", 13, quiet, false);
        configured = label("—", 14, ink, false);
        panel.addView(driver, block());
        configured.setMaxLines(2);
        configured.setEllipsize(android.text.TextUtils.TruncateAt.END);
        panel.addView(configured, block());
        settingsButton = actionButton("查看完整设置", surface, accent);
        settingsButton.setVisibility(View.GONE);
        settingsButton.setOnClickListener(v -> {
            settingsExpanded = !settingsExpanded;
            UiMotion.resize(configured);
            configured.setMaxLines(settingsExpanded ? Integer.MAX_VALUE : 2);
            settingsButton.setText(settingsExpanded ? "收起完整设置" : "查看完整设置");
        });
        panel.addView(settingsButton);
        startDaemon = actionButton("启动 ACC 守护进程", washed, accent);
        startDaemon.setVisibility(View.GONE);
        startDaemon.setOnClickListener(v -> actions.startDaemon());
        panel.addView(startDaemon);
        gap(panel, 12);
        chargeEditor = new PairEditor(panel, false);
        gap(panel, 16);
        panel.addView(heading("跨插拔保持停充", 18), block());
        gap(panel, 4);
        cableHoldState = label("等待读取 ACC 配置。", 14, quiet, false);
        panel.addView(cableHoldState, block());
        gap(panel, 6);
        cableHoldButton = actionButton("开启跨插拔保持停充", washed, accent);
        cableHoldButton.setEnabled(false);
        cableHoldButton.setOnClickListener(v -> actions.toggleCableHold());
        panel.addView(cableHoldButton, block());
        cableHoldReload = actionButton("重新载入并沿用已保存阶段", washed, accent);
        cableHoldReload.setOnClickListener(v -> actions.reloadCableHold());
        cableHoldReload.setVisibility(View.GONE);
        panel.addView(cableHoldReload, block());
        gap(panel, 10);
        manualResumeSwitch = new Switch(activity);
        setTextIfChanged(manualResumeSwitch, "本次继续充电");
        manualResumeSwitch.setTextSize(17);
        manualResumeSwitch.setTextColor(ink);
        manualResumeSwitch.setMinHeight(dp(48));
        manualResumeSwitch.setOnClickListener(v -> actions.toggleManualResume());
        panel.addView(manualResumeSwitch, block());
        manualResumeHint = label("", 14, quiet, false);
        panel.addView(manualResumeHint, block());
        schedule = actionButton("预约单次补电", washed, accent);
        schedule.setOnClickListener(v -> actions.schedule());
        panel.addView(schedule, block());
        scheduleHint = label("", 14, quiet, false);
        panel.addView(scheduleHint, block());
        gap(panel, 12);
        tripButton = actionButton("设置一次出行目标", washed, accent);
        tripButton.setOnClickListener(v -> actions.trip());
        panel.addView(tripButton, block());
        tripHint = label("", 14, quiet, false);
        panel.addView(tripHint, block());
        body.addView(panel, block());

        gap(body, 12);
        LinearLayout thermal = card(16);
        thermal.addView(heading("温度保护", 21));
        gap(thermal, 5);
        thermalState = label("电池温度待获取", 14, accent, true);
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
        private final Button commit, preset;

        PairEditor(LinearLayout panel, boolean thermal) {
            this.thermal = thermal;
            unit = thermal ? "°C" : "%";
            presetLow = thermal ? 35 : 45;
            presetHigh = thermal ? 38 : 55;
            lower = presetLow;
            upper = presetHigh;
            highValue = valueLine(panel, thermal ? "暂停温度" : "停充上限");
            highBar = bar(panel, false);
            lowValue = valueLine(panel, thermal ? "恢复温度" : "自然回落幅度");
            lowBar = bar(panel, true);
            summary = label("", 14, quiet, false);
            if (!thermal) panel.addView(summary, block());
            gap(panel, 4);
            LinearLayout buttons = adaptiveRow(240);
            preset = actionButton(presetLow + "–" + presetHigh + unit + " 预设", washed, accent);
            preset.setContentDescription("将待应用区间设为 " + presetLow + " 至 " + presetHigh + unit);
            preset.setOnClickListener(v -> setDraft(presetLow, presetHigh));
            buttons.addView(preset);
            LinearLayout.LayoutParams commitSize = weight();
            commitSize.leftMargin = dp(8);
            commit = actionButton("应用区间", accent, color(Color.WHITE, 0xff173824));
            commit.setOnClickListener(v -> {
                if (writable && !working && hasChanges() && validDraft()) {
                    if (thermal) actions.onApplyTemperature(lower, upper);
                    else actions.apply(lower, upper);
                }
            });
            buttons.addView(commit, commitSize);
            panel.addView(buttons, block());
            setDraft(lower, upper);
        }

        private TextView valueLine(LinearLayout panel, String title) {
            LinearLayout row = adaptiveRow(215);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(label(title, 15, ink, true), weight());
            TextView number = label("—", 17, accent, true);
            row.addView(number);
            panel.addView(row, block());
            return number;
        }

        private ThresholdSlider bar(LinearLayout panel, boolean isLower) {
            String label = thermal ? (isLower ? "恢复温度" : "暂停温度")
                    : (isLower ? "自然回落幅度" : "停止充电上限");
            ThresholdSlider bar = new ThresholdSlider(activity, isLower ? 1 : (thermal ? 35 : 6),
                    thermal ? (isLower ? 49 : 50) : (isLower ? 95 : 100), label,
                    thermal ? "°C" : (isLower ? " 个百分点" : "%"));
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
            String prefix = "当前电池温度  " + latestTemp;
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
                String position = t >= high ? "已达暂停阈值"
                        : t <= low ? "已降至恢复阈值以内" : "位于两阈值之间";
                String context = hasChanges() ? "按预览设置" : "按当前设置";
                setTextIfChanged(thermalState, prefix + "  ·  " + context + "，" + position);
            } catch (NumberFormatException ignored) {
                setTextIfChanged(thermalState, prefix);
            }
        }

        private boolean fitsSliders() {
            return thermal ? lower >= 1 && lower <= 49 && upper >= 35 && upper <= 50
                    : lower >= 5 && lower < upper && upper <= 100;
        }
        private boolean validDraft() { return fitsSliders() && lower < upper; }
        private boolean hasChanges() {
            return savedLower == null || savedUpper == null || savedLower != lower || savedUpper != upper;
        }

        void update() {
            boolean editing = writable && !working;
            boolean active = editing && validDraft() && hasChanges();
            boolean showDraft = writable || (working && savedLower != null);
            String lowDisplay = thermal ? lower + unit : (upper - lower) + " 个百分点";
            setTextIfChanged(lowValue, showDraft ? lowDisplay : "—");
            if (thermal) updateThermalState(showDraft);
            else setTextIfChanged(summary, showDraft ? "恢复电量设为 " + lower + "%。" : "恢复电量待 ACC 回读。");
            setTextIfChanged(highValue, showDraft ? upper + unit : "—");
            boolean slidersVisible = showDraft && fitsSliders();
            lowBar.setVisibility(slidersVisible ? View.VISIBLE : View.INVISIBLE);
            highBar.setVisibility(slidersVisible ? View.VISIBLE : View.INVISIBLE);
            commit.setEnabled(active);
            commit.setAlpha(active ? 1f : 0.65f);
            preset.setEnabled(editing);
            preset.setAlpha(editing ? 1f : 0.65f);
            lowBar.setEnabled(editing);
            highBar.setEnabled(editing);
            String title = thermal ? "应用温控" : "应用区间";
            if (working) title = "处理中";
            else if (!writable) title = "仅可查看";
            else if (!fitsSliders()) title = "超出可编辑范围";
            else if (!validDraft()) title = "下限须小于上限";
            else if (!hasChanges()) title = "已应用";
            setTextIfChanged(commit, title);
        }
    }

    private void addFooter(LinearLayout body) {
        LinearLayout footer = row();
        Button guide = actionButton("养护指南", bg, accent);
        guide.setOnClickListener(v -> actions.guide());
        diagnosticsButton = actionButton("展开诊断", bg, quiet);
        diagnostics = label("", 13, quiet, false);
        diagnostics.setTypeface(Typeface.MONOSPACE);
        diagnostics.setTextIsSelectable(true);
        diagnostics.setBackground(shape(surface, 12, line));
        diagnostics.setPadding(dp(14), dp(14), dp(14), dp(14));
        diagnostics.setVisibility(View.GONE);
        diagnosticsButton.setOnClickListener(v -> {
            boolean show = diagnostics.getVisibility() != View.VISIBLE;
            UiMotion.disclose(diagnostics, show);
            diagnosticsButton.setText(show ? "收起诊断" : "展开诊断");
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
        setTextIfChanged(supply, "电源  ·  " + display(power));
        latestTemp = display(temperature);
        setTextIfChanged(temp, latestTemp);
        setTextIfChanged(currentValue, display(current));
        setTextIfChanged(condition, display(health));
        setTextIfChanged(driver, display(controller));
        String config = display(settings);
        setTextIfChanged(configured, config);
        boolean longConfig = config.length() > 38 || config.split("\\n", -1).length > 2;
        settingsButton.setVisibility(longConfig ? View.VISIBLE : View.GONE);
        int lines = longConfig && !settingsExpanded ? 2 : Integer.MAX_VALUE;
        if (configured.getMaxLines() != lines) configured.setMaxLines(lines);
        setTextIfChanged(diagnostics, display(details));
        writable = canApply;
        working = busy;
        boolean markersAvailable = canApply && deviceLower >= 0 && deviceLower < deviceUpper && deviceUpper <= 100;
        if (markersAvailable) {
            meter.setMarks(deviceLower, deviceUpper);
            setTextIfChanged(markLegend, "虚线  " + deviceLower + "% 恢复    ·    实线  " + deviceUpper + "% 停充");
            setTextIfChanged(limitEntry, "上限 " + deviceUpper + "%  ›");
            limitEntry.setContentDescription("停充上限 " + deviceUpper + "%，打开充电控制");
        } else {
            meter.setMarks(-1, -1);
        }
        markLegend.setVisibility(markersAvailable ? View.VISIBLE : View.GONE);
        limitEntry.setVisibility(markersAvailable ? View.VISIBLE : View.GONE);
        reload.setEnabled(!busy);
        reload.setText(busy ? "处理中" : "刷新");
        chargeEditor.update();
        temperatureEditor.update();
    }

    public void setThresholds(int lower, int upper) {
        deviceLower = lower;
        deviceUpper = upper;
        chargeEditor.setSaved(lower, upper);
    }

    public void setTemperatures(int resume, int pause) { temperatureEditor.setSaved(resume, pause); }

    public void setDaemonStopped(boolean stopped) {
        startDaemon.setVisibility(stopped ? View.VISIBLE : View.GONE);
        startDaemon.setEnabled(stopped && !working);
    }

    public void setCableHold(Boolean enabled, boolean loaded, boolean holding, boolean temperatureOverridesCapacity,
                             boolean manualResume, int level, String checked, String window) {
        boolean on = Boolean.TRUE.equals(enabled);
        String text;
        if (enabled == null) {
            text = "尚未读到兼容的 ACC 插件环境。";
        } else if (on) {
            text = "读取于 " + checked + " · " + (loaded ? "插件已载入" : "插件尚未在当前守护进程中载入")
                    + "。已保存阶段：" + (manualResume ? "本次提前补至原上限。" : holding ? "等恢复下限。" : "允许充向上限。");
        } else {
            text = "已关闭。开启会安装归根的 ACC 插件并重启 ACC 守护进程。";
            if (deviceLower >= 0 && deviceUpper <= 100 && deviceLower < deviceUpper)
                text += "到 " + deviceUpper + "% 停充后，即使拔线再接，也要降至 " + deviceLower
                        + "% 或以下且满足温控才复充。";
        }
        if (enabled != null && temperatureOverridesCapacity)
            text += " 当前恢复温度带 r，允许越过电量下限，与此策略冲突。";
        setTextIfChanged(cableHoldState, text);
        setTextIfChanged(cableHoldButton, on ? "关闭跨插拔保持停充" : "开启跨插拔保持停充");
        boolean canEnable = writable && !working && !temperatureOverridesCapacity;
        boolean available = !working && enabled != null && (on || canEnable);
        cableHoldButton.setEnabled(available);
        cableHoldButton.setAlpha(available ? 1f : 0.65f);
        cableHoldReload.setVisibility(on && !loaded ? View.VISIBLE : View.GONE);
        cableHoldReload.setEnabled(canEnable);
        manualResumeSwitch.setChecked(manualResume);
        boolean inBand = level > deviceLower && level < deviceUpper;
        boolean planned = !window.isEmpty();
        schedule.setText(planned ? "取消本轮预约" : "预约单次补电");
        schedule.setEnabled(!working && (planned || (canEnable && on && loaded && holding && inBand)));
        setTextIfChanged(scheduleHint, planned ? "已预约 " + window + "。到原上限或窗口结束恢复巡航。"
                : "等待回落时可选一个开始时间，届时温控允许才提前补电，窗口为 1 小时。");
        manualResumeSwitch.setEnabled(!working && (manualResume || (canEnable && on && loaded && holding && inBand)));
        String hint;
        if (manualResume) hint = "本次允许补到 " + deviceUpper + "%，到上限自动关闭。提前关闭会恢复等待下限。";
        else if (!on) hint = "开启跨插拔保持后，可以在回落途中提前补一次电。";
        else if (!loaded) hint = "先重新载入巡航插件，再使用本次补电。";
        else if (level < 0) hint = "尚未读到 ACC 控制使用的电量，请刷新后重试。";
        else if (level >= deviceUpper) hint = "驱动电量已到上限，回落到区间内后可手动补电。";
        else if (temperatureOverridesCapacity) hint = "当前温度恢复规则与严格回落冲突。";
        else if (holding) hint = "提前补到原上限 " + deviceUpper + "%，全程沿用 ACC 温控。";
        else hint = "当前已允许向上充电，无需提前补电。";
        manualResumeHint.setText(hint);
    }

    void setTrip(boolean active, String status, boolean available) {
        tripButton.setText(active ? "取消本次出行目标" : "设置一次出行目标");
        tripButton.setEnabled(!working && (active || available));
        tripHint.setText(status);
        if (active) {
            manualResumeSwitch.setEnabled(false);
            manualResumeHint.setText("结束本次出行目标后，可使用普通的提前补电。");
            schedule.setEnabled(false);
            setTextIfChanged(scheduleHint, "结束本次出行目标后，可预约按常规上限补电。");
        }
    }

    private class Meter extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int level = -1, lower = -1, upper = -1;
        private float drawnLevel = -1;
        private final ValueAnimator fillAnimator = new ValueAnimator();
        Meter() {
            super(activity);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            fillAnimator.setDuration(180);
            fillAnimator.addUpdateListener(animation -> {
                drawnLevel = (float) animation.getAnimatedValue();
                invalidate();
            });
        }
        void setLevel(int value) {
            if (value == level) return;
            fillAnimator.cancel();
            level = value;
            if (drawnLevel >= 0 && value >= 0 && isLaidOut() && UiMotion.enabled(this)) {
                fillAnimator.setFloatValues(drawnLevel, value);
                fillAnimator.start();
            } else {
                drawnLevel = value;
                invalidate();
            }
        }
        @Override protected void onDetachedFromWindow() {
            fillAnimator.cancel();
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
            if (lower >= 0 && upper >= 0) {
                drawMark(canvas, lower, true);
                drawMark(canvas, upper, false);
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
                paint.setColor(dashed ? Color.WHITE : 0xffffcb78);
                paint.setStrokeWidth(dp(2));
                canvas.drawLine(x, y, x, bottom, paint);
            }
        }
    }

    private LinearLayout card(int padding) {
        LinearLayout card = column();
        card.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        card.setBackground(shape(surface, theme.radius, line));
        return card;
    }

    private Button actionButton(String title, int fill, int foreground) {
        Button button = new Button(activity);
        button.setText(title);
        button.setTextColor(foreground);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setAllCaps(false);
        button.setSingleLine(false);
        button.setMaxLines(Integer.MAX_VALUE);
        button.setEllipsize(null);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(14), dp(6), dp(14), dp(6));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888888),
                shape(fill, 12, 0), null));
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
        if (medium) view.setTypeface(theme.titleFace);
        return view;
    }

    private GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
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
