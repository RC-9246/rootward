#!/usr/bin/env bash
# Use Android's actual ACC predicates/dispatcher, substituting the battery
# nodes, charger, clock and file-owner identity inside this private test tree.
set -eu
plugin=$1; src=$2/accd.sh
if [ "${4:-}" = child ]; then
  fixture=$3
else
  fixture=$(mktemp -d "${3:-${TMPDIR:-/tmp}}/rootward-trip.XXXXXX")
  trap 'rm -rf "$fixture"' EXIT
fi
execDir="$fixture/module"; dataDir="$fixture/data"; TMPDIR="$fixture/runtime"
config="$dataDir/config.txt"; battCapacity="$fixture/capacity"; battStatus="$fixture/status"; temp="$fixture/temp"
dir="$dataDir/rootward-hold"; record="$dir/trip.ab1234"; hold="$dir/holding"
die() { echo "FAILED: $*" >&2; exit 1; }
yes_() { "$@" || die "expected success: $*"; }
no_() { if "$@"; then die "unexpected success: $*"; fi; }
if [ "${4:-}" != child ]; then
  umask 077; mkdir -p "$dir" "$TMPDIR" "$execDir"
  echo versionCode=202310160 > "$execDir/module.prop"
  printf 'capacity=(5 50 50 75 false false)\ntemperature=(35 50 45 55)\noffMid=true\n' > "$config"
  echo Good > "$fixture/health"; echo 320 > "$temp"; echo 64 > "$battCapacity"; touch "$dir/enabled"
fi
echo "$$" > "$TMPDIR/acc.lock"
# macOS has BSD stat and tests are intentionally not privileged.
stat() {
  [ "$1 $2" = '-c %u:%g:%a' ] || die "unexpected stat $*"
  shift 2
  for item do
    if [ -d "$item" ]; then echo '0:0:700'; elif [ -f "$item" ]; then echo '0:0:600'; else return 1; fi
  done
}
t() { test "$@"; }
tt() { case "$1" in *r) return 0;; esac; return 1; }
src_cfg() { . "$config"; }
for name in _ge_pause_cap _lt_pause_cap _le_resume_cap _gt_resume_cap temp_ok below_abs_lims ctrl_charging; do
  body=$(sed -n "/^  ${name}() {/,/^  }/p" "$src")
  [ -n "$body" ] || die "missing upstream function $name"
  if [ "$name" = ctrl_charging ]; then body=$(printf '%s\n' "$body" | sed 's/^    while :; do$/    for single_poll in 1; do/'); fi
  eval "$body"
done
enable_charging() {
  if [ -f "$fixture/ghost-wait" ]; then
    rm "$fixture/ghost-wait"
    rootward_trip_clear "$record"
    enable_charging
    return
  fi
  touch "$fixture/charging"
}
isAccd=true; . "$plugin"
boot_a=12345678-abcd-1234-abcd-1234567890ab
boot_b=12345678-0000-1234-abcd-1234567890ab
clock() { printf '%s %s %s\n' "$1" "$2" "${3:-$boot_a}" > "$fixture/fake-clock"; }
rootward_clock() { IFS=' ' read -r rw_now rw_up rw_boot < "$fixture/fake-clock"; }
if [ "${4:-}" = child ]; then
  src_cfg; no_ _ge_pause_cap; yes_ _le_resume_cap; yes_ test -f "$hold"; exit 0
fi
reset_trip() {
  rootward_trip_clear "$dir"/trip.*
  clock 1900000000 1000
  mkdir "$record"
  printf '1900000000 1900001800 50 75 %s 1\n' "${1:-90}" > "$record/request"
  echo "$boot_a 1000 1900000000 2800" > "$record/clock"
}
level() { echo "$1" > "$battCapacity"; src_cfg; }
loopDelay=(1 1); cooldown=false; capacitySync=false; forceOff=true; allowIdleAbovePcap=true
resetBattStats=(false false false); cooldownCurrent=; cooldownRatio=(); cooldownCustom=()
is_charging() { src_cfg; test -f "$fixture/charging"; }
disable_charging() { rm -f "$fixture/charging"; }
force_off() { :; }
_uptime() { return 1; }
sleep() {
  if [ -f "$fixture/resume-edge" ]; then
    local action
    IFS= read -r action < "$fixture/resume-edge"; rm "$fixture/resume-edge"
    case "$action" in
      cancel) rootward_trip_clear "$record";;
      ordinary) rm -f "$dir/resume-once" "$dir"/plan-*;;
      hot) echo 550 > "$temp";;
      expired) clock 1900001800 2800;;
      target) echo 90 > "$battCapacity";;
      fault) echo Overheat > "$fixture/health";;
      badtemp) echo -9999 > "$temp";;
      lost) rm "$fixture/health";;
      baseline) rootward_trip_clear "$record"; echo 50 > "$battCapacity";;
    esac
  fi
  if [ "$1" = 9 ]; then
    if [ -e "$fixture/hot-during-pulse" ]; then echo 500 > "$temp"; fi
    if [ -e "$fixture/cancel-during-pulse" ]; then rm -f "$dir/resume-once" "$dir"/plan-*; fi
  fi
}
cmd_batt() { :; }
_ge_cooldown_cap() { return 0; }
chgStatusCode=1
poll() { ctrl_charging 2>/dev/null; set +x; }
# An unreadable capacity during an ordinary upward phase must not bypass the
# ceiling. A simultaneous thermal stop can skip ACC's capacity predicate.
level 50; poll; yes_ test -f "$fixture/charging"
level 58; poll; yes_ test -f "$fixture/charging"
echo bogus > "$battCapacity"; poll; no_ test -f "$fixture/charging"
level 50; poll; yes_ test -f "$fixture/charging"
rm "$dir/seen-health-1"; echo Overheat > "$fixture/health"; echo 510 > "$temp"
poll; no_ test -f "$fixture/charging"
rm "$fixture/health"; echo 320 > "$temp"; poll; no_ test -f "$fixture/charging"
echo Good > "$fixture/health"; poll; yes_ test -f "$fixture/charging"; rm "$fixture/charging"
# Start while filling; cross 75 and disconnect/reconnect. The original hold
# latches. A new daemon process on the same boot sees the identical request.
level 61; no_ test -e "$hold"
reset_trip; poll; yes_ test -f "$fixture/charging"
level 75; poll; yes_ test -f "$fixture/charging"; yes_ test -e "$hold"
level 82; yes_ _lt_pause_cap; yes_ below_abs_lims
rm "$fixture/charging"; level 81
if [ -n "${KSH_VERSION:-}" ]; then shell=$(command -v mksh || command -v sh); else shell=$(command -v bash); fi
"$shell" "$0" "$plugin" "${src%/*}" "$fixture" child
echo "$$" > "$TMPDIR/acc.lock"; poll; yes_ test -f "$fixture/charging"
# Native resume removes the old force-off worker and waits before enabling.
# Revoke, heat, expiry, target and fault arriving in that gap must all prevail.
for action in cancel hot expired target fault; do
  echo Good > "$fixture/health"; echo 320 > "$temp"; level 65; reset_trip
  rm -f "$fixture/charging"; touch "$TMPDIR/.forceoff.test"; echo "$action" > "$fixture/resume-edge"
  poll; no_ test -e "$fixture/charging"
done
echo Good > "$fixture/health"; level 65; reset_trip; touch "$TMPDIR/.forceoff.test"; echo baseline > "$fixture/resume-edge"
poll; yes_ test -f "$fixture/charging"; no_ test -e "$hold"; no_ test -d "$record"
# Original manual and scheduled one-shots can also be canceled in ACC's wait.
level 75; level 64
for kind in manual scheduled; do
  for action in ordinary hot fault badtemp lost; do
    echo Good > "$fixture/health"
    if [ "$kind" = manual ]; then echo 75 > "$dir/resume-once"
    else touch "$dir/plan-$(date +%s)-50-75.legacy"; fi
    echo 320 > "$temp"; rm -f "$fixture/charging"; touch "$TMPDIR/.forceoff.test"
    echo "$action" > "$fixture/resume-edge"; poll; no_ test -f "$fixture/charging"
    no_ test -f "$fixture/resume-edge"; yes_ test -f "$hold"
    rm -f "$dir/resume-once" "$dir"/plan-*
  done
done
echo Good > "$fixture/health"; echo 320 > "$temp"
for kind in manual scheduled; do
  if [ "$kind" = manual ]; then echo 75 > "$dir/resume-once"
  else touch "$dir/plan-$(date +%s)-50-75.legacy"; fi
  poll; yes_ test -f "$fixture/charging"
  echo Overvoltage > "$fixture/health"; poll; no_ test -f "$fixture/charging"
  rm "$fixture/health"; poll; no_ test -f "$fixture/charging"
  echo Unknown > "$fixture/health"; poll; no_ test -f "$fixture/charging"
  echo Good > "$fixture/health"
  for heat in -100 -9999 0 unknown; do
    echo "$heat" > "$temp"; yes_ _ge_pause_cap; no_ _le_resume_cap
  done
  (temp="$TMPDIR/.dummy-temp"; echo 250 > "$temp"; no_ _le_resume_cap; yes_ _ge_pause_cap)
  echo 320 > "$temp"; poll; yes_ test -f "$fixture/charging"
  touch "$fixture/charging" "$fixture/cancel-during-pulse"; cooldownRatio=(1 9); poll
  no_ test -f "$fixture/charging"; yes_ test -f "$hold"; rm "$fixture/cancel-during-pulse"; cooldownRatio=()
done
echo 320 > "$temp"; level 50; poll; yes_ test -f "$fixture/charging"
# ACC's ghost-charging wait recursively calls enable when the cable returns.
level 75; level 65; reset_trip; rm -f "$fixture/charging"; touch "$fixture/ghost-wait"
poll; no_ test -f "$fixture/charging"; no_ test -d "$record"
reset_trip; poll; yes_ test -f "$fixture/charging"
# Enter the actual pulse-cooldown loop and raise the temperature while ACC
# sleeps with charging off. Its otherwise unconditional re-enable must be vetoed.
cooldownRatio=(1 9); touch "$fixture/hot-during-pulse"; poll
no_ test -f "$fixture/charging"; yes_ test -d "$record"
rm "$fixture/hot-during-pulse"; cooldownRatio=(); echo 320 > "$temp"; poll; yes_ test -f "$fixture/charging"
# The stock pause/resume temperature hysteresis must still be 50/45 °C.
echo 500 > "$temp"; poll; no_ test -f "$fixture/charging"; yes_ test -d "$record"
echo 490 > "$temp"; poll; no_ test -f "$fixture/charging"
echo 451 > "$temp"; poll; no_ test -f "$fixture/charging"
echo 450 > "$temp"; poll; yes_ test -f "$fixture/charging"
echo Cold > "$fixture/health"; poll; no_ test -f "$fixture/charging"
rm "$fixture/health"; no_ _le_resume_cap
echo Good > "$fixture/health"; echo unknown > "$temp"; no_ _le_resume_cap
echo 320 > "$temp"; echo bogus > "$battCapacity"; no_ _le_resume_cap
level 89; poll; yes_ test -f "$fixture/charging"
# Target crossed between config refresh and dispatcher decision.
echo 90 > "$battCapacity"; yes_ _ge_pause_cap; no_ _le_resume_cap
no_ test -d "$record"; yes_ test -f "$hold"; poll; no_ test -f "$fixture/charging"
level 70; poll; no_ test -f "$fixture/charging"
# Falling below the normal lower limit releases the original phase even under
# an authorization. Canceling then leaves ordinary filling in effect.
reset_trip; level 50; no_ test -e "$hold"; yes_ _le_resume_cap
level 57; rootward_trip_clear "$record"; no_ _ge_pause_cap; no_ test -e "$hold"
level 75; level 64; reset_trip; yes_ _le_resume_cap
rootward_trip_clear "$record"; yes_ _ge_pause_cap; no_ _le_resume_cap
# Offline completion/deadline and a threshold change discard the authorization.
reset_trip; clock 1900001800 2800; level 64; no_ test -d "$record"; no_ _le_resume_cap
reset_trip; clock 1900000101 1101; yes_ _le_resume_cap
clock 1900000090 1102; no_ _le_resume_cap; no_ test -d "$record"
# A trustworthy clock on a new boot resumes within the remaining allowance.
reset_trip; clock 1900000080 1080; yes_ _le_resume_cap
clock 1900000130 8 "$boot_b"; yes_ _le_resume_cap
clock 1900000120 10 "$boot_b"; no_ _le_resume_cap; no_ test -d "$record"
reset_trip; clock 1899999999 7 "$boot_b"; no_ _le_resume_cap; no_ test -d "$record"
reset_trip; clock 1900000002 2801; no_ _le_resume_cap; no_ test -d "$record"
reset_trip; echo 'capacity=(5 50 50 76 false false)' >> "$config"; level 66
no_ test -d "$record"; no_ _le_resume_cap
echo 'capacity=(5 50 50 75 false false)' >> "$config"; level 66
reset_trip; echo 'temperature=(35 50 45r 55)' >> "$config"; level 66; no_ test -d "$record"
echo 'temperature=(35 50 45 55)' >> "$config"; level 66
reset_trip; sed 's/ 1$/ 0/' "$record/request" > "$record/mod"; mv "$record/mod" "$record/request"
# A fresh device with no prior health node can still use its real thermistor.
rm "$fixture/health" "$dir/seen-health-1"; yes_ _le_resume_cap
echo 'Cold' > "$fixture/health"; no_ _le_resume_cap
rm "$fixture/health"; no_ _le_resume_cap
mkdir -p "$fixture/status-gauge"; battStatus="$fixture/status-gauge/status"
echo Good > "$fixture/status-gauge/health"; no_ _le_resume_cap
echo Good > "$fixture/health"; yes_ _le_resume_cap
rm "$fixture/status-gauge/health"; no_ _le_resume_cap
echo Good > "$fixture/status-gauge/health"
echo Good > "$fixture/health"; yes_ _le_resume_cap
echo broken > "$record/clock"; no_ _le_resume_cap; no_ test -d "$record"
reset_trip 100; level 99; no_ _ge_pause_cap; level 100; yes_ _ge_pause_cap; no_ test -d "$record"
# Temporary authorization never rewrites the four charging/temperature limits.
yes_ test "${capacity[2]} ${capacity[3]} ${temperature[2]} ${temperature[1]}" = '50 75 45 50'
# Exercise the opt-in lower thermal bound through the stock dispatcher.
level 75; level 60; echo '5 8' > "$dir/cold"; echo 30 > "$temp"
yes_ _ge_pause_cap; no_ _le_resume_cap; yes_ test -f "$hold"
reset_trip; no_ _le_resume_cap; yes_ _ge_pause_cap
echo 65 > "$temp"; no_ _le_resume_cap
echo 80 > "$temp"; yes_ _le_resume_cap
rootward_trip_clear "$record"; no_ _le_resume_cap
level 50; echo -10 > "$temp"; no_ _le_resume_cap
echo 79 > "$temp"; no_ _le_resume_cap; echo 80 > "$temp"; yes_ _le_resume_cap
echo missing > "$temp"; no_ _le_resume_cap
rm "$dir/cold"; echo 320 > "$temp"
if [ -r /proc/sys/kernel/random/boot_id ]; then
  level 75; level 65
  now=$(date +%s); read -r up unused < /proc/uptime; up=${up%%.*}; boot=$(cat /proc/sys/kernel/random/boot_id)
  echo "$((now+1800)) 90 50 75 $boot $now $up" > "$dir/alarm-lease"
  yes_ _le_resume_cap
  echo Cold > "$fixture/health"; no_ _le_resume_cap; echo Good > "$fixture/health"
  echo "$((now+1800)) 90 50 75 $boot $((now-121)) $((up-121))" > "$dir/alarm-lease"
  no_ _le_resume_cap
  echo "$((now+1800)) 90 50 75 $boot $now $up" > "$dir/alarm-lease"
  yes_ _le_resume_cap
  level 90; yes_ _ge_pause_cap; level 65; no_ _le_resume_cap
  rm -f "$dir/alarm-lease" "$dir/alarm-finished"
  no_ _le_resume_cap
fi
echo 'PASS: stock ACC dispatcher, 75/50 phase, 50/45 thermal hysteresis, unplug/replug, process restart, RTC/monotonic bounds, cold-boot clock model, fault sensors, threshold edits, 90%/100% targets'
