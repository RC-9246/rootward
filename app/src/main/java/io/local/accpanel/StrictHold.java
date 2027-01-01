package io.local.accpanel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Installs only the reviewed, bundled plugin on the matching ACC daemon. */
final class StrictHold {
    static final String VERSION = "v2023.10.16 (202310160)";
    static final String DIGEST = "91f179c322aabcf8f5fea4cf583f40f6c4e62b33b7da461c06899d02d46c1e7b";
    private static final String V24_DIGEST = "db1dad8139562f5771d69f90e1290484415200817458c49eace03a35721c4ae8";
    private static final String V231_DIGEST = "5ed1e54244482c083439a3b53ad213520d33b2961b006236444edab29e92b81d";
    private static final String V21_DIGEST = "f0fe79a1e0e88e76a879e4b3d6884f9c5bf615c31e8dcebfda026a724dfc6ff5";
    private static final String V20_DIGEST = "bd82494ff67712db3eb08a328fa8bd3e4029c2581cdb1ee592d290115bcbc6f1";
    private static final String V19_DIGEST = "a5302de0559e9dc101341bec25c40f75f3294112691f06076525b21b9b988f07";
    private static final String LEGACY_DIGEST = "7486deb91b195ae41d9b07396b0a56d2ae98bcaaaf2f2317074ba18fca5a1aaa";
    private static final String V14_DIGEST = "9377b0adb9c5a7162b7236c90fb41b93c57188ad07b8ef28f89dd86befbe65f1";
    private static final String OWNER = "io.local.accpanel/cable-hold/v1";
    static final String ENV =
            "base=/data/adb/vr25/acc-data\ndir=$base/rootward-hold\nplugins=$base/plugins\n"
            + "plugin=$plugins/rootward-hold.sh\nlock=/dev/.vr25/acc/acc.lock\n"
            + "has() { [ -e \"$1\" ] || [ -L \"$1\" ]; }\n"
            + "reg() { [ ! -L \"$1\" ] && [ -f \"$1\" ] && [ \"$(stat -c %u \"$1\")\" = 0 ]; }\n"
            + "secure_parent() { [ ! -L \"$1\" ] && [ -d \"$1\" ] || return 1\n"
            + "  case \"$(stat -c %u:%a \"$1\")\" in 0:700|0:750|0:755) return 0;; *) return 1;; esac; }\n"
            // ACC installs its BusyBox applets for the daemon. Its child shell cannot export
            // that PATH back to this independently launched root command on older Android.
            + "applets=/dev/.vr25/busybox\n"
            + "if secure_parent /dev/.vr25 && secure_parent \"$applets\""
            + " && [ -x \"$applets/sha256sum\" ] && [ -x \"$applets/mv\" ]; then\n"
            + "  case $PATH in \"$applets\"|\"$applets\":*) ;; *) PATH=$applets:$PATH; export PATH;; esac\nfi\n"
            + "private_dir() { [ ! -L \"$dir\" ] && [ -d \"$dir\" ] && [ \"$(stat -c %u:%g:%a \"$dir\")\" = 0:0:700 ]"
            + " && reg \"$dir/owner\" && [ \"$(cat \"$dir/owner\")\" = '" + OWNER + "' ]; }\n"
            + "matches_plugin() { reg \"$plugin\" && [ \"$(stat -c %a \"$plugin\")\" = 600 ]"
            + " && [ \"$(sha256sum \"$plugin\" | cut -d' ' -f1)\" = \"$1\" ]; }\n"
            + "valid_plugin() { matches_plugin '" + DIGEST + "'; }\n"
            + "v24_plugin() { matches_plugin '" + V24_DIGEST + "'; }\n"
            + "v231_plugin() { matches_plugin '" + V231_DIGEST + "'; }\n"
            + "v21_plugin() { matches_plugin '" + V21_DIGEST + "'; }\n"
            + "trip_plugin() { valid_plugin || v24_plugin || v231_plugin || v21_plugin || v20_plugin; }\n"
            + "v20_plugin() { matches_plugin '" + V20_DIGEST + "'; }\n"
            + "v19_plugin() { matches_plugin '" + V19_DIGEST + "'; }\n"
            + "v14_plugin() { matches_plugin '" + V14_DIGEST + "'; }\n"
            + "legacy_plugin() { v24_plugin || v231_plugin || v21_plugin || v20_plugin || v19_plugin || v14_plugin || matches_plugin '" + LEGACY_DIGEST + "'; }\n"
            + "loaded() { local stamp=\"$dir/${1:-loaded-v8-pid}\"; reg \"$stamp\" && [ \"$(stat -c %a \"$stamp\")\" = 600 ] || return 1\n"
            + "  reg \"$lock\" && read -r daemon_pid < \"$lock\" || return 1\n"
            + "  case \"$daemon_pid\" in ''|0|*[!0-9]*) return 1;; esac\n"
            + "  [ \"$(cat \"$stamp\")\" = \"$daemon_pid\" ] && kill -0 \"$daemon_pid\" 2>/dev/null"
            + " && tr '\\000' '\\n' < /proc/\"$daemon_pid\"/cmdline | grep -Fxq /data/adb/vr25/acc/accd.sh; }\n"
            + "tick_plugin_loaded() { { valid_plugin && loaded; } || { v24_plugin && loaded loaded-v7-pid; } || { v231_plugin && loaded loaded-v6-pid; } || { v21_plugin && loaded loaded-v5-pid; }; }\n"
            + "known_plugin_loaded() { tick_plugin_loaded || { v20_plugin && loaded loaded-v4-pid; }"
            + " || { v19_plugin && loaded loaded-v3-pid; } || { v14_plugin && loaded loaded-v2-pid; }"
            + " || { matches_plugin '" + LEGACY_DIGEST + "' && loaded loaded-pid; }; }\n";

    static final String RUNTIME =
            "pid_ok() {\n"
            + "  reg \"$lock\" && IFS= read -r pid < \"$lock\" || return 1\n"
            + "  case \"$pid\" in ''|*[!0-9]*) return 1;; esac\n"
            + "  [ \"$pid\" -gt 1 ] &&\n"
            + "    [ \"$(awk '/^Uid:/{print $2}' /proc/\"$pid\"/status)\" = 0 ] &&\n"
            + "    tr '\\000' '\\n' < /proc/\"$pid\"/cmdline | grep -Fxq /data/adb/vr25/acc/accd.sh\n"
            + "}\n"
            + "frozen_group() {\n"
            + "  local group\n"
            + "  freezer=unknown; hierarchy=\n"
            + "  pid_ok || return 0\n"
            + "  group=$(sed -n 's/^[0-9]*:freezer://p' /proc/\"$pid\"/cgroup)\n"
            + "  case \"$group\" in *..*|*[!a-zA-Z0-9/_.:-]*|'') ;; /*)\n"
            + "    if [ \"$group\" = / ]; then freezer=active; return 0; fi\n"
            + "    case \"$(cat \"/dev/freezer$group/freezer.state\" 2>/dev/null)\" in\n"
            + "      FROZEN) freezer=frozen; hierarchy=v1; return 0;; THAWED) freezer=active; return 0;; esac;;\n"
            + "  esac\n"
            + "  group=$(sed -n 's/^0:://p' /proc/\"$pid\"/cgroup)\n"
            + "  case \"$group\" in *..*|*[!a-zA-Z0-9/_.:-]*|'') return 0;; /*)\n"
            + "    case \"$(sed -n 's/^frozen //p' \"/sys/fs/cgroup$group/cgroup.events\" 2>/dev/null)\" in\n"
            + "      1) freezer=frozen; hierarchy=v2;; 0) freezer=active;; esac;;\n"
            + "  esac\n"
            + "}\n"
            + "# Only move this root subprocess out of a v1 freezer before spawning ACC.\n"
            + "prepare_daemon_start() {\n"
            + "  if [ -w /dev/freezer/cgroup.procs ] && grep -Eq '^[0-9]+:freezer:/[^ ]+' /proc/$$/cgroup; then\n"
            + "    echo \"$$\" > /dev/freezer/cgroup.procs || return 1\n"
            + "  fi\n"
            + "}\n";

    // Avoid printing phase/health into the raw ACC settings portion of the response.
    static final String SNAPSHOT = ENV + RUNTIME
            + "hold_setting=unsupported; hold_phase=false; hold_loaded=false; manual_resume=false; scheduled_at=0; trip_target=0; trip_until=0; trip_lo=; trip_hi=\n"
            + "if private_dir; then\n"
            + "  if reg \"$dir/enabled\"; then hold_setting=true; reg \"$dir/holding\" && hold_phase=true\n"
            + "  elif ! has \"$dir/enabled\" && { valid_plugin || legacy_plugin || ! has \"$plugin\"; }; then hold_setting=false; fi\n"
            + "  if $hold_phase && { trip_plugin || v19_plugin || v14_plugin; } && reg \"$dir/resume-once\"; then manual_resume=true; fi\n"
            + "  if { trip_plugin || v19_plugin; } && reg \"$dir/enabled\"; then for plan in \"$dir\"/plan-*; do reg \"$plan\" || continue; tail=${plan##*/plan-}; scheduled_at=${tail%%-*}; break; done; fi\n"
            + "if trip_plugin && reg \"$dir/enabled\"; then\n"
            + "    . \"$plugin\"\n"
            + "    set -- \"$dir\"/trip.*\n"
            + "    if [ \"$#\" = 1 ] && rootward_trip_record \"$1\" && rootward_trip_clock_ok \"$1\" read; then\n"
            + "      trip_target=$rw_goal; trip_until=$rw_until; trip_lo=$rw_lo; trip_hi=$rw_hi\n"
            + "    fi\n"
            + "  fi\n"
            + "  if [ \"$daemon_code\" = 0 ] && known_plugin_loaded; then hold_loaded=true; valid_plugin || echo @hold_update=true; fi\n"
            + "elif secure_parent \"$base\" && secure_parent \"$plugins\" && ! has \"$dir\" && ! has \"$plugin\"; then hold_setting=false; fi\n"
            + "frozen_group; echo @freezer=$freezer\n"
            + "if private_dir && has \"$dir/cold\"; then\n"
            + "  if reg \"$dir/cold\" && IFS= read -r cold < \"$dir/cold\"; then printf '@cold_limits=%s\\n' \"$cold\"; else echo @cold_limits=invalid; fi\n"
            + "fi\n"
            + "if private_dir && reg \"$dir/cold-held\" && reg \"$dir/cold\"; then echo @cold_held=true; fi\n"
            + "if private_dir && tick_plugin_loaded && reg \"$dir/tick\"; then read -r p up at soc < \"$dir/tick\" && [ \"$p\" = \"$daemon_pid\" ] && echo @tick=$at; fi\n"
            + "printf '\\n@hold_setting=%s\\n@hold_phase=%s\\n@hold_loaded=%s\\n@manual_resume=%s\\n' \"$hold_setting\" \"$hold_phase\" \"$hold_loaded\" \"$manual_resume\"\nprintf '@scheduled_at=%s\\n' \"$scheduled_at\"\n"
            + "printf '@trip_target=%s\\n@trip_until=%s\\n@trip_lo=%s\\n@trip_hi=%s\\n' \"$trip_target\" \"$trip_until\" \"$trip_lo\" \"$trip_hi\"\n";

    // Load only the locally verified version which owns this record format.
    private static final String CLEAR_TRIP =
            "clear_trip() { set -- \"$dir\"/trip.*; ! has \"$1\" && return 0; "
            + "trip_plugin && . \"$plugin\" && rootward_trip_clear \"$@\"; }\n";

    private static final String INSTALL =
            "fail() { echo \"$1\"; exit 83; }\numask 077\n"
            + "secure_parent \"$base\" || fail 'ACC 数据目录不可用或权限异常。'\n"
            + "if has \"$dir\"; then private_dir || fail '同名控制目录归属未知。'; fi\n";
    // A valid-looking read from an unknown implementation does not establish
    // support for its write commands. Recheck in the same shell as the write.
    static final String REQUIRE_SUPPORTED =
            "version=$(\"$acc\" -v) && [ \"$(printf '%s\\n' \"$version\" | sed '/^$/d')\" = '"
                    + VERSION + "' ] || { echo '未识别的 ACC 版本，仅允许查看。'; exit 83; }\n";

    private static final String ENABLE =
            "secure_parent \"$plugins\" || fail 'ACC 插件目录不可用或权限异常。'\n"
            + "command -v sha256sum >/dev/null || fail '缺少 SHA-256 工具。请按 ACC 要求安装 BusyBox 并启动守护进程。'\n"
            + "if has \"$plugin\" && ! valid_plugin && ! legacy_plugin; then fail '同名 ACC 插件无法核对归属。'; fi\n"
            + "\"$acc\" -D >/dev/null 2>&1"
            + " || fail '需要已运行的 ACC " + VERSION + "。'\n"
            + "settings=$(\"$acc\" -sp '^(resume_capacity|pause_capacity|resume_temp)=') || fail '无法读取当前阈值。'\n"
            + "lo=$(echo \"$settings\" | sed -n 's/^resume_capacity=//p'); hi=$(echo \"$settings\" | sed -n 's/^pause_capacity=//p')\n"
            + "rt=$(echo \"$settings\" | sed -n 's/^resume_temp=//p'); case \"$rt\" in ''|*[!0-9]*) fail '恢复温度配置与严格回落不兼容。';; esac\n"
            + "[ \"$lo\" -ge 0 ] && [ \"$hi\" -le 100 ] && [ \"$lo\" -lt \"$hi\" ] || fail '需要有效的百分比充电区间。'\n"
            + "stage=$(mktemp -d \"$base/.rootward-install.XXXXXX\") || fail '无法准备安装目录。'\n"
            + "created_plugin=false; migrated=false; newly_enabled=false; restarted=false\n"
            + "cleanup() { result=$?; trap - EXIT; if [ \"$result\" != 0 ]; then\n"
            + "  if $newly_enabled && private_dir; then rm -f \"$dir/enabled\" \"$dir/holding\" \"$dir/resume-once\" \"$dir\"/plan-*; fi\n"
            + "  if $created_plugin && valid_plugin; then rm -f \"$plugin\"; fi\n"
            + "  if $migrated && valid_plugin && [ -f \"$stage/previous\" ]; then\n"
            + "    mv -f \"$stage/previous\" \"$plugin\" && \"$acc\" -D restart </dev/null >/dev/null 2>&1 || :; fi\n"
            + "  if $restarted && ! \"$acc\" -D >/dev/null 2>&1; then \"$acc\" -D start </dev/null >/dev/null 2>&1; fi\n"
            + "fi; rm -rf \"$stage\"; exit \"$result\"; }; trap cleanup EXIT\n"
            + "if ! has \"$dir\"; then mkdir -m 700 \"$stage/state\" && chown 0:0 \"$stage/state\" && echo '" + OWNER + "' > \"$stage/state/owner\""
            + " && mv -Tn \"$stage/state\" \"$dir\" || fail '无法创建归根控制目录。'; fi\n"
            + "private_dir || fail '归根控制目录校验失败。'\n"
            + "for item in enabled holding resume-once loaded-pid loaded-v2-pid loaded-v3-pid loaded-v4-pid loaded-v5-pid loaded-v6-pid loaded-v7-pid loaded-v8-pid seen-health-1 seen-health-2; do if has \"$dir/$item\" && ! reg \"$dir/$item\"; then fail '状态文件归属异常。'; fi; done\n"
            + "if ! valid_plugin; then\n"
            + "  printf %s \"$body\" > \"$stage/plugin\" && chmod 600 \"$stage/plugin\" || fail '准备插件失败。'\n"
            + "  [ \"$(sha256sum \"$stage/plugin\" | cut -d' ' -f1)\" = '" + DIGEST + "' ] && /system/bin/sh -n \"$stage/plugin\" || fail '插件校验失败。'\n"
            + "  if legacy_plugin; then\n"
            + "    set -- \"$dir\"/trip.*; trip_plugin || ! has \"$1\" || fail '旧版插件的控制目录存在未知的出行记录。'\n"

            + "    cp -p \"$plugin\" \"$stage/previous\" && cmp -s \"$stage/previous\" \"$plugin\" && legacy_plugin && mv -f \"$stage/plugin\" \"$plugin\" || fail '升级旧版插件失败。'\n"
            + "    migrated=true\n"
            + "  elif ! has \"$plugin\"; then\n"
            + "    ln \"$stage/plugin\" \"$plugin\" || fail '安装插件失败。'; created_plugin=true\n"
            + "  else fail '同名插件内容已更改。'; fi\n"
            + "fi\n"
            + "valid_plugin || fail '归根插件校验失败。'\n"
            + "if ! reg \"$dir/enabled\"; then\n"
            + "  node=$(sed -n 's/^battCapacity=//p' /dev/.vr25/acc/.batt-interface.sh); soc=\n"
            + "  case \"$node\" in ''|/*|*..*|*[!a-zA-Z0-9_./-]*) ;; *) soc=$(cat \"/sys/class/power_supply/$node\" 2>/dev/null);; esac\n"
            + "  case \"$soc\" in ''|*[!0-9]*) fail '无法获取 ACC 电量。';; esac\n"
            + "  [ \"$soc\" -le 100 ] || fail 'ACC 电量无效。'\n"
            + "  newly_enabled=true\n"
            + "  if [ \"$soc\" -ge \"$hi\" ] || { $seed && [ \"$soc\" -gt \"$lo\" ]; }; then"
            + " touch \"$dir/holding\" || fail '初始化保持状态失败。'; else rm -f \"$dir/holding\" || fail '清除旧状态失败。'; fi\n"
            + "  touch \"$dir/enabled\" || fail '无法启用保持。'; fi\n"
            + "if $migrated || ! loaded; then prepare_daemon_start || fail '无法为 ACC 准备独立运行环境。'; restarted=true; \"$acc\" -D restart </dev/null >/dev/null 2>&1 || fail 'ACC 重启失败。'\n"
            + "  tries=0; until loaded && \"$acc\" -D >/dev/null 2>&1; do tries=$((tries + 1));"
            + " [ \"$tries\" -lt 18 ] || fail 'ACC 未确认载入插件。'; sleep 1; done; fi\n"
            + "trap - EXIT; rm -rf \"$stage\"\n";

    static String command(boolean enable, String body, boolean seed) throws Exception {
        return command(enable, body, seed, "");
    }

    private static String command(boolean enable, String body, boolean seed, String precondition) throws Exception {
        if (!enable) return ENV + INSTALL + CLEAR_TRIP
                + "if has \"$dir\"; then clear_trip && rm -f \"$dir/alarm-lease\" \"$dir/resume-once\" \"$dir\"/plan-* && ! has \"$dir/alarm-lease\" && rm -f \"$dir/enabled\" \"$dir/holding\" || fail '停用保持失败。'; fi\n";
        if (body == null || body.length() > 36000) throw new IOException("归根插件内容异常。");
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        StringBuilder digest = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
            digest.append(Character.forDigit((b & 0xff) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        }
        if (!DIGEST.contentEquals(digest)) throw new IOException("归根插件内容校验失败。");
        return ENV + RUNTIME + INSTALL + REQUIRE_SUPPORTED + precondition + "body='" + body.replace("'", "'\\''") + "'\nseed=" + seed + "\n" + ENABLE;
    }

    private static final String STRICT_ENABLED =
            "private_dir && reg \"$dir/enabled\" || fail '请先启用严格巡航。'\n";
    private static final String WAITING = STRICT_ENABLED
            + "reg \"$dir/holding\" || fail '请先等待进入回落阶段。'\n";
    // A daemon inside ACC's wait_plug may not have removed an expired grant yet.
    private static final String NO_TRIP =
            "set -- \"$dir\"/trip.*\n"
            + "if has \"$1\"; then\n"
            + "  [ \"$#\" = 1 ] && trip_plugin && . \"$plugin\" && rootward_trip_record \"$1\" || fail '存在未能核验的出行记录。'\n"
            + "  previous=$1\n"
            + "  if rootward_trip_clock_ok \"$previous\" read; then\n"
            + "    limits=$(\"$acc\" -sp '^(resume_capacity|pause_capacity|resume_temp)=') || fail '无法核对原出行授权。'\n"
            + "    old_lo=$(echo \"$limits\" | sed -n 's/^resume_capacity=//p'); old_hi=$(echo \"$limits\" | sed -n 's/^pause_capacity=//p')\n"
            + "    old_rt=$(echo \"$limits\" | sed -n 's/^resume_temp=//p')\n"
            + "    [ -n \"$old_lo\" ] && [ -n \"$old_hi\" ] && [ -n \"$old_rt\" ] || fail '无法核对原出行授权。'\n"
            + "    if [ \"$old_lo\" = \"$rw_lo\" ] && [ \"$old_hi\" = \"$rw_hi\" ] && rootward_percent \"$old_rt\"; then fail '请先取消已有出行授权。'; fi\n"
            + "  fi\n"
            + "  rootward_trip_clear \"$previous\" || fail '无法清理已失效的出行授权。'\n"
            + "fi\n";

    private static final String CHECK_SENSORS =
            "iface=/dev/.vr25/acc/.batt-interface.sh\n"
            + "node() {\n"
            + "  raw=$(sed -n \"s/^$1=//p\" \"$iface\") || return 1\n"
            + "  case \"$raw\" in */*) ;; *) return 1;; esac\n"
            + "  case \"${raw%%/*}\" in ''|.|..|*[!a-zA-Z0-9_.:-]*) return 1;; esac\n"
            + "  case \"$1:${raw#*/}\" in battCapacity:capacity|battStatus:status|temp:temp|temp:batt_temp) ;; *) return 1;; esac\n"
            + "  printf \"/sys/class/power_supply/%s\" \"$raw\"\n"
            + "}\n"
            + "cap=$(node battCapacity) && sensor=$(node temp) || fail '无法确认真实电量与温度传感器。'\n"
            + "status=$(node battStatus) || status=\n"
            + "IFS= read -r level < \"$cap\" && rootward_percent \"$level\" || fail '无法获取有效电量。'\n"
            + "mt=$(\"$acc\" -sp '^max_temp=' | sed -n 's/^max_temp=//p')\n"
            + "rootward_checked_sensors \"$dir\" \"$cap\" \"$sensor\" \"$status\" \"$rt\" \"$mt\" || fail '温控配置、实测温度或电池健康状态不允许启动补电。'\n";

    /** The marker records the approved ceiling; ACC owns every charger transition. */
    static String manualCommand(boolean enabled, String pluginBody) throws Exception {
        if (!enabled) return ENV + INSTALL
            + "private_dir || fail '未配置严格巡航。'\n"
            + "rm -f \"$dir/resume-once\" || fail '取消单次继续充电失败。'\n";
        return command(true, pluginBody, false, WAITING) + NO_TRIP
            + "private_dir && valid_plugin && loaded && reg \"$dir/enabled\" && reg \"$dir/holding\" || fail '需要正在等待回落的严格巡航。'\n"
            + ". \"$plugin\"\n" + CHECK_SENSORS
            + "[ \"$level\" -gt \"$lo\" ] && [ \"$level\" -lt \"$hi\" ] || fail '电量须在恢复线和停充上限之间。'\n"
            + "mark=$(mktemp \"$dir/.resume-once.XXXXXX\") || fail '无法准备单次请求。'\n"
            + "trap 'rm -f \"$mark\"' EXIT\n"
            + "printf '%s %s\\n' \"$hi\" \"$lo\" > \"$mark\" && chmod 600 \"$mark\" && mv -f \"$mark\" \"$dir/resume-once\" || fail '保存单次请求失败。'\n"
            + "trap - EXIT; rm -f \"$dir\"/plan-*\n";
    }

    static String scheduleCommand(long seconds, String pluginBody) throws Exception {
        String clear = "rm -f \"$dir\"/plan-* || fail '取消预约失败。'\n";
        if (seconds == 0) return ENV + INSTALL + "private_dir || fail '未配置巡航。'\n" + clear;
        if (seconds < 1_000_000_000L || seconds > 9_999_999_999L) throw new IOException("预约时间无效。");
        return command(true, pluginBody, false, WAITING) + NO_TRIP
            + "private_dir && valid_plugin && loaded && . \"$plugin\" && rootward_clock || fail '无法核对预约时钟。'\n"
            + "now=$rw_now; at=" + seconds + "\n"
            + "[ \"$at\" -gt \"$now\" ] && [ \"$((at - now))\" -le 90000 ] || fail '请选择未来一天内的时间。'\n"
            + "reg \"$dir/enabled\" && reg \"$dir/holding\" && ! has \"$dir/resume-once\" || fail '请在等待回落且未手动补电时预约。'\n"
            + "set -- \"$dir\"/plan-*; ! has \"$1\" || fail '请先取消已有预约。'\n"
            + "stage=$(mktemp \"$dir/.plan.XXXXXX\") || fail '无法准备预约。'\n"
            + "trap 'rm -f \"$stage\"' EXIT\n"
            + "record=$dir/plan-$at-$lo-$hi.${stage##*.}; stamp=\"$rw_boot $rw_up $rw_now\"\n"
            + "echo \"$stamp\" > \"$stage\" && mv -Tn \"$stage\" \"$record\" && ! has \"$stage\" && reg \"$record\" "
            + "&& [ \"$(cat \"$record\")\" = \"$stamp\" ] || fail '未确认保存预约，请刷新。'\n"
            + "trap - EXIT\n";
    }

    /** A separate one-time authorization. ACC owns every physical switch operation. */
    static String tripCommand(int target, int minutes, String pluginBody) throws Exception {
        if (target == 0 && minutes == 0) return ENV + INSTALL + STRICT_DIRECTORY + CLEAR_TRIP
            + "clear_trip || fail '无法取消出行授权。'\n";
        if (target < 1 || target > 100 || minutes < 10 || minutes > 360)
            throw new IOException("请选择有效的出行电量与 10–360 分钟的时限。");
        String existing = STRICT_ENABLED + NO_TRIP
            + "set -- \"$dir\"/plan-*; ! has \"$1\" && ! has \"$dir/resume-once\" || fail '请先取消普通预约或手动继续充电。'\n"
            + "known_plugin_loaded || fail '请先确认已启用并运行严格巡航。'\n";
        return command(true, pluginBody, false, existing) + NO_TRIP
            + "goal=" + target + "\nseconds=" + minutes * 60 + "\n"
            + "private_dir && valid_plugin && loaded && reg \"$dir/enabled\" || fail '需要由受支持的 ACC 守护进程运行严格巡航。'\n"
            + "set -- \"$dir\"/plan-*; ! has \"$1\" && ! has \"$dir/resume-once\" || fail '请先取消普通预约或手动继续充电。'\n"
            + ". \"$plugin\"\n"
            + "rootward_percent \"$goal\" && rootward_percent \"$lo\" && rootward_percent \"$hi\" && [ \"$goal\" -ge \"$hi\" ] || fail '出行目标须介于常规上限及 100% 之间。'\n"
            + CHECK_SENSORS
            + "[ \"$level\" -lt \"$goal\" ] || fail '电量已达到出行目标。'\n"
            + "rootward_clock || fail '无法核实系统时钟和启动时间。'\n"
            + "until=$((rw_now+seconds))\n"
            + "staged=$(mktemp -d \"$dir/.trip.XXXXXX\") || fail '无法准备出行授权。'\n"
            + "trap 'rm -rf \"$staged\"' EXIT\n"
            + "printf '%s %s %s %s %s %s\\n' \"$rw_now\" \"$until\" \"$lo\" \"$hi\" \"$goal\" \"$rw_observed_health\" > \"$staged/request\" &&\n"
            + "  printf '%s %s %s %s\\n' \"$rw_boot\" \"$rw_up\" \"$rw_now\" \"$((rw_up+seconds))\" > \"$staged/clock\" &&\n"
            + "  mv -Tn \"$staged\" \"$dir/trip.${staged##*.}\" && [ ! -e \"$staged\" ] || fail '无法保存出行授权。'\n"
            + "trap - EXIT\n"
            + "record=$dir/trip.${staged##*.}\n"
            + "rootward_trip_record \"$record\" && [ \"$rw_goal\" = \"$goal\" ] && [ \"$rw_until\" = \"$until\" ] && "
            + "rootward_trip_clock_ok \"$record\" read || fail '出行授权回读失败，请刷新查看当前状态。'\n";
    }

    private static final String STRICT_DIRECTORY = "private_dir || fail '未配置严格巡航。'\n";

    private StrictHold() {}
}
