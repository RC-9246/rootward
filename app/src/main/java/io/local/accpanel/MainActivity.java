package io.local.accpanel;

import io.github.rootleaf.ui.PerformanceMode;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Insets;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import io.github.rootleaf.ui.CareLanguage;
import io.local.rootward.shizuku.CarePlannerActivity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements io.github.rootleaf.ui.ThemePack.Launcher, BatteryView.Actions, io.github.rootleaf.ui.ThemePack.Host {
    private static final int READ = 0, CAPACITY = 1, TEMPERATURE = 2, CABLE_HOLD = 3, READ_PHASE = 4, MANUAL_RESUME = 5, START_DAEMON = 6, SCHEDULE = 7, PROFILE = 8, TRIP = 9;
    private static final long SAMPLE_INTERVAL_MS = 10_000;
    private static final long CONTROL_REFRESH_MS = 60_000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    // A recreated activity queues its fresh read behind any write already submitted by the old one.
    static final ExecutorService ACC_WORK = Executors.newSingleThreadExecutor();
    private History history;
    private final Runnable sampleAgain = new Runnable() {
        @Override public void run() {
            if (state != null && state.tripUntil > 0 && state.snapshotMillis / 1000 < state.tripUntil
                    && System.currentTimeMillis() / 1000 >= state.tripUntil) refreshPhase = true;
            if (state != null && !busy && !readingPhase
                    && (refreshPhase || SystemClock.elapsedRealtime() - lastControlRead >= CONTROL_REFRESH_MS)) {
                refreshPhase = false;
                MainActivity.this.run(READ_PHASE, 0, 0);
            }
            int oldLevel = batteryLevel, oldPlug = plugged;
            sample();
            if (state != null && Boolean.TRUE.equals(state.cableHold)
                    && (oldPlug != plugged || thresholdBand(oldLevel) != thresholdBand(batteryLevel)))
                refreshPhase = true;
            handler.postDelayed(this, SAMPLE_INTERVAL_MS);
        }
    };
    private boolean listening;
    private final Runnable displayChange = () -> {
        if (!listening) return;
        // Refresh only Android telemetry. Never invoke the ACC backend on a broadcast.
        int oldPlug = this.plugged, oldLevel = this.batteryLevel;
        sample(true, false);
        if (this.state != null && Boolean.TRUE.equals(this.state.cableHold)
                && (oldPlug != this.plugged || thresholdBand(oldLevel) != thresholdBand(this.batteryLevel)))
            this.refreshPhase = true;
    };
    private final android.content.BroadcastReceiver batteryChanged = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (isInitialStickyBroadcast() || !Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) return;
            // Merge voltage/current-only changes into the existing periodic sample.
            int raw=intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale=intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0);
            int level=raw>=0 && scale>0 && raw<=scale ? Math.round(100f*raw/scale) : -1;
            int temp=intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
            if (intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)
                    && level==batteryLevel && !Float.isNaN(cellTemperature) && temp==Math.round(cellTemperature*10f)
                    && intent.getIntExtra(BatteryManager.EXTRA_HEALTH,-1)==batteryHealth
                    && intent.getIntExtra(BatteryManager.EXTRA_STATUS,-1)==chargeStatus
                    && intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1)==plugged) return;
            handler.removeCallbacks(displayChange);
            handler.post(displayChange);
        }
    };
    private BatteryView ui;
    private BatteryManager battery;
    private AccBackend.State state;
    private boolean busy, firstStart = true;
    private boolean refreshPhase, readingPhase;
    private long lastControlRead;
    private String problem = "", problemDetail = "", checked = "";
    private String percent = "—", charging = "未知", power = "未知", temperature = "—", current = "—", health = "未知";
    private String voltage = "—";
    private String batteryWatts = "—";
    private int batteryLevel = -1, plugged = -1, chargeStatus = BatteryManager.BATTERY_STATUS_UNKNOWN;
    private float cellTemperature = Float.NaN;
    private int batteryHealth = BatteryManager.BATTERY_HEALTH_UNKNOWN;
    private boolean english;

    private String t(String zh, String en) { return english ? en : zh; }

    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        battery = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
        History retained = (History) getLastNonConfigurationInstance();
        history = retained != null ? retained : new History();
        buildInterface(bundle);
        if (RootAlarm.enabled(this) || io.local.rootward.shizuku.RootSampling.recording(this))
            io.local.rootward.shizuku.RootSampling.update(this);
        sample(false);
        // Coexisting previews must never prompt for root merely by opening the app.
        if (preview()) render();
        else run(READ, 0, 0);
        if (bundle == null) {
            String action=getIntent().getAction();
            handleWidget(getIntent());
            if (action==null || Intent.ACTION_MAIN.equals(action)) PerformanceMode.offer(this);
        }
    }

    @Override public View onInterfaceThemeChanged() {
        Bundle displayState = new Bundle();
        ui.save(displayState);
        buildInterface(displayState);
        render();
        return ui.themeTransitionView();
    }

    private void buildInterface(Bundle bundle) {
        english = CareLanguage.english(this);
        ui = new BatteryView(this, this, history.homeReadings);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            ui.root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
        } else {
            int page = io.github.rootleaf.ui.ThemePack.load(this, true).page;
            getWindow().setStatusBarColor(page);
            // Day mode sets dark navigation icons in values-v27. Earlier releases
            // keep the dark bar supplied by the base theme for legible white icons.
            if (Build.VERSION.SDK_INT >= 27) getWindow().setNavigationBarColor(page);
        }
        setContentView(ui.root);
        // Bind the snapshot before restoring drafts. A matching draft must survive a
        // theme switch, but must never overwrite changed device limits.
        if (state != null) {
            ui.setThresholds(state.lower, state.upper);
            ui.setTemperatures(state.resumeTemp, state.maxTemp);
        }
        ui.restore(bundle);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleWidget(intent);
    }

    private void handleWidget(Intent intent) {
        String action = intent.getAction();
        if (io.local.rootward.shizuku.AccWidget.CONTROLS.equals(action)) {
            intent.setAction(null);
            ui.openChargeControls();
        } else if (io.local.rootward.shizuku.BatteryWidget.ANALYSIS.equals(action)) {
            intent.setAction(null);
            RootTools.analysis(this);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        ui.save(state);
    }

    @Override protected void onStart() {
        super.onStart();
        if (!ui.hasCurrentTheme()) onInterfaceThemeChanged();
        try {
            IntentFilter changes=new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(batteryChanged,changes,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(batteryChanged,changes);
            listening=true;
        } catch (RuntimeException ignored) { listening=false; } // periodic polling remains active
        if (firstStart) {
            firstStart = false;
            handler.postDelayed(sampleAgain, SAMPLE_INTERVAL_MS);
        } else {
            refreshPhase = state != null;
            sampleAgain.run();
        }
    }

    @Override protected void onStop() {
        if (listening) unregisterReceiver(batteryChanged);
        listening=false;
        handler.removeCallbacks(displayChange);
        handler.removeCallbacks(sampleAgain);
        super.onStop();
    }

    @Override public Object onRetainNonConfigurationInstance() { return history; }

    @Override public void bindControls() {
        if (state != null) {
            ui.setThresholds(state.lower, state.upper);
            ui.setTemperatures(state.resumeTemp, state.maxTemp);
        }
        render();
    }

    private void sample() { sample(true); }

    private void sample(boolean display) { sample(display, true); }
    private void sample(boolean display, boolean record) {
        Intent b;
        try {
            b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (RuntimeException unavailable) {
            b = null;
        }
        int level = -1, mv = 0;
        float t = Float.NaN, ma = Float.NaN;
        plugged = -1;
        chargeStatus = BatteryManager.BATTERY_STATUS_UNKNOWN;
        boolean present = b != null && b.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true);
        if (b != null) plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
        if (present) {
            int raw = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 0);
            if (raw >= 0 && scale > 0 && raw <= scale) level = Math.round(100f * raw / scale);
            int tenths = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            if (io.local.rootward.analysis.TemperatureReading.valid(tenths)) t = tenths / 10f;
            mv = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            chargeStatus = b.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            batteryHealth = b.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN);
        } else batteryHealth = BatteryManager.BATTERY_HEALTH_UNKNOWN;
        health = condition(batteryHealth);
        if (present && battery != null) {
            try {
                int ua = io.local.rootward.analysis.BatteryProperties.read(battery, BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (ua != Integer.MIN_VALUE) ma = ua / 1000f;
            } catch (RuntimeException unavailable) {
                // Keep other measurements. A missing current has no inferred power.
            }
        }
        batteryLevel = level;
        cellTemperature = t;
        charging = AccHomeSummary.observedStatus(plugged, chargeStatus, english);
        power = source(plugged);
        voltage = mv > 0 ? String.format(Locale.ROOT, "%.3f V", mv / 1000f) : "—";
        batteryWatts = mv > 0 && !Float.isNaN(ma)
                ? String.format(Locale.ROOT, "%.2f W", Math.abs(ma) * mv / 1_000_000d) : "—";
        percent = level < 0 ? "—" : String.valueOf(level);
        temperature = Float.isNaN(t) ? "—" : String.format(Locale.ROOT, "%.1f °C", t);
        current = Float.isNaN(ma) ? "—" : String.format(Locale.ROOT, "%+.0f mA", ma);
        if (record) history.add(System.currentTimeMillis(), level, t, ma);
        if (display) render();
    }

    private String source(int code) {
        switch (code) {
            case 0: return t("使用电池", "On battery");
            case BatteryManager.BATTERY_PLUGGED_AC: return t("电源适配器", "AC adapter");
            case BatteryManager.BATTERY_PLUGGED_USB: return "USB";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS: return t("无线充电", "Wireless");
            case BatteryManager.BATTERY_PLUGGED_DOCK: return t("底座供电", "Dock");
            default: return t("未知", "Unknown");
        }
    }

    private String condition(int code) {
        switch (code) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return t("正常", "Good");
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return t("过热", "Overheating");
            case BatteryManager.BATTERY_HEALTH_COLD: return t("过冷", "Too cold");
            case BatteryManager.BATTERY_HEALTH_DEAD: return t("失效", "Dead");
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return t("过压", "Overvoltage");
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return t("故障", "Fault");
            default: return t("未知", "Unknown");
        }
    }

    private boolean canWrite() {
        return state != null && StrictHold.VERSION.equals(state.version)
                && state.lower >= 0 && state.lower < state.upper && state.upper <= 100
                && "运行中".equals(state.daemon) && !"frozen".equals(state.freezer);
    }

    private int thresholdBand(int level) {
        if (level < 0) return -1;
        if (state.tripTarget > 0 && level >= state.tripTarget) return 3;
        if (level <= state.lower) return 0;
        return level >= state.upper ? 2 : 1;
    }

    private String powerFlow() {
        if (plugged < 0) return t("供电来源未知", "Unknown power source");
        if (plugged == 0) return t("电池 → 手机", "Battery → phone");
        switch (chargeStatus) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return t("外部电源 → 手机与电池", "External power → phone and battery");
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return t("外部电源已连接 · 电池正在放电", "Plugged in · Battery discharging");
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return t("外部电源已连接 · 电池未充电", "Plugged in · Battery idle");
            case BatteryManager.BATTERY_STATUS_FULL: return t("外部电源已连接 · 电池已充满", "Plugged in · Battery full");
            default: return t("外部电源已连接 · 充电状态未知", "Plugged in · Charge status unknown");
        }
    }

    private String policyDescription() {
        String protective = AccHomeSummary.protection(state, batteryHealth, cellTemperature, english);
        if (!protective.isEmpty()) return protective;
        if (preview() && state == null && !busy)
            return t("预览版正在显示系统读数。点「刷新」可请求 root 读取 ACC。",
                    "Showing Android readings. Tap Refresh to request root and read ACC.");
        if (state == null) return busy ? t("正在向 ACC 读取充电上限和恢复条件。", "Reading stop and resume conditions from ACC.")
                : t("在 root 管理器中授权「归根」后，点「刷新」查看充电策略。",
                        "Grant Rootward access in your root manager, then refresh to read the charging policy.");
        if ("frozen".equals(state.freezer)) return t("系统已冻结 ACC。请打开「巡航检查与养护工具」核对并恢复。", "ACC is frozen. Open Rule checks and care tools to inspect it.");
        if (!"运行中".equals(state.daemon)) return english ? "ACC daemon " + daemonStatus() + ". Saved limits may be inactive."
                : "ACC 守护进程状态为「" + state.daemon + "」。已保存的阈值可能尚未执行。";
        if (state.upper > 100 || state.lower > 100) return t("ACC 现有阈值为 ", "ACC limits · ") + range();
        if (state.tripTarget > 0) return tripStatus();
        if (plugged == 0) return english ? "On battery. Stop at " + state.upper + "% and resume at " + state.lower + "%."
                : "正在使用电池。上限为 " + state.upper + "%，恢复电量设为 " + state.lower + "%。";
        if (plugged > 0 && batteryLevel >= state.upper && chargeStatus == BatteryManager.BATTERY_STATUS_CHARGING)
            return english ? "Android still reports charging at or above the " + state.upper + "% limit."
                    : "Android 电量已达到 " + state.upper + "% 且仍报告充电中。";
        if (plugged > 0 && chargeStatus == BatteryManager.BATTERY_STATUS_CHARGING)
            return english ? "Android reports charging. The stop limit is " + state.upper + "%."
                    : "Android 报告正在充电。配置的停充上限为 " + state.upper + "%。";
        if (plugged > 0 && chargeStatus == BatteryManager.BATTERY_STATUS_NOT_CHARGING) {
            if (state.resumeOverridesCapacity)
                return t("Android 报告未充电。恢复温度带 r，达到该温度时 ACC 可越过电量下限。", "Android reports no charging. The ACC temperature override (r) can resume charging before the lower limit.");
            return english ? "Android reports no charging. Stop at " + state.upper + "% and resume at " + state.lower + "%."
                    : "Android 报告未充电。停充上限为 " + state.upper + "%，恢复电量设为 " + state.lower + "%。";
        }
        return english ? "Stop at " + state.upper + "% and resume at " + state.lower + "%."
                : "停充上限为 " + state.upper + "%，恢复电量设为 " + state.lower + "%。";
    }

    private String daemonStatus() {
        if ("frozen".equals(state.freezer)) return t("已冻结", "frozen");
        if (!english) return state.daemon;
        if ("运行中".equals(state.daemon)) return "running";
        if ("已停止".equals(state.daemon)) return "stopped";
        return "unknown";
    }

    private String range() {
        return english ? state.capacityRange().replace("（超出电量范围）", " (out of range)") : state.capacityRange();
    }

    private String driverStatus() {
        if (state.driverStatus == null) return t("状态未知", "Unknown state");
        if (!english) return state.driverStatus;
        switch (state.driverStatus) {
            case "充电中": return "Charging";
            case "放电中": return "Discharging";
            case "未充电": return "Not charging";
            case "已满": return "Full";
            case "Idle（空闲）": return "Idle";
            default: return "Unknown state";
        }
    }

    private void render() {
        String driver = "ACC · " + (busy ? t("正在读取手机配置", "Reading settings") : t("未连接", "Disconnected"));
        String settings = busy ? t("正在等待 ACC 响应…", "Waiting for ACC…")
                : t("授权 root 并启用 ACC 后，点「刷新」读取配置。", "Grant root access, enable ACC and refresh.");
        if (preview() && !busy && state == null)
            settings = t("正式版与预览版共用 ACC，请只用一个版本控充。",
                    "Both versions share ACC. Use only one for charge control.");
        String details = Build.MODEL + " · Android " + Build.VERSION.RELEASE + t("\n系统报告电压 ", "\nAndroid voltage ") + voltage
                + t("\n状态、温度和电流来自 Android。功率取上报电流与电压乘积的绝对值，双电芯的传感器口径可能与整包不同。适配器输入功率未知。健康状态为系统分类。",
                    "\nAndroid supplies status, temperature, current and health. Battery power is the magnitude of voltage × net current. Dual-cell sensors may report only part of the pack. Charger input is unknown.");
        if (state != null) {
            driver = "ACC " + state.version + t(" · 守护进程", " · Daemon ") + daemonStatus();
            if (state.processedAt > 0) driver += t(" · 最近处理 ", " · Last processed ")
                    + new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(state.processedAt));
            settings = t("设备设置   ", "Device limits   ") + range() + "  ·  "
                    + state.resumeTemp + "–" + state.maxTemp + " °C";
            if (!canWrite()) settings += t("\n此配置仅供查看。请检查 ACC 守护进程及控制单位。",
                    "\nRead only. Check the ACC daemon and the units used for charge limits.");
            String usb = state.usbOnline == null ? t("未知", "Unknown") : state.usbOnline == 1 ? t("在线", "Online") : t("离线", "Offline");
            details += t("\n\n读取于 ", "\n\nRead at ") + checked + t("\nUSB 硬件状态（读取时） ", "\nUSB at readback ") + usb
                    + t("\n驱动报告的电池循环次数 ", "\nDriver cycle count ") + (state.cycleCount == null ? t("未知", "Unknown") : state.cycleCount)
                    + "\n" + state.settings;
        }
        if (!problem.isEmpty()) {
            settings = problem;
            details += "\n\n" + problem;
            if (!problemDetail.isEmpty()) details += "\n" + problemDetail;
        }
        ui.render(percent, charging, power, temperature, current, health, driver,
                settings, details, canWrite(), busy);
        int controlLevel = state == null || state.driverLevel == null ? -1 : state.driverLevel;
        ui.setDaemonStopped(state != null && StrictHold.VERSION.equals(state.version)
                && !"frozen".equals(state.freezer) && "已停止".equals(state.daemon));
        String window = state == null || state.scheduledAt == 0 ? "" : scheduleWindow(state.scheduledAt);
        String protective = currentWarning();
        String warning = protective;
        if (warning.isEmpty() && state != null && !StrictHold.VERSION.equals(state.version))
            warning = t("未识别的 ACC 版本。当前仅能查看，无法更改配置。", "Unknown ACC version. Controls are read only.");
        if (warning.isEmpty() && !problem.isEmpty() && problem.startsWith(t("写入", "Write")))
            warning = problem;
        ui.setWarning(warning);
        ui.setCableHold(state, checked, window, protective, batteryLevel >= 0
                && AccHomeSummary.mayTopUp(state, batteryHealth, cellTemperature));
        boolean tripActive = state != null && state.tripTarget > 0;
        String reason = tripUnavailable();
        String tripHint = tripActive ? tripStatus() : reason;
        if (tripHint == null) tripHint = english
                ? "Regular limit " + state.upper + "%. Confirm a separate target and time limit for this trip."
                : "常规上限 " + state.upper + "%。需要更多出行电量时，可单独确认本次目标和最长时长。";
        ui.setTrip(tripActive, tripHint, reason == null);
        String policy = policyDescription();
        if (state != null) {
            String driverLevel = controlLevel < 0 ? t("未知", "Unknown") : controlLevel + "%";
            String driverTemp = state.driverTempTenths == null ? t("温度未知", "No temperature")
                    : String.format(Locale.ROOT, "%.1f °C", state.driverTempTenths / 10f);
            policy += "\n" + checked + t(" 驱动回读 · ", " Driver · ") + driverLevel + " · " + driverTemp + " · " + driverStatus();
        }
        if (state != null && !tripActive && Boolean.TRUE.equals(state.cableHold)) {
            String phase = state.manualResume ? t("本次提前补至原上限", "Top up to the usual limit")
                    : state.holding ? t("等待恢复下限", "Waiting for the resume level") : t("允许充向上限", "Normal charge cycle");
            policy += "\n" + checked + t(" 读回 · ", " Saved phase · ") + phase
                    + (state.holdLoaded ? "" : t("（阶段已保存，插件待载入）", " (plugin pending)"));
        }
        if (!window.isEmpty()) policy += t("\n预约补电窗口  ", "\nScheduled window  ") + window
                + t("，温控允许时可提前补电。", " · Subject to thermal limits.");
        ui.setElectrical(voltage, batteryWatts, powerFlow(), policy);
        String entry = state == null ? t("尚无 ACC 驱动回读", "No ACC readback yet") : checked + "  " + driver;
        ui.updateThemeHome(batteryLevel, cellTemperature, charging + " · " + policy,
                t("系统电流  ", "Current  ") + current + t("    电池端功率  ", "    Battery power  ") + batteryWatts + "\n" + driver, entry);
        ui.showChargingOverview(state, plugged, chargeStatus, batteryLevel, cellTemperature, busy || readingPhase, batteryHealth);
    }

    private String tripUnavailable() {
        if (state == null) return t("需要 root 权限，并先读回兼容的 ACC 配置。", "Root access and a compatible ACC readback are required.");
        if (!canWrite()) return t("需要运行中的 ACC 和按百分比控制的电量区间。", "Use a running ACC daemon with percentage limits.");
        if (!Boolean.TRUE.equals(state.cableHold)) return t("先开启跨插拔保持停充，再设置出行目标。", "Enable hold on reconnect before setting a trip target.");
        if (!state.holdLoaded) return t("请先重新载入巡航插件。", "Reload the hold plugin first.");
        if (state.resumeOverridesCapacity) return t("请先核对带 r 的恢复温度规则，它与跨插拔巡航冲突。", "Check the temperature override (r). It conflicts with hold on reconnect.");
        if (state.holdUpdate) return t("请先更新保护插件。", "Update the protection plugin first.");
        String protective = AccHomeSummary.protection(state, batteryHealth, cellTemperature, english);
        if (!protective.isEmpty()) return protective;
        if (state.manualResume || state.scheduledAt > 0) return t("请先关闭本次继续充电或取消本轮预约。", "End the one-time top-up or cancel the scheduled window first.");
        if (batteryLevel < 0 || state.driverLevel == null || state.driverTempTenths == null) return t("需要同时读到驱动电量和温度，请刷新后重试。", "Refresh to read the driver level and temperature.");
        if (state.driverLevel >= 100) return t("驱动电量已满。电量低于目标后可设置本次出行。", "Battery full. Wait until its level drops below the target.");
        return null;
    }

    private String tripStatus() {
        String end = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(state.tripUntil * 1000L));
        String status = System.currentTimeMillis() / 1000 >= state.tripUntil ? t("期限已到，等待驱动重新回读。", "Window ended. Waiting for the next driver reading.")
                : state.holdLoaded ? t("当前守护进程已载入，温控允许时执行。到目标或期限后恢复常规巡航。", "Rule loaded. Thermal protection applies. The usual limits return at the target or deadline.")
                : t("授权已保存，当前守护进程尚未确认载入。", "Saved. Waiting for the daemon to confirm the rule is loaded.");
        return english ? "Driver " + checked + " · Trip target " + state.tripTarget + "% until " + end
                + ". Regular range " + state.lower + "–" + state.upper + "%. " + status
                : "驱动回读 " + checked + " · 本次出行目标 " + state.tripTarget + "%，截止 " + end
                + "。常规区间 " + state.lower + "–" + state.upper + "%。" + status;
    }

    @Override public void trip() {
        if (busy || state == null) return;
        if (state.tripTarget > 0) { run(TRIP, 0, 0); return; }
        String reason = tripUnavailable();
        if (reason != null) { Toast.makeText(this, reason, Toast.LENGTH_LONG).show(); return; }
        TripDialog.open(this, state.lower, state.upper, state.driverLevel);
    }

    boolean confirmTrip(int lower, int upper, int target, int minutes) {
        sample();
        String reason = tripUnavailable();
        if (!sameReadback(state) || reason != null || state.tripTarget > 0 || lower != state.lower || upper != state.upper
                || target < upper || target > 100 || target <= state.driverLevel || minutes < 10 || minutes > 360) {
            Toast.makeText(this, reason != null ? reason : t("条件已变化，请刷新并重新核对本次目标。", "Conditions changed. Refresh and review your trip target."), Toast.LENGTH_LONG).show();
            return false;
        }
        run(TRIP, target, minutes);
        return true;
    }

    private String scheduleWindow(long seconds) {
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
        return fmt.format(new Date(seconds * 1000L)) + t(" 至 ", " to ") + fmt.format(new Date((seconds + 3600) * 1000L));
    }

    @Override public void schedule() {
        if (state == null || busy || state.tripTarget > 0) return;
        if (state.scheduledAt != 0) { run(SCHEDULE, 0, 0, 0); return; }
        Calendar suggested = Calendar.getInstance();
        suggested.add(Calendar.HOUR_OF_DAY, 1);
        int hour = suggested.get(Calendar.HOUR_OF_DAY), minute = suggested.get(Calendar.MINUTE);
        if (CareDialog.needsScroll(this)) {
            LinearLayout fields = new LinearLayout(this);
            fields.setOrientation(LinearLayout.VERTICAL);
            EditText hours = timeField(fields, t("小时（0–23）", "Hour (0–23)"), hour);
            EditText minutes = timeField(fields, t("分钟（0–59）", "Minute (0–59)"), minute);
            Button next = new Button(this);
            CareDialog.styleButton(next, io.github.rootleaf.ui.ThemePack.load(this, true), false);
            next.setText(t("继续", "Continue"));
            fields.addView(next);
            AlertDialog dialog = new CareDialog(this).setTitle(t("选择开始补电的本地时间", "Select local start time"))
                    .setBody(fields).setNegativeButton(t("取消", "Cancel"), null).create();
            next.setOnClickListener(v -> {
                int h = timeValue(hours, 23), m = timeValue(minutes, 59);
                if (h < 0 || m < 0) return;
                dialog.dismiss();
                confirmSchedule(h, m);
            });
            dialog.show();
        } else {
            TimePickerDialog picker = new TimePickerDialog(this,
                    (view, h, m) -> confirmSchedule(h, m), hour, minute, true);
            picker.setTitle(t("选择开始补电的本地时间", "Select local start time"));
            picker.show();
        }
    }

    private EditText timeField(LinearLayout fields, String label, int value) {
        int ink = io.github.rootleaf.ui.ThemePack.load(this, true).ink;
        TextView title = new TextView(this);
        title.setTextColor(ink);
        title.setTextSize(16);
        title.setText(label);
        fields.addView(title);
        EditText field = new EditText(this);
        field.setTextColor(ink);
        field.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        field.setId(View.generateViewId());
        title.setLabelFor(field.getId());
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setText(String.format(Locale.ROOT, "%02d", value));
        field.setSelectAllOnFocus(true);
        fields.addView(field);
        return field;
    }

    private int timeValue(EditText field, int max) {
        try {
            int n = Integer.parseInt(field.getText().toString().trim());
            if (n >= 0 && n <= max) return n;
        } catch (NumberFormatException ignored) {}
        field.setError(t("请输入 0–", "Enter 0–") + max);
        return -1;
    }

    private void confirmSchedule(int hour, int minute) {
        Calendar when = Calendar.getInstance();
        // Pick the local day before setting the time. Reject a wall time skipped by DST.
        if (hour * 60 + minute <= when.get(Calendar.HOUR_OF_DAY) * 60 + when.get(Calendar.MINUTE))
            when.add(Calendar.DATE, 1);
        when.setLenient(false);
        when.set(Calendar.HOUR_OF_DAY, hour);
        when.set(Calendar.MINUTE, minute);
        when.set(Calendar.SECOND, 0);
        when.set(Calendar.MILLISECOND, 0);
        final long at;
        try { at = when.getTimeInMillis() / 1000L; }
        catch (IllegalArgumentException skipped) {
            Toast.makeText(this, t("此时间在当地不存在，请重新选择。", "This local time does not exist. Choose another time."), Toast.LENGTH_LONG).show();
            return;
        }
        String zone = when.getTimeZone().getID();
        AccBackend.State before = state;
        new CareDialog(this).setTitle(t("预约本轮补电", "Schedule a top-up"))
                .setMessage(scheduleWindow(at) + t("，温度和供电条件允许时可提前充到原上限。窗口结束、自然到达下限或更改电量区间后预约失效。", ". Charge to the regular limit if power and temperature permit. The schedule expires when the window closes, the battery reaches the lower limit or the range changes."))
                .setConfirmAction(t("预约", "Schedule"), (d, w) -> {
                    if (canRequestTopUp() && sameReadback(before) && state.scheduledAt == 0
                            && at * 1000L > System.currentTimeMillis()
                            && zone.equals(java.util.TimeZone.getDefault().getID())) run(SCHEDULE, 0, 0, at);
                    else Toast.makeText(this, t("条件已变化，请刷新并重新预约。",
                            "Conditions changed. Refresh and review the schedule."), Toast.LENGTH_LONG).show();
                })
                .setNegativeButton(t("取消", "Cancel"), null).show();
    }

    private boolean preview() { return "io.local.accpanel.preview".equals(getPackageName()); }

    @Override public void refresh() {
        if (busy) return;
        if (preview() && state == null) {
            new CareDialog(this).setTitle(t("读取 ACC 配置？", "Read ACC settings?"))
                    .setMessage(t("读取需要 root 权限。预览版和正式版共用同一个 ACC 服务，请只用一个版本控充。取消后仍可查看系统电池数据。",
                            "Reading settings requires root. Both apps share the same ACC service. Use only one to control charging. Cancel to keep viewing Android readings."))
                    .setConfirmAction(t("请求读取", "Request access"), (d, w) -> readNow())
                    .setNegativeButton(t("取消", "Cancel"), null).show();
            return;
        }
        readNow();
    }

    private void readNow() {
        if (busy || isFinishing() || isDestroyed()) return;
        sample(false);
        run(READ, 0, 0);
    }
    private boolean sameReadback(AccBackend.State reviewed) {
        long age = SystemClock.elapsedRealtime() - lastControlRead;
        return reviewed != null && reviewed == state && !busy && !readingPhase
                && age >= 0 && age <= CONTROL_REFRESH_MS;
    }

    private void changed() {
        Toast.makeText(this, t("读数已更新或过期，请刷新并再次确认。", "Readings changed or expired. Refresh and review again."), Toast.LENGTH_LONG).show();
    }

    private String currentWarning() {
        String warning = AccHomeSummary.protection(state, batteryHealth, cellTemperature, english);
        if (warning.isEmpty() && state != null && (batteryLevel < 0 || state.driverLevel == null))
            return t("电量缺测，暂缓补电。请刷新以核对电量。", "Battery level unavailable. Refresh before topping up.");
        return warning;
    }

    // Cancelling a temporary authorization must remain possible in a fault state.
    private boolean reviewNewSettings(AccBackend.State before) {
        if (!sameReadback(before)) { changed(); return false; }
        sample(false);
        String warning = currentWarning();
        if (warning.isEmpty()) return true;
        render();
        Toast.makeText(this, t("暂不写入。", "Changes paused. ") + warning, Toast.LENGTH_LONG).show();
        return false;
    }

    private void confirmLimits(boolean thermal, int lower, int upper) {
        if (!canWrite() || busy) return;
        AccBackend.State before = state;
        String title = thermal ? t("核对温度保护", "Review temperature limits") : t("核对充电区间", "Review charge limits");
        String unit = thermal ? " °C" : "%";
        String current = (thermal ? state.resumeTemp : state.lower) + "–" + (thermal ? state.maxTemp : state.upper) + unit;
        String target = lower + "–" + upper + unit;
        String warning = t("设备当前设置  ", "Current limits  ") + current + "\n"
                + t("准备应用  ", "New limits  ") + target + "\n\n"
                + t("ACC 会按新阈值判断停充和恢复，当前补电计划可能结束。保存后会核对驱动回读。系统和硬件保护仍然优先。",
                    "ACC will use the new limits to decide when to pause or resume. Existing top-ups may end. Rootward will check the saved settings. Hardware and system protections still take priority.");
        new CareDialog(this).setTitle(title).setMessage(warning)
                .setConfirmAction(t("应用并核对", "Apply and verify"), (d, w) -> {
                    if (reviewNewSettings(before) && canWrite()) run(thermal ? TEMPERATURE : CAPACITY, lower, upper);
                }).setNegativeButton(t("取消", "Cancel"), null).show();
    }

    @Override public void apply(int lower, int upper) { confirmLimits(false, lower, upper); }
    @Override public void onApplyTemperature(int resume, int pause) { confirmLimits(true, resume, pause); }

    @Override public void toggleCableHold() {
        if (busy || state == null || state.cableHold == null) return;
        AccBackend.State before = state;
        if (state.cableHold) {
            new CareDialog(this).setTitle(t("关闭跨插拔保持停充？", "Disable hold on reconnect?"))
                    .setMessage(t("此操作会移除本轮保持和临时授权，重新接电后由 ACC 按原有规则判断是否充电。",
                            "This removes the current hold and temporary requests. ACC will decide when to charge using its remaining rules."))
                    .setConfirmAction(t("确认关闭", "Disable hold"), (d,w) -> {
                        if (sameReadback(before)) run(CABLE_HOLD, 0, 0); else changed();
                    }).setNegativeButton(t("取消", "Cancel"), null).show();
            return;
        }
        if (!canWrite() || state.resumeOverridesCapacity) return;
        Integer level = state.driverLevel;
        if (level == null) { changed(); return; }
        if (level >= state.upper || level <= state.lower) confirmEnableHold(before, level >= state.upper);
        else new CareDialog(this).setTitle(t("选择本轮巡航阶段", "Select current cycle"))
                .setItems(new String[]{t("本轮已经到过上限，继续等下限", "Limit already reached · Wait for the resume level"), t("本轮正在充向上限", "Continue to the upper limit")},
                        (dialog, index) -> confirmEnableHold(before, index == 0))
                .setNegativeButton(t("取消", "Cancel"), null).show();
    }

    private void confirmEnableHold(AccBackend.State before, boolean hold) {
        String description = hold ? t("保持停充，等电量回落至 ", "Hold until the level falls to ") + before.lower + "%"
                : t("允许充向上限 ", "Allow charging toward ") + before.upper + "%";
        new CareDialog(this).setTitle(t("开启跨插拔保持", "Enable hold on reconnect"))
                .setMessage(description + "\n\n" + t("安装归根插件并重启 ACC 守护进程。拔线不会重置阶段，恢复充电仍须满足温控。",
                        "Install the Rootward plugin and restart ACC. Reconnecting keeps this phase. Temperature limits still apply."))
                .setConfirmAction(t("安装并开启", "Install and enable"), (d,w) -> {
                    if (reviewNewSettings(before) && canWrite()) run(CABLE_HOLD, 1, hold ? 1 : 0);
                }).setNegativeButton(t("取消", "Cancel"), null).show();
    }

    @Override public void reloadCableHold() {
        if (!canWrite() || busy || !Boolean.TRUE.equals(state.cableHold)
                || state.resumeOverridesCapacity || (state.holdLoaded && !state.holdUpdate)) return;
        AccBackend.State before = state;
        new CareDialog(this)
                .setTitle(state.holdUpdate ? t("更新跨插拔保护插件", "Update the hold plugin")
                        : t("重新载入跨插拔保护插件", "Reload the hold plugin"))
                .setMessage(t("将重启 ACC 守护进程，沿用当前阶段和计划截止时间。确认后再向 ACC 写入。",
                        "Restart ACC and load the hold plugin, keeping the saved phase and deadlines."))
                .setConfirmAction(t("确认并载入", "Confirm and load"), (d, w) -> {
                    if (reviewNewSettings(before) && canWrite() && Boolean.TRUE.equals(state.cableHold)
                            && !state.resumeOverridesCapacity)
                        run(CABLE_HOLD, 1, state.holding ? 1 : 0);
                }).setNegativeButton(t("取消", "Cancel"), null).show();
    }
    @Override public void toggleManualResume() {
        // Reset the native switch to the last readback while the request is under review.
        render();
        if (state == null || busy || state.tripTarget > 0) return;
        if (state.manualResume) { run(MANUAL_RESUME, 0, 0); return; }
        if (!canRequestTopUp()) return;
        AccBackend.State before = state;
        new CareDialog(this).setTitle(t("允许本次提前补电？", "Allow a one-time top-up?"))
                .setMessage(t("目标为原上限 ", "Use the regular limit of ") + state.upper + "%."
                        + t(" 本次可提前结束等待。温控和系统保护仍然生效，执行结果以驱动回读为准。",
                            " This ends the wait early for this cycle. Thermal and system protections still apply. Check driver readback for the outcome."))
                .setConfirmAction(t("本次补电", "Allow once"), (d,w) -> {
                    if (canRequestTopUp() && sameReadback(before)) run(MANUAL_RESUME, 1, 0);
                    else changed();
                }).setNegativeButton(t("取消", "Cancel"), null).show();
    }
    private boolean canRequestTopUp() {
        sample();
        return canWrite() && !busy && batteryLevel >= 0 && AccHomeSummary.mayTopUp(state, batteryHealth, cellTemperature);
    }

    @Override public void startDaemon() {
        if (state == null || !"已停止".equals(state.daemon) || !StrictHold.VERSION.equals(state.version)) return;
        AccBackend.State before = state;
        new CareDialog(this).setTitle(t("启动 ACC？", "Start ACC?"))
                .setMessage(t("守护进程将重新接管已配置的充电规则。", "The daemon will resume managing the saved charging rules."))
                .setConfirmAction(t("确认启动", "Start daemon"), (d,w) -> {
                    if (reviewNewSettings(before)) run(START_DAEMON, 0, 0);
                }).setNegativeButton(t("取消", "Cancel"), null).show();
    }
    @Override public void careTools() { RootTools.show(this); }
    String readHoldPlugin() throws IOException { return raw(R.raw.rootward_hold); }
    String raw(int resource) throws IOException {
        try (InputStream source = getResources().openRawResource(resource)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = source.read(buffer)) != -1) bytes.write(buffer, 0, n);
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    @Override public void history() { openInfo(InfoDialog.TREND); }

    @Override public void planCharge() {
        sample();
        long age = SystemClock.elapsedRealtime() - lastControlRead;
        boolean fresh = canWrite() && !busy && !readingPhase && age >= 0 && age <= CONTROL_REFRESH_MS;
        boolean limits = fresh && state.lower >= 0 && state.lower < state.upper && !state.resumeOverridesCapacity;
        boolean thermal = fresh && state.resumeTemp > 0 && state.resumeTemp < state.maxTemp
                && state.maxTemp >= 35 && state.maxTemp <= 50;
        boolean held = AccHomeSummary.protectionActive(state, batteryHealth, cellTemperature)
                || state != null && (state.holding || Boolean.TRUE.equals(state.cableHold) && !state.holdLoaded);
        CarePlannerActivity.open(this, limits ? state.lower : -1, limits ? state.upper : -1,
                thermal ? state.maxTemp * 10 : -1, held);
    }

    @Override public void healthDetails() {
        Bundle gauge = state == null ? null : io.local.rootward.shizuku.BatteryHealthActivity.driver(
                "ACC", state.snapshotMillis, state.cycleCount == null ? -1 : state.cycleCount,
                state.fullUah, state.designUah);
        io.local.rootward.shizuku.BatteryHealthActivity.open(this, gauge);
    }

    private void openInfo(int page) {
        if (getFragmentManager().findFragmentByTag("info") != null) return;
        InfoDialog info = new InfoDialog();
        Bundle args = new Bundle();
        args.putInt("page", page);
        if (page == InfoDialog.MODULE && state != null) args.putString("version", state.version);
        info.setArguments(args);
        info.show(getFragmentManager(), "info");
    }

    /** The platform restores the open sheet when the display, window or activity changes. */
    public static final class InfoDialog extends DialogFragment {
        private static final int TREND = 0, GUIDE = 1, MODULE = 2;

        @Override public Dialog onCreateDialog(Bundle saved) {
            MainActivity owner = (MainActivity) getActivity();
            switch (getArguments().getInt("page")) {
                case GUIDE: return owner.guideDialog();
                case MODULE: return AccModule.dialog(owner, getArguments().getString("version"));
                default: return owner.history.dialog(owner);
            }
        }
    }

    private SharedPreferences original() { return getSharedPreferences("first_read", MODE_PRIVATE); }

    private void run(int action, int first, int second) {
        run(action, first, second, 0);
    }

    private void run(int action, int first, int second, long at) {
        run(action, first, second, at, null);
    }

    private void run(int action, int first, int second, long at, CareProfile profile) {
        boolean passive = action == READ_PHASE;
        boolean reading = action == READ || passive;
        boolean removingHoldOrOverride = first == 0 && (action == CABLE_HOLD || action == MANUAL_RESUME);
        boolean cancelPlan = action == SCHEDULE && at == 0 || action == TRIP && first == 0;
        if (busy || (!reading && !removingHoldOrOverride && !cancelPlan && action != START_DAEMON && !canWrite())) return;
        if (passive) readingPhase = true;
        else {
            busy = true;
            problem = problemDetail = "";
            render();
        }
        ACC_WORK.execute(() -> {
            try {
                AccBackend.State result;
                if (action == CAPACITY) result = AccBackend.apply(first, second);
                else if (action == TEMPERATURE) result = AccBackend.applyTemperature(first, second);
                else if (action == PROFILE) result = AccBackend.applyProfile(profile);
                else if (action == CABLE_HOLD) result = AccBackend.setCableHold(first == 1, readHoldPlugin(), second == 1);
                else if (action == MANUAL_RESUME) result = AccBackend.setManualResume(first == 1, readHoldPlugin());
                else if (action == START_DAEMON) result = AccBackend.startDaemon();
                else if (action == TRIP) result = AccBackend.trip(first, second, readHoldPlugin());
                else if (action == SCHEDULE) result = AccBackend.schedule(at, readHoldPlugin());
                else result = AccBackend.read();
                if (!original().contains("lower") && result.upper <= 100 && result.lower <= 100)
                    original().edit().putInt("lower", result.lower).putInt("upper", result.upper)
                            .putInt("resume", result.resumeTemp).putInt("pause", result.maxTemp).apply();
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    if (passive) {
                        readingPhase = false;
                        if (busy) return;
                    }
                    busy = false;
                    AccBackend.State previous = state;
                    state = result;
                    io.local.rootward.shizuku.AccWidget.remember(this, result);
                    lastControlRead = SystemClock.elapsedRealtime();
                    checked = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(result.snapshotMillis));
                    if (previous == null || action == CAPACITY || action == PROFILE || previous.lower != result.lower || previous.upper != result.upper)
                        ui.setThresholds(result.lower, result.upper);
                    if (previous == null || action == TEMPERATURE || action == PROFILE || previous.resumeTemp != result.resumeTemp || previous.maxTemp != result.maxTemp)
                        ui.setTemperatures(result.resumeTemp, result.maxTemp);
                    if (!reading) Toast.makeText(this, action == START_DAEMON ? t("已读回 ACC 正在运行", "Confirmed ACC is running")
                            : t("已从 ACC 读回并核对新设置", "ACC confirmed the settings"), Toast.LENGTH_SHORT).show();
                    render();
                });
            } catch (Exception err) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    if (passive) {
                        readingPhase = false;
                        if (busy) return;
                    }
                    busy = false;
                    state = null;
                    io.local.rootward.shizuku.AccWidget.remember(this, null);
                    problem = reading ? t("读取失败，请刷新", "Read failed. Refresh to retry")
                            : t("写入未确认，请刷新核对", "Write unconfirmed. Refresh to check");
                    String why = err.getMessage();
                    if (english) {
                        // Keep original backend output in diagnostics, separate from localized guidance.
                        problem += reading ? " · Verify root access and the ACC installation."
                                : " · Check the limits and protection status in diagnostics.";
                        problemDetail = why == null ? "" : why;
                    } else {
                        problem += " · " + (why == null ? "ACC 暂不可用" : why);
                    }
                    render();
                });
            }
        });
    }

    @Override public void profiles() {
        AccBackend.State before = state;
        CareProfiles.open(this, before, canWrite() && !busy, profile -> {
            if (reviewNewSettings(before) && canWrite()) run(PROFILE, 0, 0, 0, profile);
        });
    }

    @Override public void advanced() {
        if (state == null) {
            Toast.makeText(this, t("请先刷新并读到 ACC 配置。", "Refresh to read the ACC settings first."), Toast.LENGTH_SHORT).show();
            return;
        }
        CareDialog dialog = new CareDialog(this).setTitle(t("ACC 高级诊断", "ACC diagnostics"));
        dialog.setMessage(t("读取于 ", "Read at ") + checked + "\n" + state.advancedReport()).setPositiveButton(t("关闭", "Close"), null).show();
    }

    @Override public void bundledAcc() {
        openInfo(InfoDialog.MODULE);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == io.local.rootward.shizuku.AnalysisTools.EXPORT_HISTORY) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                io.local.rootward.shizuku.AnalysisTools.saveHistory(this, data.getData());
            return;
        }
        if (requestCode == AccModule.CREATE_ZIP && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            AccModule.export(getApplicationContext(), data.getData());
        }
    }

    @Override public void guide() { openInfo(InfoDialog.GUIDE); }

    private AlertDialog guideDialog() {
        String text = english
                ? "Stop and resume limits\nThe lower limit is the upper limit minus the selected drop in percentage points. With hold on reconnect at 50–75%, reaching 75% pauses charging. Reconnecting at 60% leaves the hold in place until the level is 50% or below and temperature permits. On the way up from 50%, charging can continue past 60%. Enabling the plugin restarts the ACC daemon. Disable it in Charge controls before uninstalling if it is no longer needed.\n\n"
                    + "Temperature\nBoth limits refer to the battery sensor. For example, pause at 38 °C and resume at 35 °C. Resuming can also depend on battery level.\n\n"
                    + "Reducing heat\nKeep the phone ventilated and away from direct sunlight. Avoid heavy workloads while charging.\n\n"
                    + "Checking a hold\nWatch the graph under a steady load. A stable level and sustained low net current suggest little battery use. A single reading cannot establish hardware bypass.\n\n"
                    + "Long-term storage\nPower off near half charge and store in a cool, dry place. Check the level periodically."
                : "上限与自然回落\n恢复电量等于停充上限减去回落的百分点数。在「充电控制」打开「跨插拔保持停充」后，"
                + "例如设为 50%–75%，ACC 充到 75% 停充，回落到 60% 时拔线再插仍须等到 50% 或以下，并满足温控才允许复充。"
                + "从 50% 开始向上充电经过 60% 时则继续充。首次开启会重启 ACC 以载入插件。插件在后台保存本轮阶段；卸载归根前可先在充电控制里关闭。\n\n"
                + "电池温度\n可先试 35°C 恢复、38°C 暂停。两者都指电池传感器温度。炎热时可能较久无法恢复，电量下限等条件也会影响复充。\n\n"
                + "减少发热\n把手机放在通风阴凉处，重载游戏、导航与充电尽量错开。桌面使用可先试发热较低且功率够用的充电器。\n\n"
                + "观察停充\n到达上限后保持负载稳定，在趋势中观察几分钟。电量平稳且电池净电流持续接近零，说明电池参与供电较少。单次读数无法确认硬件旁路。\n\n"
                + "手机久置\n在约一半电量时关机，放在阴凉干燥处，定期查看余量。日常无需为养护刻意放到自动关机。";
        CareDialog b = new CareDialog(this).setTitle(t("养护指南", "Battery care guide")).setMessage(text)
                .setPositiveButton(t("完成", "Done"), null);
        if (original().contains("lower")) b.setNeutralButton(t("恢复初始值…", "Restore original values…"), (d, w) -> {
            if (canWrite() && !busy) restore();
            else Toast.makeText(this, t("请先刷新并确认 ACC 可写。", "Refresh and confirm ACC is writable first."), Toast.LENGTH_SHORT).show();
        });
        return b.create();
    }

    private void restore() {
        SharedPreferences p = original();
        int lower = p.getInt("lower", -1), upper = p.getInt("upper", -1);
        int resume = p.getInt("resume", -1), pause = p.getInt("pause", -1);
        String[] options = {t("电量区间   ", "Charge range   ") + lower + "–" + upper + "%", t("温度区间   ", "Temperature range   ") + resume + "–" + pause + " °C"};
        new CareDialog(this).setTitle(t("恢复本应用首次读取的设置", "Restore the first recorded settings"))
                .setItems(options, (d, w) -> {
                    if (w == 0) apply(lower, upper);
                    else onApplyTemperature(resume, pause);
                }).setNegativeButton(t("取消", "Cancel"), null).show();
    }
}
