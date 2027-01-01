#!/usr/bin/env bash
# One stock ACC decision with fake power files. A test-only clock and sleep hook
# place a new sample precisely between the decision and the final switch call.
# Usage: bash tests/acc-transition.sh [path-to-an-older-plugin]
set -eu
project=$(cd "$(dirname "$0")/.." && pwd)
plugin=${1:-"$project/app/src/main/res/raw/rootward_hold.sh"}
scratch=$(mktemp -d "${TMPDIR:-/tmp}/rootward-edge.XXXXXX")
trap 'rm -rf "$scratch"' EXIT
unzip -p "$project/app/src/main/res/raw/acc_module.zip" install/accd.sh > "$scratch/accd.sh"
execDir=$scratch/module; dataDir=$scratch/data; TMPDIR=$scratch/runtime
config=$dataDir/config.txt; battCapacity=$scratch/capacity; battStatus=$scratch/status; temp=$scratch/temp
dir=$dataDir/rootward-hold
umask 077
mkdir -p "$dir" "$TMPDIR" "$execDir"
echo versionCode=202310160 > "$execDir/module.prop"
echo "$$" > "$TMPDIR/acc.lock"
touch "$dir/enabled"
echo Good > "$scratch/health"
stat() { [ "$1 $2 $3" = "-c %u:%g:%a $dir" ] && echo '0:0:700'; }
src_cfg() { . "$config"; }
t() { test "$@"; }
tt() { case "$1" in *r) return 0;; esac; return 1; }
for name in _ge_pause_cap _lt_pause_cap _le_resume_cap _gt_resume_cap temp_ok below_abs_lims ctrl_charging; do
  fn=$(sed -n "/^  ${name}() {/,/^  }/p" "$scratch/accd.sh")
  [ -n "$fn" ] || exit 2
  if [ "$name" = ctrl_charging ]; then fn=$(printf '%s\n' "$fn" | sed 's/^    while :; do$/    for single_poll in 1; do/'); fi
  eval "$fn"
done
enable_charging() { echo on >> "$scratch/commands"; touch "$scratch/charging"; }
disable_charging() { rm -f "$scratch/charging"; }
is_charging() { src_cfg; test -f "$scratch/charging"; }
force_off() { :; }
_uptime() { return 1; }
cmd_batt() { :; }
_ge_cooldown_cap() { [ -f "$scratch/edge" ]; }
isAccd=true; loopDelay=(1 1); cooldown=false; capacitySync=false; forceOff=true; allowIdleAbovePcap=true
resetBattStats=(false false false); cooldownCurrent=; cooldownRatio=(); cooldownCustom=()
chgStatusCode=1
. "$plugin"
boot=12345678-abcd-1234-abcd-1234567890ab
rootward_clock() { rw_now=$wall; rw_up=$up; rw_boot=$boot; }
date() { [ "$1" = +%s ] && echo "$wall" || command date "$@"; }
wall=1900000000; up=1000
reset_case() {
  : > "$scratch/commands"
  rm -f "$scratch/charging" "$dir/holding" "$dir/resume-once" "$dir"/plan-* "$dir/cold" "$dir/cold-held"
  printf 'capacity=(5 50 50 75 false false)\ntemperature=(35 50 45 55)\noffMid=true\n' > "$config"
  echo 50 > "$battCapacity"; echo 320 > "$temp"
  cooldown=false; cooldownRatio=(); touch "$TMPDIR/.forceoff.test"
}
sleep() {
  if [ ! -f "$scratch/edge" ]; then echo 320 > "$temp"; return 0; fi
  rm "$scratch/edge"
  case "$event" in
    soc) echo 75 > "$battCapacity";;
    cooling) echo 460 > "$temp";;
    new_limit) echo 'capacity=(5 45 45 50 false false)' >> "$config";;
    fault) echo Overheat > "$scratch/health";;
    normal) :;;
  esac
}
failures=0
check() {
  if "$@"; then echo "PASS $scenario"; else echo "FAIL $scenario"; failures=$((failures+1)); fi
}
for path in ordinary pulse; do
  for event in normal soc cooling new_limit fault; do
    reset_case
    if [ "$path" = pulse ]; then touch "$scratch/charging"; cooldownRatio=(1 9); fi
    touch "$scratch/edge"
    ctrl_charging 2>/dev/null; set +x
    [ ! -e "$scratch/edge" ] || exit 2
    scenario="$path final switch after $event"
    if [ "$event" = normal ]; then check test -s "$scratch/commands"
    else check test ! -s "$scratch/commands"; fi
    echo Good > "$scratch/health"
  done
done
reset_case
touch "$dir/holding"; echo 61 > "$battCapacity"
echo '5 20' > "$dir/cold"; echo 'temperature=(35 50 15 55)' >> "$config"
echo 120 > "$temp"; echo 75 > "$dir/resume-once"
src_cfg
scenario='external conflicting cold/hot recovery limits veto one-shot'
if _le_resume_cap; then check false; else check true; fi
reset_case; touch "$dir/holding"; echo 61 > "$battCapacity"; src_cfg
echo "$boot 1000 1900000000" > "$dir/plan-1900000010-50-75.anchor"
wall=1900000010; up=1010
scenario='scheduled grant opens at chosen wall time'; check _le_resume_cap
wall=1900000050; up=4611
scenario='wall rollback cannot extend a one-hour charging window'
if _le_resume_cap; then check false; else check true; fi
echo "Failures $failures"
[ "$failures" = 0 ]
