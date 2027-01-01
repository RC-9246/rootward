#!/system/bin/sh
# Rootward plug-in for ACC v2023.10.16 (Android mksh).
# The verified installer also sources these helpers to create/read the same
# record format. An immutable request has a unique directory. Only the daemon
# updates its small clock checkpoint. Cancellation cannot resurrect a request.
rootward_uint() {
  case "$1" in 0|[1-9]|[1-9][0-9]*) ;; *) return 1;; esac
  case "$1" in *[!0-9]*) return 1;; esac
  [ "${#1}" -le 10 ]
}

rootward_boot_id() {
  case "$1" in ????????-????-????-????-????????????) ;; *) return 1;; esac
  case "$1" in *[!0-9a-f-]*) return 1;; esac
}

rootward_clock() {
  rw_now=$(date +%s) && IFS=' ' read -r rw_up _ < /proc/uptime &&
    IFS= read -r rw_boot < /proc/sys/kernel/random/boot_id || return 1
  rw_up=${rw_up%%.*}
  rootward_uint "$rw_now" && [ "${#rw_now}" = 10 ] && rootward_uint "$rw_up" || return 1
  rootward_boot_id "$rw_boot"
}

rootward_trip_dir() {
  local suffix=${1##*/trip.}
  case "$suffix" in ??????) ;; *) return 1;; esac
  case "$suffix" in *[!a-zA-Z0-9]*) return 1;; esac
  [ -d "$1" ] && [ ! -L "$1" ]
}

# Only remove files belonging to this format. A foreign directory in the
# private data tree is never recursively deleted.
rootward_trip_clear() {
  local record part
  for record in "$@"; do
    [ -e "$record" ] || [ -L "$record" ] || continue
    rootward_trip_dir "$record" && [ "$(stat -c '%u:%g:%a' "$record")" = '0:0:700' ] || return 1
    for part in "$record/request" "$record/clock" "$record/health-1" "$record/health-2" "$record"/.clock.*; do
      [ -e "$part" ] || [ -L "$part" ] || continue
      [ -f "$part" ] && [ ! -L "$part" ] && [ "$(stat -c '%u:%g:%a' "$part")" = '0:0:600' ] &&
        rm -f "$part" || return 1
    done
    rmdir "$record" || return 1
  done
}

rootward_trip_record() {
  rootward_trip_dir "$1" && [ -f "$1/request" ] && [ ! -L "$1/request" ] &&
    [ -f "$1/clock" ] && [ ! -L "$1/clock" ] &&
    [ "$(stat -c '%u:%g:%a' "$1" "$1/request" "$1/clock")" = '0:0:700
0:0:600
0:0:600' ] &&
    IFS=' ' read -r rw_start rw_until rw_lo rw_hi rw_goal rw_health extra < "$1/request" || return 1
  rootward_uint "$rw_start" && [ "${#rw_start}" = 10 ] &&
    rootward_uint "$rw_until" && [ "${#rw_until}" = 10 ] &&
    rootward_percent "$rw_lo" && rootward_percent "$rw_hi" && rootward_percent "$rw_goal" &&
    [ "$rw_lo" -lt "$rw_hi" ] && [ "$rw_hi" -le "$rw_goal" ] &&
    [ "$((rw_until-rw_start))" -ge 600 ] && [ "$((rw_until-rw_start))" -le 21600 ] &&
    [ -z "$extra" ] || return 1
  case "$rw_health" in 0|1|2|3) ;; *) return 1;; esac
}

rootward_trip_clock_ok() {
  local record=$1 mode=$2 boot up wall end extra remaining
  rootward_clock && [ "$rw_now" -ge "$rw_start" ] && [ "$rw_now" -lt "$rw_until" ] &&
    [ -f "$record/clock" ] && [ ! -L "$record/clock" ] &&
    IFS=' ' read -r boot up wall end extra < "$record/clock" &&
    rootward_boot_id "$boot" && rootward_uint "$up" && rootward_uint "$wall" && rootward_uint "$end" &&
    [ -z "$extra" ] && [ "$wall" -ge "$rw_start" ] && [ "$wall" -lt "$rw_until" ] &&
    [ "$end" -gt "$up" ] && [ "$((end-up))" -le 21600 ] || return 1
  if [ "$rw_boot" = "$boot" ]; then
    [ "$rw_up" -ge "$up" ] && [ "$rw_up" -lt "$end" ] &&
      [ "$rw_now" -ge "$((wall+rw_up-up-1))" ] || return 1
    # Wall time can advance. Never move a monotonic deadline later.
    remaining=$((rw_until-rw_now))
    [ "$((rw_up+remaining))" -ge "$end" ] || end=$((rw_up+remaining))
    [ "$((rw_up-up))" -ge 60 ] || [ "$rw_now" -gt "$((wall+rw_up-up+1))" ] || return 0
  else
    # The RTC bridges a cold boot. Charge the last uncheckpointed minute
    # against the remaining allowance even if the device rebooted sooner.
    [ "$rw_now" -ge "$wall" ] || return 1
    remaining=$((end-up-60))
    [ "$remaining" -le "$((rw_until-rw_now))" ] || remaining=$((rw_until-rw_now))
    [ "$remaining" -gt 0 ] || return 1
    end=$((rw_up+remaining))
  fi
  [ "$mode" = write ] || return 0
  local checkpoint
  checkpoint=$(mktemp "$record/.clock.XXXXXX") || return 1
  (umask 077; printf '%s %s %s %s\n' "$rw_boot" "$rw_up" "$rw_now" "$end" > "$checkpoint" &&
    mv -f "$checkpoint" "$record/clock") || { rm -f "$checkpoint"; return 1; }
}

# Capacity/temperature come from ACC's selected real sysfs nodes. Some
# supplies omit health entirely. Once observed, it must remain readable/Good.
rootward_trip_sensors() {
  local source=$1 sensor=$2 status=$3 resume=$4 maximum=$5 needed=$6 node health heat bit=1 good=true
  rw_observed_health=0
  for node in "${source%/*}/health" "${status%/*}/health"; do
    if [ "$bit" = 2 ] && { [ -z "$status" ] || [ "$node" = "${source%/*}/health" ]; }; then break; fi
    if [ -e "$node" ] || [ -L "$node" ]; then
      rw_observed_health=$((rw_observed_health|bit))
      IFS= read -r health 2>/dev/null < "$node" && [ "$health" = Good ] || good=false
    fi
    bit=2
  done
  $good && [ "$((rw_observed_health & needed))" = "$needed" ] &&
    rootward_percent "$resume" && rootward_percent "$maximum" && [ "$resume" -gt 0 ] &&
    [ "$maximum" -gt "$resume" ] && [ "$maximum" -le 50 ] || return 1
  case "$sensor" in */temp|*/batt_temp) ;; *) return 1;; esac
  IFS= read -r heat 2>/dev/null < "$sensor" && [ "${#heat}" -le 3 ] && rootward_uint "$heat" &&
    [ "$heat" -gt 0 ] && [ "$heat" -lt "$((maximum*10))" ]
}

rootward_percent() {
  case "$1" in 0|[1-9]|[1-9][0-9]|100) return 0 ;; *) return 1 ;; esac
}

# A missing health node is permissible only on a gauge that never exposed one.
# Remember even a failed reading during preflight or before a daemon restart.
rootward_checked_sensors() {
  local state=$1 needed=0 bit marker accepted=true
  for bit in 1 2; do
    marker="$state/seen-health-$bit"
    if [ -e "$marker" ] || [ -L "$marker" ]; then
      [ -f "$marker" ] && [ ! -L "$marker" ] || return 1
      needed=$((needed|bit))
    fi
  done
  rootward_trip_sensors "$2" "$3" "$4" "$5" "$6" "$needed" || accepted=false
  for bit in 1 2; do
    if [ "$((rw_observed_health & bit))" != 0 ] && [ "$((needed & bit))" = 0 ]; then
      (umask 077; : > "$state/seen-health-$bit") || return 1
    fi
  done
  $accepted
}

# ACC sources plug-ins before assigning isAccd and versionCode. Only its daemon
# defines these two capacity predicates and already owns acc.lock at this point.
command -v _ge_pause_cap >/dev/null 2>&1 && command -v _le_resume_cap >/dev/null 2>&1 || return 0
grep -qx 'versionCode=202310160' "$execDir/module.prop" || return 0
IFS= read -r rootward_owner < "$TMPDIR/acc.lock" && [ "$rootward_owner" = "$$" ] || return 0
command -v rootward_original_pause >/dev/null 2>&1 && return 0

# Copy the definitions from this daemon, retaining ACC's exact voltage,
# thermal override and device-specific behaviour outside a percentage hold.
rootward_copy() {
  local body
  body=$(typeset -f "$1") || return 1
  case "$body" in
    "$1"*) eval "$2${body#"$1"}" ;;
    *) return 1 ;;
  esac
}
rootward_copy _ge_pause_cap rootward_original_pause &&
  rootward_copy _le_resume_cap rootward_original_resume &&
  rootward_copy src_cfg rootward_original_config || return 0

# ACC uses this predicate inside its cooldown loop as well as its dispatcher.
if command -v _lt_pause_cap >/dev/null 2>&1; then
  rootward_copy _lt_pause_cap rootward_original_below_cap || return 0
  _lt_pause_cap() {
    if $rootward_strict; then
      rootward_protected && return 1
      if rootward_trip; then return 0; elif [ "$?" = 2 ]; then return 1; fi
    fi
    rootward_original_below_cap
  }
fi

# Cooldown has a nested loop which otherwise does not call _ge_pause_cap.
# Apply the same hold to each cooldown continuation after ACC refreshes config.
if command -v below_abs_lims >/dev/null 2>&1; then
  rootward_copy below_abs_lims rootward_original_below || return 0
  below_abs_lims() {
    rootward_cooling_override=false
    rootward_original_below || return 1
    if $rootward_strict; then
      rootward_protected && return 1
      if rootward_trip; then rootward_cooling_override=true; return 0; elif [ "$?" = 2 ]; then return 1; fi
      if $rootward_waiting; then rootward_resume_once || return 1; fi
      rootward_cooling_override=true
    fi
    return 0
  }
fi

# Both the stock resume path and pulse cooldown can sleep between deciding
# and switching on. Recheck ordinary charging too: SOC or limits can change
# while waiting. The local edge survives ACC's recursive ghost-charge wait.
rootward_cooling_override=false
rootward_resuming_override=false
if command -v enable_charging >/dev/null 2>&1; then
  rootward_copy enable_charging rootward_original_enable || return 0
  enable_charging() {
    local rootward_edge=${rootward_edge:-}
    if [ "$config" = "$dataDir/config.txt" ]; then
      if $rootward_resuming_override; then rootward_edge=resume
      elif $rootward_cooling_override && [ "${cooldown:-false}" = true ]; then rootward_edge=cooling; fi
    fi
    rootward_resuming_override=false
    if [ -n "$rootward_edge" ]; then
      local allowed=false
      if src_cfg && $rootward_strict && temp_ok; then
        case "$rootward_edge" in
          resume) if _le_resume_cap; then allowed=true; fi ;;
          cooling) if ! _ge_pause_cap; then allowed=true; fi ;;
        esac
      fi
      rootward_resuming_override=false
      if ! $allowed; then
        # The ordinary path has already reaped its force-off worker.
        if [ "$rootward_edge" = resume ] && [ "${chDisabledByAcc:-false}" = true ] &&
            [ "${forceOff:-false}" = true ]; then force_off; fi
        return 0
      fi
    fi
    rootward_protected && return 0
    rootward_original_enable "$@"
  }
fi

rootward_dir="$dataDir/rootward-hold"
rootward_loaded=false
rootward_strict=false
rootward_waiting=false

# On the OnePlus switch, removing USB power clears the driver's disable vote.
# Its battery status/current may still look idle on reconnect, or may keep
# reporting Charging briefly after a successful stop. Only handle the exact
# switch the owner pinned in ACC and use the same hold/override decision as ACC.
rootward_oneplus_hold() {
  $rootward_strict && $rootward_waiting && [ "$config" = "$dataDir/config.txt" ] &&
    [ "${chargingSwitch[*]-}" = 'battery/op_disable_charge 0 1 --' ] &&
    [ -f "$rootward_dir/enabled" ] && [ -f "$rootward_dir/holding" ] && _ge_pause_cap
}

rootward_stop_oneplus() {
  local gate
  # ACC's generic switch discovery can flip a switch back on when the battery
  # status lags. This switch has a binary readback. Retry a missed stop on the
  # next poll and leave normal current/status reporting independent of the vote.
  if (flip_sw off) && IFS= read -r gate 2>/dev/null < battery/op_disable_charge && [ "$gate" = 1 ]; then
    chDisabledByAcc=true
    (set +eux; eval '${runCmdOnPause-}') || :
  fi
  return 0
}

if command -v disable_charging >/dev/null 2>&1 && command -v flip_sw >/dev/null 2>&1; then
  rootward_copy disable_charging rootward_original_disable || return 0
  disable_charging() {
    if [ "$#" = 0 ] && rootward_oneplus_hold; then
      rootward_stop_oneplus
    else
      rootward_original_disable "$@"
    fi
  }
fi

# Return 0 to allow a temporary capacity override, 1 for the regular phase,
# or 2 to pause while an active authorization lacks a safe sensor sample.
# Alarm authorization is renewed by the Android observer. Expire rapidly if the app
# loses contact, the clock changes or the user starts a different authorization.
rootward_alarm() {
  [ -f "$rootward_dir/alarm-lease" ] || return 1
  local end goal low high boot wall start up now level hfile health rw_observed_health
  read -r end goal low high boot wall start < "$rootward_dir/alarm-lease" || return 1
  rootward_percent "$goal" && [ "${capacity[2]-}" = "$low" ] && [ "${capacity[3]-}" = "$high" ] || return 1
  [ "$boot" = "$(cat /proc/sys/kernel/random/boot_id)" ] || return 1
  read -r up _ < /proc/uptime || return 1; up=${up%%.*}; now=$(date +%s) || return 1
  [ "$up" -ge "$start" ] && [ "$((up-start))" -le 120 ] && [ "$now" -lt "$end" ] &&
    [ "$now" -ge "$((wall+up-start-2))" ] && [ "$now" -le "$((wall+up-start+2))" ] || return 1
  set -- "$rootward_dir"/plan-*
  [ ! -f "$1" ] && [ ! -f "$rootward_dir/resume-once" ] || return 1
  [ "$(cat "$rootward_dir/alarm-finished" 2>/dev/null)" != "$end" ] || return 1
  IFS= read -r level < "$battCapacity" && rootward_percent "$level" || return 2
  if [ "$level" -ge "$high" ] && ! $rootward_waiting; then
    (umask 077; : > "$rootward_dir/holding") || return 2
    rootward_waiting=true
  fi
  if [ "$level" -ge "$goal" ]; then (umask 077; echo "$end" > "$rootward_dir/alarm-finished"); return 1; fi
  # Demand a positive health read from the main gauge or ACC's chosen status gauge.
  hfile="${battCapacity%/*}/health"; [ -e "$hfile" ] || hfile="${battStatus%/*}/health"
  IFS= read -r health 2>/dev/null < "$hfile" && [ "$health" = Good ] || return 2
  rootward_trip_sensors "$battCapacity" "${temp:-}" "${battStatus:-}" "${temperature[2]-}" "${temperature[1]-}" 0 || return 2
  return 0
}

rootward_trip() {
  local record rw_start rw_until rw_lo rw_hi rw_goal rw_health rw_observed_health
  local rw_now rw_up rw_boot level extra bit marker sensors_ok=true
  set -- "$rootward_dir"/trip.*
  if [ ! -d "$1" ]; then rootward_alarm; return $?; fi
  if [ "$#" -ne 1 ]; then rootward_trip_clear "$@" || :; return 1; fi
  record=$1
  if ! rootward_trip_record "$record" || [ ! -f "$rootward_dir/enabled" ] ||
      [ "${capacity[2]-}" != "$rw_lo" ] || [ "${capacity[3]-}" != "$rw_hi" ] ||
      ! rootward_percent "${temperature[2]-}" || ! rootward_trip_clock_ok "$record" write; then
    rootward_trip_clear "$record" || :; return 1
  fi
  IFS= read -r level 2>/dev/null < "$battCapacity" && rootward_percent "$level" || return 2
  if [ "$level" -ge "$rw_hi" ] && ! $rootward_waiting; then
    (umask 077; : > "$rootward_dir/holding") || return 2
    rootward_waiting=true
  fi
  if [ "$level" -ge "$rw_goal" ]; then rootward_trip_clear "$record" || :; return 1; fi
  # Each distinct gauge which ever reports health must stay available. A
  # second Good gauge cannot mask a missing gauge that previously reported Cold.
  for bit in 1 2; do
    marker="$record/health-$bit"
    if [ -e "$marker" ] || [ -L "$marker" ]; then
      [ -f "$marker" ] && [ ! -L "$marker" ] &&
        [ "$(stat -c '%u:%g:%a' "$marker")" = '0:0:600' ] || return 2
      rw_health=$((rw_health|bit))
    fi
  done
  rootward_trip_sensors "$battCapacity" "${temp:-}" "${battStatus:-}" "${temperature[2]-}" "${temperature[1]-}" "$rw_health" || sensors_ok=false
  for bit in 1 2; do
    if [ "$((rw_observed_health & bit))" != 0 ] && [ "$((rw_health & bit))" = 0 ]; then
      (umask 077; : > "$record/health-$bit") || return 2
    fi
  done
  $sensors_ok || return 2
  [ -d "$record" ] && [ -f "$rootward_dir/enabled" ]
}

# Each reservation has a unique path. Removing an expired record cannot
# remove a newer one created concurrently by the app.
rootward_schedule() {
  local lo=$1 hi=$2 level=$3 record name at expected_lo expected_hi now
  set -- "$rootward_dir"/plan-*
  [ -f "$1" ] || return 1
  if [ "$#" -ne 1 ]; then rm -f "$@"; return 1; fi
  record=$1
  name=${record##*/plan-}
  at=${name%%-*}; name=${name#*-}
  expected_lo=${name%%-*}; name=${name#*-}; expected_hi=${name%%.*}
  case "$at" in ??????????) ;; *) rm -f "$record"; return 1;; esac
  case "$at" in *[!0-9]*) rm -f "$record"; return 1;; esac
  if ! $rootward_waiting || [ "$lo" != "$expected_lo" ] || [ "$hi" != "$expected_hi" ] ||
      [ "$level" -le "$lo" ] || [ "$level" -ge "$hi" ]; then
    rm -f "$record"; return 1
  fi
  # New schedules bind the absolute start to a monotonic clock. A wall-clock
  # rollback cannot extend a one-hour grant, including after a daemon restart.
  # On a cold boot only the original absolute window can survive. Empty plans
  # created by older versions keep their original wall-clock-only semantics.
  if [ -s "$record" ]; then
    local issued_boot issued_up issued_wall suffix rw_now rw_boot rw_up elapsed
    rootward_clock || return 1
    if ! { IFS=' ' read -r issued_boot issued_up issued_wall suffix < "$record" &&
        [ -z "$suffix" ] && rootward_boot_id "$issued_boot" &&
        rootward_uint "$issued_up" && rootward_uint "$issued_wall" &&
        [ "${#issued_wall}" = 10 ] && [ "$issued_wall" -lt "$at" ] &&
        [ "$((at-issued_wall))" -le 90000 ] && [ "$rw_now" -ge "$issued_wall" ]; }; then
      rm -f "$record"; return 1
    fi
    now=$rw_now
    if [ "$rw_boot" = "$issued_boot" ]; then
      elapsed=$((rw_up-issued_up))
      if [ "$elapsed" -lt 0 ] || [ "$elapsed" -ge "$((at-issued_wall+3600))" ] ||
          [ "$now" -lt "$((issued_wall+elapsed-2))" ]; then
        rm -f "$record"; return 1
      fi
    fi
  else
    now=$(date +%s) && rootward_uint "$now" || return 1
  fi
  if [ "$now" -lt "$at" ]; then return 1; fi
  if [ "$((now - at))" -ge 3600 ]; then rm -f "$record"; return 1; fi
  # The shared sensor gate covers manual and scheduled grants, including
  # already-charging, cooldown and post-sleep decisions.
  return 0
}

rootward_refresh() {
  rootward_strict=false
  rootward_waiting=false
  [ "${isAccd:-false}" = true ] && [ -d "$rootward_dir" ] && [ ! -L "$rootward_dir" ] || return 0
  # misc_stuff can select a custom profile after plug-ins were sourced.
  if [ "$config" != "$dataDir/config.txt" ]; then
    # ACC also makes ephemeral profiles in its own runtime for switch control.
    case "$config" in
      "$TMPDIR"/*) ;;
      *) if $rootward_loaded; then
           rootward_trip_clear "$rootward_dir"/trip.* || :
           rm -f "$rootward_dir/loaded-v8-pid"
           rootward_loaded=false
         fi;;
    esac
    return 0
  fi

  if ! $rootward_loaded; then
    [ "$(stat -c '%u:%g:%a' "$rootward_dir")" = '0:0:700' ] || return 0
    # Publish inside the root-owned directory rather than ACC's shared tmpfs.
    (umask 077; printf '%s\n' "$$" > "$rootward_dir/loaded-v8-pid.new" &&
      mv -f "$rootward_dir/loaded-v8-pid.new" "$rootward_dir/loaded-v8-pid") || return 0
    rootward_loaded=true
  fi

  [ -f "$rootward_dir/enabled" ] || return 0
  local lower=${capacity[2]-} upper=${capacity[3]-} level
  if ! rootward_percent "$lower" || ! rootward_percent "$upper" || [ "$lower" -ge "$upper" ]; then
    # An external switch to voltage mode invalidates the old percentage phase.
    [ ! -f "$rootward_dir/holding" ] || rm -f "$rootward_dir/holding"
    [ ! -f "$rootward_dir/resume-once" ] || rm -f "$rootward_dir/resume-once"
    rootward_trip_clear "$rootward_dir"/trip.* || :
    rm -f "$rootward_dir"/plan-*
    return 0
  fi

  rootward_strict=true
  offMid=false   # ACC otherwise infers a stop from a mid-band daemon restart.
  [ ! -f "$rootward_dir/holding" ] || rootward_waiting=true
  # ACC can short-circuit its capacity test on a hot sample. Remember any
  # health node seen here even if the next, cooler sample loses that node.
  rootward_protected || :
  rootward_trip || :
  IFS= read -r level 2>/dev/null < "$battCapacity" && rootward_percent "$level" || return 0
  rootward_schedule "$lower" "$upper" "$level" || :
  if [ -f "$rootward_dir/resume-once" ]; then
    if $rootward_waiting && rootward_manual_matches && [ "$level" -lt "$upper" ]; then
      # Keep the original hold latched while the one-shot temporarily masks it.
      # Cancellation restores the original phase even between cable connections.
      return 0
    fi
    rm -f "$rootward_dir/resume-once" || return 0
  fi
  if [ "$level" -ge "$upper" ] && ! $rootward_waiting; then
    rootward_waiting=true
    (umask 077; : > "$rootward_dir/holding") || :
  elif [ "$level" -le "$lower" ] && $rootward_waiting; then
    if rm -f "$rootward_dir/holding"; then rootward_waiting=false; fi
  fi
}

# Keep the cold latch separate from ACC's upper-temperature hysteresis.
rootward_cold() {
  [ "${rootward_strict:-false}" = true ] && [ -f "$rootward_dir/cold" ] || return 1
  local low warm heat magnitude resume=${temperature[2]-}
  read -r low warm < "$rootward_dir/cold" && rootward_percent "$low" && rootward_percent "$warm" &&
    [ "$low" -lt "$warm" ] && [ "$warm" -le 25 ] && rootward_percent "${resume%r}" &&
    [ "$warm" -le "${resume%r}" ] || return 0
  case "${temp:-}" in */temp|*/batt_temp) ;; *) return 0;; esac
  IFS= read -r heat 2>/dev/null < "$temp" || return 0
  magnitude=${heat#-}; rootward_uint "$magnitude" && [ "$magnitude" -le 1500 ] || return 0
  if [ "$heat" -le "$((low*10))" ]; then
    [ -f "$rootward_dir/cold-held" ] || (umask 077; : > "$rootward_dir/cold-held")
    return 0
  fi
  if [ -f "$rootward_dir/cold-held" ]; then
    [ "$heat" -ge "$((warm*10))" ] && rm -f "$rootward_dir/cold-held" || return 0
  fi
  return 1
}

# Do not change the capacity phase when the sensor gate closes.
rootward_protected() {
  [ "${rootward_strict:-false}" = true ] && [ "$config" = "$dataDir/config.txt" ] || return 1
  local level rw_observed_health resume=${temperature[2]-} blocked=false
  rootward_cold && blocked=true
  rootward_checked_sensors "$rootward_dir" "$battCapacity" "${temp:-}" "${battStatus:-}" "${resume%r}" "${temperature[1]-}" || blocked=true
  IFS= read -r level 2>/dev/null < "$battCapacity" && rootward_percent "$level" || blocked=true
  $blocked
}

# Read the actual USB presence separately from the daemon's hold decision.
# Checkpoints are written infrequently. The event trace exists only after opt-in.
rootward_observe() {
  $rootward_loaded && $rootward_strict || return 0
  local uptime ignored wall node soc usb status current phase token trace gap signature size
  [ -r /proc/uptime ] || return 0
  IFS=' ' read -r uptime ignored < /proc/uptime || return 0
  uptime=${uptime%%.*}
  IFS= read -r soc < "$battCapacity" && rootward_percent "$soc" || soc=-
  if [ "$((uptime-${rootward_beat_at:-0}))" -ge 120 ] || [ -z "${rootward_beat_at:-}" ]; then
    wall=$(date +%s) || return 0
    (umask 077; echo "$$ $uptime $wall $soc" > "$rootward_dir/.tick.$$" &&
      mv -f "$rootward_dir/.tick.$$" "$rootward_dir/tick") || :
    rootward_beat_at=$uptime
  fi
  [ -f "$rootward_dir/recording" ] || { rootward_token=; return 0; }
  IFS= read -r token < "$rootward_dir/recording" || return 0
  case "$token" in run.[a-zA-Z0-9][a-zA-Z0-9][a-zA-Z0-9][a-zA-Z0-9][a-zA-Z0-9][a-zA-Z0-9]) ;; *) return 0;; esac
  trace="$rootward_dir/$token"
  [ -f "$trace" ] && [ ! -L "$trace" ] || return 0
  gap=ok
  if [ "$token" != "${rootward_token:-}" ] || [ "$((uptime-${rootward_observed_at:-0}))" -gt 180 ]; then gap=gap; fi
  rootward_token=$token; rootward_observed_at=$uptime
  usb=-
  for node in /sys/class/power_supply/usb/present /sys/class/power_supply/usb/online; do
    if [ -r "$node" ] && IFS= read -r usb < "$node"; then break; fi
  done
  case "$usb" in 0|1) ;; *) usb=-;; esac
  status=Unknown
  if [ -r "${battStatus:-}" ]; then IFS= read -r status < "$battStatus" || status=Unknown; fi
  case "$status" in 'Not charging') status=Idle;; Charging|Discharging|Full) ;; *) status=Unknown;; esac
  phase=fill; $rootward_waiting && phase=wait
  set -- "$rootward_dir"/trip.* "$rootward_dir"/plan-*
  if [ -d "$1" ] || [ -f "$rootward_dir/resume-once" ]; then phase=override
  elif [ -f "$2" ]; then phase=reserved; fi
  if [ -e "$rootward_dir/alarm-lease" ]; then phase=reserved; fi
  if rootward_cold; then phase=cold; fi
  signature="$soc $usb $status $phase ${capacity[2]} ${capacity[3]}"
  if [ "$gap" = ok ] && [ "$signature" = "${rootward_signature:-}" ] && [ "$((uptime-${rootward_trace_at:-0}))" -lt 300 ]; then return 0; fi
  current=-
  case "${currFile:-}" in */current_now) IFS= read -r current < "$currFile" || current=-;; esac
  case "$current" in *[!0-9-]*|'') current=-;; esac
  wall=$(date +%s) || return 0
  # A reader can rotate between poll cycles. Append only to the named active run.
  if [ -f "$trace" ]; then
    echo "$wall $soc $usb $status $current $phase ${capacity[2]} ${capacity[3]} $gap" >> "$trace" || return 0
    rootward_trace_at=$uptime; rootward_signature=$signature
    size=$(wc -c < "$trace")
    if [ "$size" -gt 110000 ]; then
      (umask 077; tail -n 1400 "$trace" > "$trace.trim" && mv -f "$trace.trim" "$trace") || :
    fi
  fi
  return 0
}

src_cfg() {
  rootward_resuming_override=false
  rootward_original_config || return $?
  # is_charging calls set_dp -> src_cfg on every poll, including unplugged
  # samples and when ACC's temperature check short-circuits the upper predicate.
  rootward_refresh
  local gate
  if rootward_oneplus_hold && IFS= read -r gate 2>/dev/null < battery/op_disable_charge && [ "$gate" = 0 ]; then
    rootward_stop_oneplus
  fi
  rootward_observe
}

rootward_manual_matches() {
  local hi lo
  IFS=' ' read -r hi lo < "$rootward_dir/resume-once" &&
    [ "$hi" = "${capacity[3]}" ] && [ "${lo:-${capacity[2]}}" = "${capacity[2]}" ]
}

# Return success only for a current, explicit one-shot below the same upper
# threshold. Read the live level before allowing either ACC decision, including
# when capacity changes between the config refresh and the decision.
rootward_resume_once() {
  local level
  [ -f "$rootward_dir/enabled" ] || return 1
  IFS= read -r level 2>/dev/null < "$battCapacity" && rootward_percent "$level" || return 1
  if [ ! -f "$rootward_dir/resume-once" ]; then
    rootward_schedule "${capacity[2]}" "${capacity[3]}" "$level"; return $?
  fi
  rootward_manual_matches && [ "$level" -lt "${capacity[3]}" ] && return 0
  rm -f "$rootward_dir/resume-once"
  return 1
}

_ge_pause_cap() {
  rootward_protected && return 0
  if $rootward_strict; then
    if rootward_trip; then return 1; elif [ "$?" = 2 ]; then return 0; fi
  fi
  if $rootward_strict && $rootward_waiting; then
    ! rootward_resume_once
    return $?
  fi
  rootward_original_pause || return 1
  # A new upper-threshold sample can arrive between config refresh and this
  # predicate. Record the very decision that tells ACC to cut charging.
  if $rootward_strict && [ -f "$rootward_dir/enabled" ]; then
    rootward_waiting=true
    (umask 077; : > "$rootward_dir/holding") || :
  fi
  return 0
}

_le_resume_cap() {
  rootward_resuming_override=false
  rootward_protected && return 1
  if $rootward_strict; then
    if rootward_trip; then rootward_resuming_override=true; return 0; elif [ "$?" = 2 ]; then return 1; fi
  fi
  if $rootward_strict && $rootward_waiting; then
    # ACC still checks temp_ok, cleans up its force_off worker, then calls the
    # normal enable_charging. Hardware, temperature and current limits remain.
    rootward_resume_once || return 1
    rootward_resuming_override=true
    return 0
  fi
  rootward_original_resume || return 1
  if $rootward_strict; then rootward_resuming_override=true; fi
  return 0
}
