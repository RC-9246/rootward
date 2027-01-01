package io.local.accpanel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Synchronous operations for the background worker. Only ACC writes its own settings. */
public final class AccBackend {
    private static final String PROBE =
            "if [ \"$(id -u)\" != 0 ]; then echo '需要 root 授权'; exit 80; fi\n"
            + "for acc in /dev/acc /dev/.vr25/acc/acc /system/bin/acc /system/xbin/acc "
            + "/sbin/acc /data/adb/vr25/acc/acc.sh; do [ -x \"$acc\" ] && break; done\n"
            + "if [ ! -x \"$acc\" ]; then echo '未找到 ACC 命令，请检查模块是否启用'; exit 81; fi\n";

    // Request the necessary fields. ACC configs may also contain the owner's shell scripts.
    private static final String SELECT = "^(resume_capacity|pause_capacity|shutdown_capacity|"
            + "max_temp|resume_temp|shutdown_temp|cooldown_temp|cooldown_capacity|"
            + "cooldown_charge|cooldown_pause|cooldown_current|prioritize_batt_idle_mode|"
            + "allow_idle_above_pcap|idle_threshold|batt_status_workaround|cooldown_custom|force_off|charging_switch|max_charging_current|max_charging_voltage)=";
    private static final String SNAPSHOT =
            "printf '\\n__VERSION__\\n'\n"
            + "\"$acc\" -v || exit $?\n"
            + "\"$acc\" -D >/dev/null 2>&1; daemon_code=$?\n"
            + "printf '\\n__DAEMON__\\n%s\\n__SETTINGS__\\n' \"$daemon_code\"\n"
            + "\"$acc\" -sp '" + SELECT + "' || exit $?\n"
            + StrictHold.SNAPSHOT
            + "cd /sys/class/power_supply || exit 0\n"
            + "gauge=battery; gauge_seen=0\n"
            + "iface=/dev/.vr25/acc/.batt-interface.sh\n"
            + "if [ -r \"$iface\" ]; then while IFS='=' read -r key node; do\n"
            + "  case \"$node\" in */*) ;; *) continue;; esac\n"
            + "  case \"$key:${node#*/}\" in battCapacity:capacity|battStatus:status|temp:temp|temp:batt_temp) ;; *) continue;; esac\n"
            + "  case \"${node%%/*}\" in ''|.|..|*[!a-zA-Z0-9_.:-]*) continue;; esac\n"
            + "  if [ \"$key\" = battCapacity ]; then\n"
            + "    if [ \"$gauge_seen\" = 0 ]; then gauge=${node%%/*}; gauge_seen=1;\n"
            + "    elif [ \"$gauge\" != \"${node%%/*}\" ]; then gauge=''; fi\n"
            + "  fi\n"
            + "  if [ -r \"$node\" ] && IFS= read -r value < \"$node\"; then printf '\\n@driver/%s=%s\\n' \"$key\" \"$value\"; fi\n"
            + "done < \"$iface\"; fi\n"
            + "if [ -n \"$gauge\" ]; then case \"$(cat \"$gauge/type\" 2>/dev/null)\" in Battery|BMS)\n"
            + "  if [ \"$(cat \"$gauge/scope\" 2>/dev/null)\" != Device ] && [ \"$(cat \"$gauge/present\" 2>/dev/null)\" != 0 ]; then\n"
            + "    for key in charge_full charge_full_design; do\n"
            + "      if [ -r \"$gauge/$key\" ] && IFS= read -r value < \"$gauge/$key\"; then printf '\\n@gauge/%s=%s\\n' \"$key\" \"$value\"; fi\n"
            + "    done\n"
            + "  fi;; esac; fi\n"
            + "for node in usb/online battery/cycle_count bms/cycle_count; do\n"
            + "  if [ -r \"$node\" ]; then printf '\\n@%s=%s\\n' \"$node\" "
            + "\"$(cat \"$node\" 2>/dev/null)\"; fi\n"
            + "done\n";
    private static final String TIMEOUT =
            "ACC 响应超时。请检查 root 授权，刷新后确认当前配置。";

    private AccBackend() {}

    public static final class State {
        public final int lower, upper, resumeTemp, maxTemp;
        /** Configured option, not proof that ACC is currently enforcing a hold. */
        public final Boolean forceOff;
        /** Persisted opt-in (null when unavailable). The PID handshake is reported separately. */
        public final Boolean cableHold;
        public final boolean holding, holdLoaded, holdUpdate, coldHeld;
        /** 0 means disabled, -1 means the stored cold guard could not be validated. */
        public final int coldWarm;
        public final String freezer;
        public final long processedAt;
        /** Persisted permission to top up to the previously approved upper threshold once. */
        public final boolean manualResume;
        public final long scheduledAt;
        /** A persisted, still time-valid trip authorization. holdLoaded reports daemon ownership separately. */
        public final int tripTarget;
        public final long tripUntil;
        public final boolean resumeOverridesCapacity;
        public final String version, daemon, settings, details;
        /** Hardware readings taken at snapshotMillis, independent of Android's battery broadcasts. */
        public final Integer usbOnline, cycleCount, driverLevel, driverTempTenths;
        public final int fullUah, designUah;
        public final String driverStatus;
        public final long snapshotMillis;
        private final Map<String, String> fields;

        State(String output) throws IOException {
            int versionMark = output.indexOf("__VERSION__\n");
            int daemonMark = output.indexOf("__DAEMON__\n", versionMark + 1);
            int settingsMark = output.indexOf("__SETTINGS__\n", daemonMark + 1);
            if (versionMark < 0 || daemonMark <= versionMark || settingsMark <= daemonMark) {
                throw new IOException("无法识别 ACC 的响应，请确认模块版本。");
            }
            version = output.substring(versionMark + "__VERSION__\n".length(), daemonMark).trim();
            String code = output.substring(daemonMark + "__DAEMON__\n".length(), settingsMark).trim();
            daemon = code.equals("0") ? "运行中" : code.equals("9") ? "已停止" : "未知";
            fields = new LinkedHashMap<>();
            StringBuilder report = new StringBuilder();
            for (String line : output.substring(settingsMark + "__SETTINGS__\n".length()).split("\n")) {
                int equals = line.indexOf('=');
                if (equals < 1) continue;
                String key = line.substring(0, equals).trim();
                String value = line.substring(equals + 1).trim();
                if (fields.containsKey(key) && key.startsWith("@driver/")) {
                    // A conflicting optional sensor cannot invalidate the ACC configuration.
                    fields.put(key, "");
                    continue;
                }
                if (fields.put(key, value) != null) throw new IOException("ACC 返回了重复字段 " + key);
                if (!key.startsWith("@")) report.append(key).append('=').append(value).append('\n');
            }
            coldWarm = warmThreshold(fields.get("@cold_limits"));
            coldHeld = "true".equals(fields.get("@cold_held"));
            freezer=fields.get("@freezer");
            String lastTick=fields.get("@tick");
            processedAt=lastTick!=null && lastTick.matches("[1-9][0-9]{9}") ? Long.parseLong(lastTick)*1000 : 0;
            snapshotMillis = System.currentTimeMillis();
            fullUah = gaugeCharge("@gauge/charge_full");
            designUah = gaugeCharge("@gauge/charge_full_design");
            String online = fields.get("@usb/online");
            usbOnline = "1".equals(online) || "0".equals(online) ? Integer.valueOf(online) : null;
            driverLevel = reading("@driver/battCapacity", 0, 100);
            driverTempTenths = reading("@driver/temp", -600, 1500);
            String raw = fields.get("@driver/battStatus");
            switch (raw == null ? "" : raw) {
                case "Charging": driverStatus = "充电中"; break;
                case "Discharging": driverStatus = "放电中"; break;
                case "Not charging": driverStatus = "未充电"; break;
                case "Full": driverStatus = "已满"; break;
                case "Idle": driverStatus = "Idle（空闲）"; break;
                default: driverStatus = null;
            }
            Integer batteryCount = optionalCount("@battery/cycle_count");
            Integer bmsCount = optionalCount("@bms/cycle_count");
            // Some kernels expose a permanent zero or two disagreeing counters. Bin arrays
            // (cycle_counts) use a separate convention and never stand in for full cycles.
            if (batteryCount != null && bmsCount != null) {
                cycleCount = batteryCount.equals(bmsCount) ? batteryCount : null;
            } else {
                Integer only = batteryCount != null ? batteryCount : bmsCount;
                cycleCount = only != null && only > 0 ? only : null;
            }
            lower = number("resume_capacity");
            upper = number("pause_capacity");
            maxTemp = number("max_temp");
            resumeTemp = number("resume_temp");
            resumeOverridesCapacity = fields.get("resume_temp").endsWith("r");
            String configured = fields.get("force_off");
            forceOff = "true".equals(configured) ? Boolean.TRUE
                    : "false".equals(configured) ? Boolean.FALSE : null;
            String holdSetting = fields.get("@hold_setting");
            cableHold = "true".equals(holdSetting) ? Boolean.TRUE
                    : StrictHold.VERSION.equals(version) && "false".equals(holdSetting) ? Boolean.FALSE : null;
            manualResume = Boolean.TRUE.equals(cableHold) && "true".equals(fields.get("@manual_resume"));
            String at = fields.get("@scheduled_at");
            scheduledAt = Boolean.TRUE.equals(cableHold) && at != null && at.matches("[0-9]{10}")
                    ? Long.parseLong(at) : 0;
            Integer goal = reading("@trip_target", upper, 100);
            String until = fields.get("@trip_until");
            boolean trip = StrictHold.VERSION.equals(version) && Boolean.TRUE.equals(cableHold)
                    && !resumeOverridesCapacity && Integer.valueOf(lower).equals(reading("@trip_lo", 0, 100))
                    && Integer.valueOf(upper).equals(reading("@trip_hi", 0, 100)) && goal != null && goal > 0
                    && until != null && until.matches("[1-9][0-9]{9}");
            tripTarget = trip ? goal : 0;
            tripUntil = trip ? Long.parseLong(until) : 0;
            holding = !manualResume && Boolean.TRUE.equals(cableHold) && "true".equals(fields.get("@hold_phase"));
            holdLoaded = StrictHold.VERSION.equals(version) && "运行中".equals(daemon)
                    && "true".equals(fields.get("@hold_loaded"));
            holdUpdate = holdLoaded && "true".equals(fields.get("@hold_update"));
            settings = report.toString().trim();
            details = "ACC " + version + " · 守护进程" + daemon;
        }

        private static int warmThreshold(String limits) {
            if (limits == null) return 0;
            if (!limits.matches("(0|[1-9][0-9]?) [1-9][0-9]?")) return -1;
            String[] pair = limits.split(" ");
            int warm = Integer.parseInt(pair[1]);
            return warm > Integer.parseInt(pair[0]) && warm <= 25 ? warm : -1;
        }

        private String quantity(String key, String unit) {
            String value = fields.get(key);
            if (value == null) return "未上报";
            if (value.isEmpty()) return "未设置";
            return value.matches("[0-9]{1,8}") ? value + unit : "格式未知";
        }

        private String choice(String key) {
            String value = fields.get(key);
            if (value == null) return "未上报";
            if ("false".equals(value)) return "关闭";
            if ("true".equals(value)) return "开启";
            return value.isEmpty() ? "未设置" : "格式未知";
        }

        private String configured(String key, String present, String empty) {
            String value = fields.get(key);
            return value == null ? "未上报" : value.isEmpty() ? empty : present;
        }

        static String capacityUnit(int value) {
            // ACC v2023.10.16 compares values up to 3000 with the reported percentage.
            if (value > 3000) return " mV";
            return value > 100 ? "%（超出电量范围）" : "%";
        }

        public String capacityRange() {
            String loUnit = capacityUnit(lower), hiUnit = capacityUnit(upper);
            return lower + (loUnit.equals(hiUnit) ? "" : loUnit) + "–" + upper + hiUnit;
        }

        public String advancedReport() {
            Integer threshold = reading("cooldown_capacity", 0, 99999);
            String idle = fields.get("prioritize_batt_idle_mode");
            String idlePreference = "no".equals(idle) ? "优先非空闲开关" : choice("prioritize_batt_idle_mode");
            return "来源为 ACC 配置（acc -sp）。实际供电状态与电池端电流可在仪表盘对照。"
                    + "\n\n充电限制\n电流上限  " + quantity("max_charging_current", " mA")
                    + "\n电压上限  " + quantity("max_charging_voltage", " mV")
                    + "\n\n分段冷却\n起始电量或电压  " + quantity("cooldown_capacity", threshold == null ? "" : capacityUnit(threshold))
                    + "\n起始温度  " + quantity("cooldown_temp", " °C")
                    + "\n充电段  " + quantity("cooldown_charge", " 秒")
                    + "\n冷却段  " + quantity("cooldown_pause", " 秒")
                    + "\n冷却时限流  " + quantity("cooldown_current", " mA")
                    + "\n自定义冷却  " + configured("cooldown_custom", "已配置，优先于常规冷却", "未设置")
                    + "\n周期冷却需要成对的充电和冷却时长。冷却限流也可单独配置。"
                    + "\n\n空闲与供电\n自动选择开关时优先空闲模式  " + idlePreference
                    + "\n超过上限时允许空闲  " + choice("allow_idle_above_pcap")
                    + "\n按电流辅助判断空闲  " + choice("batt_status_workaround")
                    + "\n空闲电流阈值（绝对值）  " + quantity("idle_threshold", " mA")
                    + "\n充电开关  " + configured("charging_switch", "已配置", "自动探测")
                    + "\n实际旁路能力取决于机型和当前驱动。";
        }

        private Integer optionalCount(String key) {
            String value = fields.get(key);
            return value != null && value.matches("[0-9]{1,6}") ? Integer.valueOf(value) : null;
        }

        private int gaugeCharge(String key) {
            String value = fields.get(key);
            return value != null && value.matches("[0-9]{1,9}") ? Integer.parseInt(value) : -1;
        }

        private Integer reading(String key, int min, int max) {
            String raw = fields.get(key);
            if (raw == null || !raw.matches("-?[0-9]{1,5}")) return null;
            int value = Integer.parseInt(raw);
            return value >= min && value <= max ? value : null;
        }

        private int number(String key) throws IOException {
            String value = fields.get(key);
            if ("resume_temp".equals(key) && value != null && value.endsWith("r")) {
                value = value.substring(0, value.length() - 1);
            }
            if (value != null && value.matches("[0-9]{1,5}")) return Integer.parseInt(value);
            throw new IOException("ACC 未返回可识别的 " + key + "。");
        }
    }

    public static synchronized State read() throws Exception {
        return snapshot("");
    }

    private static void requireActive(State state) throws IOException {
        if (!StrictHold.VERSION.equals(state.version))
            throw new IOException("未识别的 ACC 版本，仅允许查看。");
        if (!"运行中".equals(state.daemon) || "frozen".equals(state.freezer))
            throw new IOException("ACC 未运行或已冻结，请先检查守护进程。");
    }

    public static synchronized State startDaemon() throws Exception {
        State saved = snapshot(StrictHold.ENV + StrictHold.RUNTIME + writeDeadline() + StrictHold.REQUIRE_SUPPORTED
                + "\"$acc\" -D >/dev/null 2>&1; rc=$?\n"
                + "case $rc in 0) ;; 9) prepare_daemon_start || exit 83; \"$acc\" -D start </dev/null >/dev/null 2>&1; rc=$?\n"
                + "  case $rc in 0|8) ;; *) echo 'ACC 启动失败'; exit $rc;; esac\n"
                + "  for attempt in 1 2 3 4 5; do \"$acc\" -D >/dev/null 2>&1 && break; sleep 1; done;;\n"
                + "  *) echo '无法确认 ACC 的运行状态'; exit $rc;; esac\n");
        if (!"运行中".equals(saved.daemon)) throw new IOException("已请求启动，尚未读到运行中的 ACC。");
        return saved;
    }

    public static synchronized State apply(int lower, int upper) throws Exception {
        CareProfile.validateCapacity(lower, upper);
        State current = read();
        requireActive(current);
        checkCapacity(current, lower);
        if (current.lower == lower && current.upper == upper) return current;
        State saved = write("resume_capacity=" + lower + " pause_capacity=" + upper);
        if (saved.lower != lower || saved.upper != upper) throw mismatch();
        return saved;
    }

    private static void checkCapacity(State current, int lower) throws IOException {
        if (current.upper > 100 || current.lower > 100) {
            throw new IOException("现有电量阈值超出 0–100%，请先在 ACC 确认单位和区间。");
        }
        int shutdown = current.number("shutdown_capacity");
        if (shutdown <= 3000 && lower <= shutdown) {
            throw new IOException("恢复电量须高于 ACC 的关机阈值 " + shutdown + "%。");
        }
    }

    public static synchronized State applyTemperature(int resume, int pause) throws Exception {
        CareProfile.validateTemperature(resume, pause);
        State current = read();
        requireActive(current);
        checkTemperature(current, resume, pause);
        if (current.resumeTemp == resume && current.maxTemp == pause) return current;
        String value = resume + (current.resumeOverridesCapacity ? "r" : "");
        State saved = write("resume_temp=" + value + " max_temp=" + pause);
        if (!value.equals(saved.fields.get("resume_temp")) || saved.maxTemp != pause) throw mismatch();
        return saved;
    }

    private static void checkTemperature(State current, int resume, int pause) throws IOException {
        if (current.coldWarm < 0) throw new IOException("无法核对低温保护，请先检查回温线。");
        if (resume < current.coldWarm)
            throw new IOException("恢复温度须达到低温保护的回温线 " + current.coldWarm + "°C。");
        int shutdown = current.number("shutdown_temp");
        if (shutdown > 0 && pause >= shutdown) {
            throw new IOException("暂停温度须低于 ACC 的关机温度 " + shutdown + "°C。");
        }
    }

    static synchronized State applyProfile(CareProfile profile) throws Exception {
        profile.validate();
        State current = read();
        requireActive(current);
        checkCapacity(current, profile.lower);
        checkTemperature(current, profile.resume, profile.pause);
        if (current.lower == profile.lower && current.upper == profile.upper
                && current.resumeTemp == profile.resume && current.maxTemp == profile.pause) return current;
        String temperature = profile.resume + (current.resumeOverridesCapacity ? "r" : "");
        State saved = write("resume_capacity=" + profile.lower + " pause_capacity=" + profile.upper
                + " resume_temp=" + temperature + " max_temp=" + profile.pause);
        if (saved.lower != profile.lower || saved.upper != profile.upper || saved.maxTemp != profile.pause
                || !temperature.equals(saved.fields.get("resume_temp"))) throw mismatch();
        return saved;
    }

    public static synchronized State setCableHold(boolean enabled, String pluginBody, boolean seedHold) throws Exception {
        State current = read();
        if (current.cableHold == null) throw new IOException("当前 ACC 版本或插件路径不支持跨插拔保持。");
        if (enabled) {
            requireActive(current);
            if (current.lower >= current.upper || current.upper > 100 || current.resumeOverridesCapacity) {
                throw new IOException("跨插拔保持需要有效的百分比区间，且恢复温度不能覆盖电量下限。");
            }
        }
        State saved = snapshot(writeDeadline() + StrictHold.command(enabled, pluginBody, seedHold));
        if (!Boolean.valueOf(enabled).equals(saved.cableHold) || (enabled && (!saved.holdLoaded || saved.holdUpdate))) throw mismatch();
        return saved;
    }

    public static synchronized State setManualResume(boolean enabled, String pluginBody) throws Exception {
        State current = read();
        if (enabled) {
            requireActive(current);
            if (!Boolean.TRUE.equals(current.cableHold) || !current.holdLoaded) {
                throw new IOException("请先开启严格巡航，并确认 ACC 守护进程已载入插件。");
            }
            if (current.manualResume) return current;
            if (!current.holding || current.resumeOverridesCapacity) {
                throw new IOException("当前未在严格回落阶段，或恢复温度配置覆盖了电量下限。");
            }
        } else if (!current.manualResume) {
            return current;
        }
        State saved = snapshot(writeDeadline() + StrictHold.manualCommand(enabled, pluginBody));
        if (saved.manualResume != enabled) throw mismatch();
        return saved;
    }

    public static synchronized State schedule(long seconds, String pluginBody) throws Exception {
        State saved = snapshot(writeDeadline() + StrictHold.scheduleCommand(seconds, pluginBody));
        if (saved.scheduledAt != seconds) throw mismatch();
        return saved;
    }

    public static synchronized State trip(int target, int minutes, String pluginBody) throws Exception {
        State saved = snapshot(writeDeadline() + StrictHold.tripCommand(target, minutes, pluginBody));
        if (saved.tripTarget != target || (target != 0 && (!saved.holdLoaded || saved.tripUntil == 0)))
            throw mismatch();
        return saved;
    }

    private static State write(String fields) throws Exception {
        return snapshot(writeDeadline() + StrictHold.REQUIRE_SUPPORTED + "\"$acc\" -D >/dev/null 2>&1 || { echo 'ACC 未运行，无法应用本次设置。'; exit 83; }\n"
                + "\"$acc\" -s " + fields + " || exit $?\n");
    }

    private static String writeDeadline() {
        // Root managers can keep a permission prompt open after the UI times out.
        long issued = System.currentTimeMillis() / 1000;
        return "rw_issued=" + issued + "\nrw_check_time() {\n"
                + "  rw_wall=$(date +%s) || return 1\n"
                + "  case \"$rw_wall\" in ''|*[!0-9]*) return 1;; esac\n"
                + "  [ \"${#rw_wall}\" = 10 ] && [ \"$rw_wall\" -ge \"$rw_issued\" ]"
                + " && [ \"$rw_wall\" -lt \"$((rw_issued+40))\" ]\n"
                + "}\nrw_check_time || { echo '无法核对本次写入时限，请刷新重试'; exit 82; }\n";
    }

    private static IOException mismatch() {
        return new IOException("ACC 接收了命令，但回读值与请求不一致。请刷新查看实际值。");
    }

    private static State snapshot(String write) throws Exception {
        String output = runRoot(PROBE + write + SNAPSHOT);
        return new State(output.replace("\r", ""));
    }

    static synchronized String tools(String script, String action, long low, long high) throws Exception {
        if (!action.matches("status|recover|cycle-start|cycle-read|cycle-stop|slow|undo|cold|alarm|alarm-clear"))
            throw new IOException("未知操作。");
        boolean readOnly = action.equals("status") || action.equals("cycle-read");
        boolean cancel = action.equals("cycle-stop") || action.equals("alarm-clear");
        String deadline = readOnly || cancel ? "" : writeDeadline() + StrictHold.REQUIRE_SUPPORTED;
        return runRoot(PROBE + deadline + StrictHold.ENV + StrictHold.RUNTIME + script + "\ndo_tool " + action + " " + low + " " + high + "\n");
    }

    private static String runRoot(String command) throws Exception {
        final Process process;
        try {
            process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new IOException("未能启动 su。请检查手机的 root 管理器及应用授权。", e);
        }
        FutureTask<String> result = new FutureTask<>(() -> {
            try (InputStream in = process.getInputStream()) {
                ByteArrayOutputStream saved = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (saved.size() + count > 196608) throw new IOException("ACC 输出超过读取上限。");
                    saved.write(buffer, 0, count);
                }
                String output = new String(saved.toByteArray(), StandardCharsets.UTF_8).trim();
                int code = process.waitFor();
                if (code != 0) {
                    String message = output.isEmpty() ? "请检查 root 授权和 ACC 安装。" : output;
                    if (message.length() > 260) message = message.substring(message.length() - 260);
                    throw new IOException("ACC 调用失败（" + code + "）：" + message);
                }
                return output;
            }
        });
        Thread reader = new Thread(result, "acc-command-output");
        reader.setDaemon(true);
        try {
            process.getOutputStream().close();
            reader.start();
            return result.get(45, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new IOException(TIMEOUT, e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            throw new IOException("ACC 输出读取失败。", e);
        } finally {
            process.destroy();
            result.cancel(true);
        }
    }
}
