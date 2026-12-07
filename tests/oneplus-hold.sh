#!/usr/bin/env bash
# Exercise ACC's real disable and status functions with a file-backed OnePlus switch.
set -eu
plugin=$1
upstream=$2
scratch=$(mktemp -d "${TMPDIR:-/tmp}/rootward-oneplus.XXXXXX")
trap 'rm -rf "$scratch"' EXIT
execDir=$scratch/module
dataDir=$scratch/data
TMPDIR=$scratch/runtime
config=$dataDir/config.txt
dir=$dataDir/rootward-hold
mkdir -p "$execDir" "$dir" "$TMPDIR" "$scratch/supplies/battery"
cd "$scratch/supplies"
gate=battery/op_disable_charge
battCapacity=battery/capacity
battStatus=battery/status
temp=battery/temp
currFile=battery/current_now
curThen=$TMPDIR/.curr
echo versionCode=202310160 > "$execDir/module.prop"
echo "$$" > "$TMPDIR/acc.lock"
touch "$dir/enabled"
printf '%s\n' 'capacity=(5 50 60 75 false false)' 'temperature=(35 45 40 55)' \
  'chargingSwitch=(battery/op_disable_charge 0 1 --)' 'offMid=true' > "$config"
echo 1 > "$gate"
echo 75 > "$battCapacity"
echo 330 > "$temp"
echo 10000 > "$currFile"
echo 10000 > "$curThen"
echo 'Not charging' > "$battStatus"
chmod 700 "$dir"
stat() {
  [ "$1 $2" = '-c %u:%g:%a' ] || return 1
  shift 2
  for item do
    if [ -d "$item" ]; then echo 0:0:700; elif [ -f "$item" ]; then echo 0:0:600; else return 1; fi
  done
}
src_cfg() { . "$config"; }
load_function() {
  local fn
  fn=$(sed -n "/^ *$2() {/,/^$3}/p" "$upstream/$1")
  [ -n "$fn" ] || exit 1
  eval "$fn"
}
for fn in _ge_pause_cap _lt_pause_cap _le_resume_cap temp_ok; do load_function accd.sh "$fn" '  '; done
t() { test "$@"; }
for fn in tt disable_charging enable_charging flip_sw; do load_function misc-functions.sh "$fn" ''; done
for fn in status read_status idle_discharging not_charging; do load_function batt-interface.sh "$fn" ''; done
parse_value() { echo "$1"; }
write() {
  local value
  case "$1" in '$off') value=$off ;; '$on') value=$on ;; *) exit 2 ;; esac
  echo "$value" >> "$scratch/writes"
  [ ! -f "$scratch/reject" ] || return 1
  echo "$value" > "$2"
}
online() { return 0; }
set_temp_level() { :; }
sleep() { :; }
expect() { [ "$(cat "$gate")" = "$1" ] || { echo "FAIL: $2" >&2; exit 1; }; }
isAccd=true
ampFactor_=1000000
idleThreshold=40
dischargePolarity=+
battStatusWorkaround=true
ghostCharging=false
loopDelay=(3 9)
. "$plugin"
src_cfg
[ -f "$dir/holding" ]

# A cable reset clears the driver vote while its status and current still look idle.
echo 74 > "$battCapacity"
echo 0 > "$gate"
src_cfg
expect 1 '74% held phase left the reset switch open'
src_cfg
[ "$(cat "$scratch/writes")" = 1 ]

# A delayed Charging report must not make ACC undo an acknowledged stop.
echo Charging > "$battStatus"
echo -500000 > "$currFile"
disable_charging
expect 1 'ACC reopened a verified stop while the current report lagged'
if not_charging; then echo 'FAIL: ordinary status poll hid real current' >&2; exit 1; fi
echo 'Not charging' > "$battStatus"

echo 75 > "$dir/resume-once"
echo 0 > "$gate"
src_cfg
expect 0 'manual top-up was blocked'
rm "$dir/resume-once"
src_cfg
expect 1 'cancelled top-up kept the switch open'

sample_epoch=$(date +%s)
touch "$dir/plan-$sample_epoch-60-75.fixture"
echo 0 > "$gate"; src_cfg
expect 0 'an active ordinary reservation was blocked'
rm "$dir/plan-$sample_epoch-60-75.fixture"
src_cfg; expect 1 'cancelled reservation kept the switch open'

sample_boot=12345678-0000-1234-abcd-1234567890ab
rootward_clock() { rw_boot=$sample_boot; rw_up=1000; rw_now=$sample_epoch; }
record=$dir/trip.test01
mkdir -m 700 "$record"
echo "$sample_epoch $((sample_epoch + 1800)) 60 75 90 1" > "$record/request"
echo "$sample_boot 1000 $sample_epoch 2800" > "$record/clock"
echo Good > battery/health
echo 0 > "$gate"; src_cfg; expect 0 'a valid 90% trip was blocked at 74%'
echo Overheat > battery/health; src_cfg; expect 1 'a trip bypassed its health gate'
rootward_trip_clear "$record"; echo Good > battery/health

touch "$scratch/reject"
echo 0 > "$gate"
src_cfg
expect 0 'a rejected write was treated as an acknowledgement'
rm "$scratch/reject"
src_cfg
expect 1 'failed stop was not retried'
if grep -qx 0 "$scratch/writes"; then echo 'FAIL: an unrequested enable was issued' >&2; exit 1; fi

# Lower threshold, a new upward phase and nonmatching configurations are delegated.
echo 60 > "$battCapacity"; echo 480 > "$temp"; src_cfg
[ ! -e "$dir/holding" ]
if _le_resume_cap && temp_ok; then enable_charging; fi
expect 1 'reaching 60% bypassed the temperature limit'
echo 330 > "$temp"; src_cfg
if _le_resume_cap && temp_ok; then enable_charging; fi
expect 0 'normal ACC resume did not reopen the switch at 60%'
echo 74 > "$battCapacity"; src_cfg; expect 0 'upward charge was blocked'
echo 75 > "$battCapacity"; src_cfg
echo 74 > "$battCapacity"
echo 'chargingSwitch=(battery/op_disable_charge 0 1)' >> "$config"
echo 0 > "$gate"; src_cfg; expect 0 'automatic switch selection was overridden'
echo 'chargingSwitch=(battery/op_disable_charge 0 1 --)' >> "$config"
rm "$dir/enabled"; src_cfg; expect 0 'disabled policy wrote to the switch'
echo 'PASS: OnePlus switch reset, delayed status, grants, retries and 60–75% hysteresis'
