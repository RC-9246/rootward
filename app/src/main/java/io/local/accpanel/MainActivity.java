package io.local.accpanel;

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

public final class MainActivity extends Activity implements BatteryView.Actions, io.github.rootleaf.ui.ThemePack.Host {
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
    private BatteryView ui;
    private BatteryManager battery;
    private AccBackend.State state;
    private boolean busy;
    private boolean refreshPhase, readingPhase;
    private long lastControlRead;
    private String problem = "", checked = "";
    private String percent = "—", charging = "未知", power = "未知", temperature = "—", current = "—", health = "未知";
    private String voltage = "—";
    private String batteryWatts = "—";
    private int batteryLevel = -1, plugged = -1, chargeStatus = BatteryManager.BATTERY_STATUS_UNKNOWN;
    private float cellTemperature = Float.NaN;

    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        battery = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
        History retained = (History) getLastNonConfigurationInstance();
        history = retained != null ? retained : new History();
        buildInterface(bundle);
        if (RootAlarm.enabled(this) || io.local.rootward.shizuku.RootSampling.recording(this))
            io.local.rootward.shizuku.RootSampling.update(this);
        if (bundle == null) handleWidget(getIntent());
        refresh();
    }

    @Override public View onInterfaceThemeChanged() {
        Bundle displayState = new Bundle();
        ui.save(displayState);
        buildInterface(displayState);
        render();
        return ui.themeTransitionView();
    }

    private void buildInterface(Bundle bundle) {
        ui = new BatteryView(this, this, history.homeReadings);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            ui.root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
        }
        setContentView(ui.root);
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
        refreshPhase = state != null;
        sampleAgain.run();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(sampleAgain);
        super.onStop();
    }

    @Override public Object onRetainNonConfigurationInstance() { return history; }

    private void sample() {
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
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
            if (b.hasExtra(BatteryManager.EXTRA_TEMPERATURE))
                t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
            mv = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            chargeStatus = b.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            health = condition(b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0));
        } else health = "未知";
        if (present && battery != null) {
            int ua = io.local.rootward.analysis.BatteryProperties.read(battery, BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            if (ua != Integer.MIN_VALUE) ma = ua / 1000f;
        }
        batteryLevel = level;
        cellTemperature = t;
        charging = status(chargeStatus);
        power = source(plugged);
        voltage = mv > 0 ? String.format(Locale.ROOT, "%.3f V", mv / 1000f) : "—";
        batteryWatts = mv > 0 && !Float.isNaN(ma)
                ? String.format(Locale.ROOT, "%.2f W", Math.abs(ma) * mv / 1_000_000d) : "—";
        percent = level < 0 ? "—" : String.valueOf(level);
        temperature = Float.isNaN(t) ? "—" : String.format(Locale.ROOT, "%.1f °C", t);
        current = Float.isNaN(ma) ? "—" : String.format(Locale.ROOT, "%+.0f mA", ma);
        history.add(System.currentTimeMillis(), level, t, ma);
        render();
    }

    private static String status(int code) {
        switch (code) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "充电中";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "放电中";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "未充电";
            case BatteryManager.BATTERY_STATUS_FULL: return "已充满";
            default: return "未知";
        }
    }

    private static String source(int code) {
        switch (code) {
            case 0: return "使用电池";
            case BatteryManager.BATTERY_PLUGGED_AC: return "电源适配器";
            case BatteryManager.BATTERY_PLUGGED_USB: return "USB";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS: return "无线充电";
            case BatteryManager.BATTERY_PLUGGED_DOCK: return "底座供电";
            default: return "未知";
        }
    }

    private static String condition(int code) {
        switch (code) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "正常";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "过热";
            case BatteryManager.BATTERY_HEALTH_COLD: return "过冷";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "失效";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "过压";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "故障";
            default: return "未知";
        }
    }

    private boolean canWrite() {
        return state != null && state.lower <= 100 && state.upper <= 100 && "运行中".equals(state.daemon) && !"frozen".equals(state.freezer);
    }

    private int thresholdBand(int level) {
        if (level < 0) return -1;
        if (state.tripTarget > 0 && level >= state.tripTarget) return 3;
        if (level <= state.lower) return 0;
        return level >= state.upper ? 2 : 1;
    }

    private String powerFlow() {
        if (plugged < 0) return "供电来源未知";
        if (plugged == 0) return "电池 → 手机";
        switch (chargeStatus) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "外部电源 → 手机与电池";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "外部电源已连接 · 电池正在放电";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "外部电源已连接 · 电池未充电";
            case BatteryManager.BATTERY_STATUS_FULL: return "外部电源已连接 · 电池已充满";
            default: return "外部电源已连接 · 充电状态未知";
        }
    }

    private String policyDescription() {
        if (state == null) return busy ? "正在向 ACC 读取充电上限和恢复条件。"
                : getString(R.string.root_authorization_hint, getString(R.string.app_name));
        if ("frozen".equals(state.freezer)) return "系统已冻结 ACC。请打开「巡航检查与养护工具」核对并恢复。";
        if (!"运行中".equals(state.daemon)) return "ACC 守护进程状态为「" + state.daemon + "」。已保存的阈值可能尚未执行。";
        if (state.driverTempTenths != null && state.driverTempTenths >= state.maxTemp * 10)
            return "上次驱动温度已达到 " + state.maxTemp + "°C 暂停线。恢复温度设为 " + state.resumeTemp + "°C。";
        if (state.driverTempTenths == null && cellTemperature >= state.maxTemp)
            return "Android 温度读数已达到 " + state.maxTemp + "°C，ACC 温度传感器读数未知。";
        if (state.upper > 100 || state.lower > 100) return "ACC 现有阈值为 " + state.capacityRange() + "。";
        if (state.tripTarget > 0) return tripStatus();
        if (plugged == 0) return "正在使用电池。上限为 " + state.upper + "%，恢复电量设为 " + state.lower + "%。";
        if (plugged > 0 && batteryLevel >= state.upper && chargeStatus == BatteryManager.BATTERY_STATUS_CHARGING)
            return "Android 电量已达到 " + state.upper + "% 且仍报告充电中。";
        if (plugged > 0 && chargeStatus == BatteryManager.BATTERY_STATUS_CHARGING)
            return "Android 报告正在充电。配置的停充上限为 " + state.upper + "%。";
        if (plugged > 0 && chargeStatus == BatteryManager.BATTERY_STATUS_NOT_CHARGING) {
            if (state.resumeOverridesCapacity)
                return "Android 报告未充电。恢复温度带 r，达到该温度时 ACC 可越过电量下限。";
            return "Android 报告未充电。停充上限为 " + state.upper + "%，恢复电量设为 " + state.lower + "%。";
        }
        return "停充上限为 " + state.upper + "%，恢复电量设为 " + state.lower + "%。";
    }

    private void render() {
        String driver = "ACC · " + (busy ? "正在读取手机配置" : "未连接");
        String settings = busy ? "正在等待 ACC 响应…" : "授权 root 并启用 ACC 后，点「刷新」读取配置。";
        String details = Build.MODEL + " · Android " + Build.VERSION.RELEASE + "\n系统报告电压 " + voltage
                + "\n状态、温度和电流来自 Android。功率取上报电流与电压乘积的绝对值，双电芯的传感器口径可能与整包不同。适配器输入功率未知。健康状态为系统分类。";
        if (state != null) {
            driver = "ACC " + state.version + " · " + ("frozen".equals(state.freezer) ? "守护进程已冻结" : "守护进程"+state.daemon);
            if(state.processedAt>0) driver+=" · 最近处理 "+new SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date(state.processedAt));
            settings = "设备设置   " + state.capacityRange() + "  ·  "
                    + state.resumeTemp + "–" + state.maxTemp + " °C";
            if (!canWrite()) settings += "\n此配置仅供查看。请检查 ACC 守护进程及控制单位。";
            String usb = state.usbOnline == null ? "未知" : state.usbOnline == 1 ? "在线" : "离线";
            details += "\n\n读取于 " + checked + "\nUSB 硬件状态（读取时） " + usb
                    + "\n驱动报告的电池循环次数 " + (state.cycleCount == null ? "未知" : state.cycleCount)
                    + "\n" + state.settings;
        }
        if (!problem.isEmpty()) {
            settings = problem;
            details += "\n\n" + problem;
        }
        ui.render(percent, charging, power, temperature, current, health, driver,
                settings, details, canWrite(), busy);
        int controlLevel = state == null || state.driverLevel == null ? -1 : state.driverLevel;
        ui.setDaemonStopped(state != null && "已停止".equals(state.daemon));
        String window = state == null || state.scheduledAt == 0 ? "" : scheduleWindow(state.scheduledAt);
        ui.setCableHold(state == null ? null : state.cableHold, state != null && state.holdLoaded,
                state != null && state.holding, state != null && state.resumeOverridesCapacity,
                state != null && state.manualResume, controlLevel, checked, window);
        boolean tripActive = state != null && state.tripTarget > 0;
        String reason = tripUnavailable();
        ui.setTrip(tripActive, tripActive ? tripStatus() : reason == null
                ? "常规上限 " + state.upper + "%。需要更多出行电量时，可单独确认本次目标和最长时长。" : reason, reason == null);
        String policy = policyDescription();
        if (state != null) {
            String driverLevel = controlLevel < 0 ? "未知" : controlLevel + "%";
            String driverTemp = state.driverTempTenths == null ? "温度未知"
                    : String.format(Locale.ROOT, "%.1f °C", state.driverTempTenths / 10f);
            policy += "\n" + checked + " 驱动回读 · " + driverLevel + " · " + driverTemp + " · "
                    + (state.driverStatus == null ? "状态未知" : state.driverStatus);
        }
        if (state != null && !tripActive && Boolean.TRUE.equals(state.cableHold))
            policy += "\n" + checked + " 读回 · " + (state.manualResume ? "本次提前补至原上限" : state.holding ? "等待恢复下限" : "允许充向上限")
                    + (state.holdLoaded ? "。" : "（阶段已保存，插件待载入）。");
        if (!window.isEmpty()) policy += "\n预约补电窗口  " + window + "，温控允许时可提前补电。";
        ui.setElectrical(voltage, batteryWatts, powerFlow(), policy);
        String entry = state == null ? "尚无 ACC 驱动回读" : checked + "  " + driver;
        ui.updateThemeHome(batteryLevel, cellTemperature, charging + " · " + policy,
                "系统电流  " + current + "    电池端功率  " + batteryWatts + "\n" + driver, entry);
    }

    private String tripUnavailable() {
        if (state == null) return problem.isEmpty() ? "需要 root 权限，并先读回兼容的 ACC 配置。" : problem;
        if (!canWrite()) return "需要运行中的 ACC 和按百分比控制的电量区间。";
        if (!Boolean.TRUE.equals(state.cableHold)) return "先开启跨插拔保持停充，再设置出行目标。";
        if (state.resumeOverridesCapacity) return "请先核对带 r 的恢复温度规则，它与跨插拔巡航冲突。";
        if (state.manualResume || state.scheduledAt > 0) return "请先关闭本次继续充电或取消本轮预约。";
        if (state.driverLevel == null || state.driverTempTenths == null) return "需要同时读到驱动电量和温度，请刷新后重试。";
        if (state.driverLevel >= 100) return "驱动电量已满。电量低于目标后可设置本次出行。";
        if (state.driverTempTenths >= state.maxTemp * 10) return "驱动温度已达到暂停线，降温后请刷新重试。";
        return null;
    }

    private String tripStatus() {
        String end = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(state.tripUntil * 1000L));
        String status = System.currentTimeMillis() / 1000 >= state.tripUntil ? "期限已到，等待驱动重新回读。"
                : state.holdLoaded ? "当前守护进程已载入，温控允许时执行。到目标或期限后恢复常规巡航。"
                : "授权已保存，当前守护进程尚未确认载入。";
        return "驱动回读 " + checked + " · 本次出行目标 " + state.tripTarget + "%，截止 " + end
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
        String reason = tripUnavailable();
        if (busy || reason != null || state.tripTarget > 0 || lower != state.lower || upper != state.upper
                || target < upper || target > 100 || target <= state.driverLevel || minutes < 10 || minutes > 360) {
            Toast.makeText(this, reason != null ? reason : "条件已变化，请刷新并重新核对本次目标。", Toast.LENGTH_LONG).show();
            return false;
        }
        run(TRIP, target, minutes);
        return true;
    }

    private static String scheduleWindow(long seconds) {
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
        return fmt.format(new Date(seconds * 1000L)) + " 至 " + fmt.format(new Date((seconds + 3600) * 1000L));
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
            EditText hours = timeField(fields, "小时（0–23）", hour);
            EditText minutes = timeField(fields, "分钟（0–59）", minute);
            Button next = new Button(this);
            next.setText("继续");
            fields.addView(next);
            AlertDialog dialog = new CareDialog(this).setTitle("选择开始补电的本地时间")
                    .setBody(fields).setNegativeButton("取消", null).create();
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
            picker.setTitle("选择开始补电的本地时间");
            picker.show();
        }
    }

    private EditText timeField(LinearLayout fields, String label, int value) {
        TextView title = new TextView(this);
        title.setText(label);
        fields.addView(title);
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        title.setLabelFor(field.getId());
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setText(String.format(Locale.ROOT, "%02d", value));
        field.setSelectAllOnFocus(true);
        fields.addView(field);
        return field;
    }

    private static int timeValue(EditText field, int max) {
        try {
            int n = Integer.parseInt(field.getText().toString().trim());
            if (n >= 0 && n <= max) return n;
        } catch (NumberFormatException ignored) {}
        field.setError("请输入 0–" + max);
        return -1;
    }

    private void confirmSchedule(int hour, int minute) {
        Calendar when = Calendar.getInstance();
        when.set(Calendar.HOUR_OF_DAY, hour);
        when.set(Calendar.MINUTE, minute);
        when.set(Calendar.SECOND, 0);
        when.set(Calendar.MILLISECOND, 0);
        if (when.getTimeInMillis() <= System.currentTimeMillis()) when.add(Calendar.DATE, 1);
        long at = when.getTimeInMillis() / 1000L;
        new CareDialog(this).setTitle("预约本轮补电")
                .setMessage(scheduleWindow(at) + "，温度和供电条件允许时可提前充到原上限。窗口结束、自然到达下限或更改电量区间后预约失效。")
                .setPositiveButton("预约", (d, w) -> run(SCHEDULE, 0, 0, at))
                .setNegativeButton("取消", null).show();
    }

    @Override public void refresh() {
        sample();
        run(READ, 0, 0);
    }
    @Override public void apply(int lower, int upper) { run(CAPACITY, lower, upper); }
    @Override public void onApplyTemperature(int resume, int pause) { run(TEMPERATURE, resume, pause); }
    @Override public void toggleCableHold() {
        if (busy || state == null || state.cableHold == null) return;
        if (state.cableHold) {
            run(CABLE_HOLD, 0, 0);
            return;
        }
        if (!canWrite() || state.resumeOverridesCapacity) return;
        Integer level = state.driverLevel;
        if (level != null && level >= state.upper) run(CABLE_HOLD, 1, 1);
        else if (level != null && level <= state.lower) run(CABLE_HOLD, 1, 0);
        else new CareDialog(this).setTitle("选择本轮巡航阶段")
                .setItems(new String[]{"本轮已经到过上限，继续等下限", "本轮正在充向上限"},
                        (dialog, index) -> run(CABLE_HOLD, 1, index == 0 ? 1 : 0))
                .setNegativeButton("取消", null).show();
    }
    @Override public void reloadCableHold() {
        if (!canWrite() || busy || !Boolean.TRUE.equals(state.cableHold) || state.holdLoaded
                || state.resumeOverridesCapacity) return;
        run(CABLE_HOLD, 1, state.holding ? 1 : 0);
    }
    @Override public void toggleManualResume() {
        if (state == null || busy || state.tripTarget > 0 || (!state.manualResume && !canWrite())) { render(); return; }
        run(MANUAL_RESUME, state.manualResume ? 0 : 1, 0);
    }
    @Override public void startDaemon() {
        if (state != null && "已停止".equals(state.daemon)) run(START_DAEMON, 0, 0);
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
            problem = "";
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
                    if (!reading) Toast.makeText(this, action == START_DAEMON ? "已读回 ACC 正在运行"
                            : "已从 ACC 读回并核对新设置", Toast.LENGTH_SHORT).show();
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
                    problem = (reading ? "读取失败，请刷新" : "写入未确认，请刷新核对")
                            + " · " + (err.getMessage() == null ? "ACC 暂不可用" : err.getMessage());
                    render();
                });
            }
        });
    }

    @Override public void profiles() {
        CareProfiles.open(this, state, canWrite() && !busy, profile -> run(PROFILE, 0, 0, 0, profile));
    }

    @Override public void advanced() {
        if (state == null) {
            Toast.makeText(this, "请先刷新并读到 ACC 配置。", Toast.LENGTH_SHORT).show();
            return;
        }
        CareDialog dialog = new CareDialog(this).setTitle("ACC 高级诊断");
        dialog.setMessage("读取于 " + checked + "\n" + state.advancedReport()).setPositiveButton("关闭", null).show();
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
        String text = "上限与自然回落\n恢复电量等于停充上限减去回落的百分点数。在「充电控制」打开「跨插拔保持停充」后，"
                + "例如设为 50%–75%，ACC 充到 75% 停充，回落到 60% 时拔线再插仍须等到 50% 或以下，并满足温控才允许复充。"
                + "从 50% 开始向上充电经过 60% 时则继续充。首次开启会重启 ACC 以载入插件。插件在后台保存本轮阶段；卸载归根前可先在充电控制里关闭。\n\n"
                + "电池温度\n可先试 35°C 恢复、38°C 暂停。两者都指电池传感器温度。炎热时可能较久无法恢复，电量下限等条件也会影响复充。\n\n"
                + "减少发热\n把手机放在通风阴凉处，重载游戏、导航与充电尽量错开。桌面使用可先试发热较低且功率够用的充电器。\n\n"
                + "观察停充\n到达上限后保持负载稳定，在趋势中观察几分钟。电量平稳且电池净电流持续接近零，说明电池参与供电较少。单次读数无法确认硬件旁路。\n\n"
                + "手机久置\n在约一半电量时关机，放在阴凉干燥处，定期查看余量。日常无需为养护刻意放到自动关机。";
        CareDialog b = new CareDialog(this).setTitle("养护指南").setMessage(text)
                .setPositiveButton("完成", null);
        if (original().contains("lower")) b.setNeutralButton("恢复初始值…", (d, w) -> {
            if (canWrite() && !busy) restore();
            else Toast.makeText(this, "请先刷新并确认 ACC 可写。", Toast.LENGTH_SHORT).show();
        });
        return b.create();
    }

    private void restore() {
        SharedPreferences p = original();
        int lower = p.getInt("lower", -1), upper = p.getInt("upper", -1);
        int resume = p.getInt("resume", -1), pause = p.getInt("pause", -1);
        String[] options = {"电量区间   " + lower + "–" + upper + "%", "温度区间   " + resume + "–" + pause + " °C"};
        new CareDialog(this).setTitle("恢复本应用首次读取的设置")
                .setItems(options, (d, w) -> {
                    if (w == 0) apply(lower, upper);
                    else onApplyTemperature(resume, pause);
                }).setNegativeButton("取消", null).show();
    }
}
