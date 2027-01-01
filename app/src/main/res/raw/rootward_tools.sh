# Called from the signed application, after the same ACC path and ownership checks as StrictHold.
umask 077
fail_tool() { printf '%s\n' "$1"; exit 83; }
number() { case "$1" in ''|*[!0-9]*) return 1;; esac; }
run_file() {
  reg "$dir/recording" && IFS= read -r token < "$dir/recording" || return 1
  case "$token" in run.[a-zA-Z0-9][a-zA-Z0-9][a-zA-Z0-9][a-zA-Z0-9][a-zA-Z0-9][a-zA-Z0-9]) ;; *) return 1;; esac
  trace="$dir/$token"; reg "$trace"
}
current_limit() {
  local value
  value=$("$acc" -sp '^max_charging_current=' | sed -n 's/^max_charging_current=/limit:/p')
  case "$value" in limit:) echo default;; limit:*) value=${value#limit:}; number "$value" && [ "$value" -le 9999 ] && echo "$value";; *) return 1;; esac
}
check_version() {
  [ "$("$acc" -v | sed '/^$/d')" = 'v2023.10.16 (202310160)' ] || fail_tool '此版 ACC 尚未适配。'
}
control_dir() {
  secure_parent "$base" || fail_tool 'ACC 数据目录不可用。'
  controls=$base/rootward-controls
  if ! has "$controls"; then mkdir -m 700 "$controls" || fail_tool '无法创建配置记录。'; fi
  [ ! -L "$controls" ] && [ "$(stat -c %u:%g:%a "$controls")" = 0:0:700 ] || fail_tool '保存目录权限异常。'
  if has "$controls/control.lock"; then reg "$controls/control.lock" || fail_tool '锁文件归属异常。'; fi
  : >> "$controls/control.lock" || fail_tool '无法创建锁文件。'
  # Android mksh closes extra descriptors on exec. This dedicated command can lend stdin to flock.
  exec 0< "$controls/control.lock"
  flock -n 0 || fail_tool '另一项操作正在进行。'
}
rate_supported() {
  local list=/dev/.vr25/acc/ch-curr-ctrl-files
  gauge=/sys/class/power_supply/battery/constant_charge_current
  [ -r "$gauge" ] && [ -e /dev/.vr25/acc/.ch-curr-read ] &&
    grep -Eq '^(battery/|/sys/class/power_supply/battery/)constant_charge_current::v000::[0-9]+$' "$list"
}
restore_rate() {
  local original=$1
  [ "$original" != default ] || original=-
  "$acc" -sc "$original" </dev/null >/dev/null 2>&1
}
do_tool() {
  local action=$1 arg=${2:-0} extra=${3:-0} previous rate actual old token trace pid freezer hierarchy
  local saved_pid saved_group beat_pid beat_up beat_wall beat_level resume lease
  case "$action" in
    status|recover)
      frozen_group
      if [ "$action" = recover ]; then
        [ "$freezer/$hierarchy" = frozen/v1 ] || fail_tool '没有可单独恢复的已冻结 ACC 进程。'
        saved_pid=$pid
        [ -w /dev/freezer/cgroup.procs ] && pid_ok && [ "$saved_pid" = "$pid" ] || fail_tool 'ACC 进程已变更，请刷新。'
        # Move only ACC and its verified sleep child. Other apps in this group stay untouched.
        saved_group=$(sed -n 's/^[0-9]*:freezer://p' /proc/"$pid"/cgroup)
        for child in $(cat "/dev/freezer$saved_group/cgroup.procs"); do
          [ "$child" != "$pid" ] && [ "$(cat /proc/"$child"/comm 2>/dev/null)" = sleep ] &&
            [ "$(awk '/^PPid:/{print $2}' /proc/"$child"/status 2>/dev/null)" = "$pid" ] &&
            echo "$child" > /dev/freezer/cgroup.procs || :
        done
        pid_ok && [ "$pid" = "$saved_pid" ] && echo "$pid" > /dev/freezer/cgroup.procs || fail_tool '系统拒绝恢复 ACC。'
        frozen_group
        [ "$freezer" = active ] || fail_tool '尚未确认 ACC 已解冻。'
      fi
      printf 'freezer=%s\nhierarchy=%s\n' "$freezer" "$hierarchy"
      if private_dir; then
        if valid_plugin && loaded; then
          echo plugin=current
          if reg "$dir/tick" && read -r beat_pid beat_up beat_wall beat_level < "$dir/tick" &&
              [ "$beat_pid" = "$daemon_pid" ] && number "$beat_wall"; then echo "tick=$beat_wall"; fi
        elif legacy_plugin; then echo plugin=previous; fi
        run_file && echo recording=true
        if reg "$dir/cold"; then cat "$dir/cold" | sed 's/^/cold=/'; fi
        resume=$("$acc" -sp '^resume_temp=' | sed -n 's/^resume_temp=//p'); resume=${resume%r}
        number "$resume" && echo "resume_temp=$resume"
        reg "$dir/cold-held" && echo cold_hold=true
      fi
      rate_supported && echo current_sensor=true
      if rate_supported; then echo "driver_ua=$(cat "$gauge")"; fi
      echo "rate=$(current_limit)"
      if reg "$base/rootward-controls/slow"; then sed 's/^/saved_rate=/' "$base/rootward-controls/slow"; fi
      ;;
    cycle-start|cycle-stop|cycle-read|cold)
      private_dir || fail_tool '请先开启跨插拔巡航。'
      case "$action" in
        cycle-read) if run_file; then tail -n 1400 "$trace"; else echo '尚未开始验证。'; fi;;
        cycle-stop) if run_file; then rm -f "$dir/recording" "$trace"; fi;;
        *) valid_plugin && loaded && reg "$dir/enabled" || fail_tool '请先载入新版巡航插件。'
           if [ "$action" = cold ]; then
             if [ "$arg" = 0 ] && [ "$extra" = 0 ]; then
               rm -f "$dir/cold" "$dir/cold-held" && ! has "$dir/cold" && ! has "$dir/cold-held" ||
                 fail_tool '未确认移除低温保护设置。'
               return 0
             fi
             number "$arg" && number "$extra" && [ "$arg" -ge 0 ] && [ "$arg" -lt "$extra" ] && [ "$extra" -le 25 ] ||
                fail_tool '恢复线应高于暂停线且不超过 25°C。'
             resume=$("$acc" -sp '^resume_temp=' | sed -n 's/^resume_temp=//p'); resume=${resume%r}
             number "$resume" && [ "$extra" -le "$resume" ] ||
               fail_tool '回温线不能高于 ACC 恢复温度，请核对温控设置。'
             if has "$dir/cold"; then reg "$dir/cold" || fail_tool '低温设置文件异常。'; fi
             t=$(mktemp "$dir/.cold.XXXXXX") && echo "$arg $extra" > "$t" && mv -f "$t" "$dir/cold" &&
               reg "$dir/cold" && [ "$(cat "$dir/cold")" = "$arg $extra" ] || fail_tool '未确认低温设置。'
           else
             if ! run_file; then
               trace=$(mktemp "$dir/run.XXXXXX") && echo "${trace##*/}" > "$dir/.recording" &&
                 mv -f "$dir/.recording" "$dir/recording" || fail_tool '无法开始记录。'
             fi
           fi;;
      esac;;
    alarm-clear)
      private_dir || fail_tool '无法核对巡航目录，尚未确认撤销。'
      if has "$dir/alarm-lease"; then
        reg "$dir/alarm-lease" && rm -f "$dir/alarm-lease" && ! has "$dir/alarm-lease" ||
          fail_tool '未确认闹钟授权已撤销。'
      fi
      echo alarm=cleared;;
    alarm)
      private_dir && valid_plugin && loaded && reg "$dir/enabled" || fail_tool '新版巡航未运行。'
      now=$(date +%s) && number "$now" && read -r up _ < /proc/uptime ||
        fail_tool '无法核实闹钟时限。'
      up=${up%%.*}; number "$up" || fail_tool '无法核实启动时间。'
      number "$arg" && [ "$arg" -gt "$now" ] && [ "$((arg-now))" -le 21600 ] || fail_tool '闹钟窗口已过期。'
      eval_bounds=$("$acc" -sp '^(resume_capacity|pause_capacity)=')
      lo=$(echo "$eval_bounds" | sed -n 's/^resume_capacity=//p'); hi=$(echo "$eval_bounds" | sed -n 's/^pause_capacity=//p')
      number "$lo" && number "$hi" && number "$extra" && [ "$lo" -lt "$hi" ] && [ "$extra" -ge "$hi" ] && [ "$extra" -le 100 ] || fail_tool '目标与当前巡航区间不兼容。'
      boot=$(cat /proc/sys/kernel/random/boot_id) && [ -n "$boot" ] || fail_tool '缺少启动周期信息。'
      if has "$dir/alarm-lease"; then reg "$dir/alarm-lease" || fail_tool '授权记录异常。'; fi
      lease="$arg $extra $lo $hi $boot $now $up"
      t=$(mktemp "$dir/.alarm.XXXXXX") && echo "$lease" > "$t" &&
        mv -f "$t" "$dir/alarm-lease" && reg "$dir/alarm-lease" && [ "$(cat "$dir/alarm-lease")" = "$lease" ] ||
        fail_tool '未确认更新闹钟授权。'
      echo alarm=recorded;;
    slow|undo)
      check_version; control_dir
      "$acc" -D >/dev/null 2>&1 || fail_tool '请先启动 ACC。'
      rate_supported || fail_tool 'ACC 未识别可读回的电池恒流接口。'
      rate=$(current_limit) || fail_tool '原有电流配置无法识别。'
      if [ "$action" = undo ]; then
        reg "$controls/slow" && read -r previous requested < "$controls/slow" || fail_tool '未保存需要恢复的限流档。'
        [ "$previous" = default ] || number "$previous" || fail_tool '原档位无法识别。'
        if [ "$rate" != "$previous" ]; then
          [ "$rate" = "$requested" ] || fail_tool '限流值已由其他工具修改，请检查。'
          restore_rate "$previous" && [ "$(current_limit)" = "$previous" ] || fail_tool '尚未确认恢复，原档位已保留。'
        fi
        rm -f "$controls/slow"; echo '已恢复原 ACC 电流配置。'; return
      fi
      case "$arg" in 500|750|1000) ;; *) fail_tool '档位不支持。';; esac
      ! has "$controls/slow" || fail_tool '请先恢复上次的限流档。'
      [ "$rate" = default ] || fail_tool '原配置已有自定义限流，保留其驱动映射。'
      actual=$(cat "$gauge"); number "$actual" && [ "$actual" -gt "$((arg*1000))" ] || fail_tool '当前驱动限值没有高于所选档位。'
      echo "$rate $arg" > "$controls/.slow" && mv -f "$controls/.slow" "$controls/slow" || fail_tool '无法保存原档位。'
      if "$acc" -sc "$arg" </dev/null >/dev/null 2>&1 && [ "$(current_limit)" = "$arg" ] &&
          [ "$(cat "$gauge")" = "$((arg*1000))" ]; then echo "已核对 ACC 与驱动均接受 ${arg} mA。"; return; fi
      # A partially applied ACC call can touch hardware even if the saved setting stayed empty.
      actual=$(current_limit)
      if { [ "$actual" = "$rate" ] || [ "$actual" = "$arg" ]; } && restore_rate "$rate" && [ "$(current_limit)" = "$rate" ]; then
        rm -f "$controls/slow"; fail_tool '设备未确认限流，已恢复原 ACC 配置。'; fi
      fail_tool '限流回执不完整，请点恢复原限流并核对。';;
    *) fail_tool '未知操作。';;
  esac
  return 0
}
