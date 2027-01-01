#!/system/bin/sh
# Run on Android with toybox under an unprivileged UID. Arguments are the
# generated command directory and a previous release plug-in and its PID marker. No real ACC calls.
set -eu
commands=$1
old=$2
fixture=$(mktemp -d "${TMPDIR:-/data/local/tmp}/rootward-migrate.XXXXXX") || exit 1
trap 'rm -rf "$fixture"' EXIT
mkdir -p "$fixture/data/rootward-hold" "$fixture/data/plugins" "$fixture/hardware/battery" "$fixture/runtime"
dir="$fixture/data/rootward-hold"; plugin="$fixture/data/plugins/rootward-hold.sh"
chmod 700 "$dir" "$fixture/data" "$fixture/data/plugins"
printf 'io.local.accpanel/cable-hold/v1\n' > "$dir/owner"
printf '60\n' > "$fixture/hardware/battery/capacity"
printf 'battCapacity=battery/capacity\nbattStatus=battery/status\ntemp=battery/temp\n' > "$fixture/runtime/.batt-interface.sh"
printf '330\n' > "$fixture/hardware/battery/temp"
printf 'Good\n' > "$fixture/hardware/battery/health"
printf '/data/adb/vr25/acc/accd.sh\000' > "$fixture/cmdline"
printf '%s\n' "$$" > "$fixture/runtime/acc.lock"
old_stamp=${3:-loaded-pid}
echo "$$" > "$dir/$old_stamp"; chmod 600 "$dir/$old_stamp"
touch "$dir/holding" "$dir/enabled"
cp "$old" "$plugin"; chmod 600 "$plugin"
# The real package uses root-owned resources; emulate ownership in this fixture.
file_mode() {
  if [ "${ROOTWARD_TEST_HOST:-}" = Darwin ]; then command stat -f %Lp "$1"
  else command stat -c %a "$1"; fi
}
stat() {
  case "$2" in
    %u) echo 0;;
    %u:%a) printf '0:%s\n' "$(file_mode "$3")";;
    %u:%g:%a) shift 2; for file do printf '0:0:%s\n' "$(file_mode "$file")"; done;;
    %a) file_mode "$3";;
    *) command stat "$@";;
  esac
}
# The test runs as shell. Emulate only chown of the fixture's freshly staged directory.
chown() { [ "$1" = 0:0 ] && [ -d "$2" ] && [ "${2#"$fixture/"}" != "$2" ]; }
if [ -n "${ROOTWARD_TEST_BUSYBOX:-}" ]; then
  mkdir -p "$fixture/vr25/busybox"
  chmod 755 "$fixture/vr25" "$fixture/vr25/busybox"
  "$ROOTWARD_TEST_BUSYBOX" --install -s "$fixture/vr25/busybox/"
  if ! command -v sha256sum >/dev/null; then
    chmod 777 "$fixture/vr25/busybox"
    if (. "$commands/resume" >/dev/null 2>&1); then exit 1; fi
    cmp "$old" "$plugin"
    chmod 755 "$fixture/vr25/busybox"
  fi
fi
if [ -n "${ROOTWARD_TEST_HOST:-}" ]; then
  echo 'Uid: 12345' > "$fixture/proc-status"
  load_fixture_plugin() {
    . "$plugin"
    rootward_clock() { rw_now=$(date +%s); rw_up=12345; rw_boot=12345678-abcd-1234-abcd-1234567890ab; }
  }
  if [ "$ROOTWARD_TEST_HOST" = Darwin ]; then
    mv() {
      if [ "$1" = -Tn ]; then [ -e "$3" ] || command mv "$2" "$3"
      else command mv "$@"; fi
    }
  fi
  if ! command -v sha256sum >/dev/null; then sha256sum() { shasum -a 256 "$@"; }; fi
fi
acc=test_acc
test_acc() {
  case "$1 ${2-}" in
    '-v ') echo 'v2023.10.16 (202310160)'; [ ! -f "$fixture/version-error" ];;
    '-D ') return 0;;
    '-sp '*) printf 'resume_capacity=50\npause_capacity=75\nresume_temp=45\nmax_temp=50\n';;
    '-D restart')
      echo restart >> "$fixture/restarts"
      if cmp -s "$plugin" "$old"; then return 0; fi
      [ ! -f "$fixture/fail-upgrade" ] || return 1
      echo "$$" > "$dir/loaded-v8-pid"; chmod 600 "$dir/loaded-v8-pid";;
    *) return 2;;
  esac
}
daemon_code=0
# A banner from a failed version query must not authorize an install.
touch "$fixture/version-error"
if (. "$commands/enable" >/dev/null); then exit 1; fi
cmp "$old" "$plugin"
[ ! -e "$fixture/restarts" ]
rm "$fixture/version-error"
if [ "$old_stamp" = loaded-v5-pid ] || [ "$old_stamp" = loaded-v6-pid ] || [ "$old_stamp" = loaded-v7-pid ]; then
  # The installed 2.1–2.4 plugin can already own a time-bounded trip. A
  # plugin-only upgrade must retain the request, its clock and the hold.
  (. "$commands/snapshot") | grep -qx '@hold_update=true'
  record="$dir/trip.test05"
  now=$(date +%s)
  if [ -n "${ROOTWARD_TEST_HOST:-}" ]; then up=12345; boot=12345678-abcd-1234-abcd-1234567890ab
  else read -r up _ < /proc/uptime; up=${up%%.*}; boot=$(cat /proc/sys/kernel/random/boot_id); fi
  (umask 077; mkdir -m 700 "$record"
    echo "$now $((now + 1800)) 50 75 90 1" > "$record/request"
    echo "$boot $up $now $((up + 1800))" > "$record/clock")
  (. "$commands/snapshot") | grep -qx '@trip_target=90'
  cp "$record/request" "$fixture/request-before"
  cp "$record/clock" "$fixture/clock-before"
  (. "$commands/enable")
  cmp "$fixture/request-before" "$record/request"; cmp "$fixture/clock-before" "$record/clock"
  [ -f "$dir/holding" ] && [ -f "$dir/loaded-v8-pid" ]
  (. "$commands/snapshot") | grep -qx '@hold_loaded=true'
  (. "$commands/snapshot") | grep -qx '@trip_target=90'
  if (. "$commands/snapshot") | grep -qx '@hold_update=true'; then exit 1; fi
  (. "$commands/cancelTrip")
  cp "$old" "$plugin"; rm -f "$dir/loaded-v8-pid"
fi
# v1.9 could have a pending ordinary one-shot or ordinary schedule. Reading or
# attempting a failed upgrade must not consume either kind of authorization.
if [ "$old_stamp" = loaded-v3-pid ]; then
  marker="$dir/plan-$(($(date +%s)+1200))-50-75.old"
  touch "$marker"
  (. "$commands/snapshot") | grep -Eq '^@scheduled_at=[0-9]{10}$'
  touch "$fixture/fail-upgrade"
  if (. "$commands/trip" >/dev/null); then exit 1; fi
  [ -f "$marker" ] && cmp "$old" "$plugin"
  rm "$fixture/fail-upgrade"
  echo 75 > "$dir/resume-once"
  (. "$commands/snapshot") | grep -qx '@manual_resume=true'
  if (. "$commands/trip" >/dev/null); then exit 1; fi
  [ -f "$marker" ] && [ "$(cat "$dir/resume-once")" = 75 ] && [ -f "$dir/holding" ]
  (. "$commands/cancel"); (. "$commands/cancelSchedule")
  # Restore the published baseline to exercise the later successful migration.
  cp "$old" "$plugin"; rm -f "$dir/loaded-v8-pid"
fi
# No writes or migration on plain reads, and reject a tampered plugin.
(. "$commands/snapshot") | grep -qx '@hold_loaded=true'
echo unknown >> "$plugin"
if (. "$commands/resume" >/dev/null); then exit 1; fi
grep -qx unknown "$plugin"
cp "$old" "$plugin"
touch "$fixture/fail-upgrade"
if (. "$commands/resume" >/dev/null); then exit 1; fi
cmp "$old" "$plugin"
[ -f "$dir/holding" ]
[ ! -e "$dir/resume-once" ]
rm "$fixture/fail-upgrade"
(. "$commands/resume")
[ "$(cat "$dir/resume-once")" = "75 50" ]
[ -f "$dir/holding" ]
if cmp -s "$old" "$plugin"; then exit 1; fi
(. "$commands/snapshot") | grep -qx '@manual_resume=true'
(. "$commands/cancel")
[ ! -e "$dir/resume-once" ]
[ -f "$dir/holding" ]
(. "$commands/schedule")
[ -s "$(echo "$dir"/plan-*)" ]
(. "$commands/snapshot") | grep -Eq '^@scheduled_at=[0-9]{10}$'
if (. "$commands/schedule" >/dev/null); then exit 1; fi
(. "$commands/cancelSchedule")
(. "$commands/snapshot") | grep -qx '@scheduled_at=0'
(. "$commands/tripBase")
(. "$commands/snapshot") | grep -qx '@trip_target=75'
(. "$commands/cancelTrip")
(. "$commands/tripFull")
(. "$commands/snapshot") | grep -qx '@trip_target=100'
(. "$commands/cancelTrip")
if (. "$commands/tripLow" >/dev/null); then exit 1; fi
for bad in 0 unknown 500; do
  echo "$bad" > "$fixture/hardware/battery/temp"
  if (. "$commands/trip" >/dev/null); then exit 1; fi
  if (. "$commands/resume" >/dev/null); then exit 1; fi
  [ ! -e "$dir/resume-once" ]
done
echo 330 > "$fixture/hardware/battery/temp"
rm -f "$dir/seen-health-1"
echo Overheat > "$fixture/hardware/battery/health"
if (. "$commands/trip" >/dev/null); then exit 1; fi
if (. "$commands/resume" >/dev/null); then exit 1; fi
[ -f "$dir/seen-health-1" ]
rm "$fixture/hardware/battery/health"
if (. "$commands/resume" >/dev/null); then exit 1; fi
[ ! -e "$dir/resume-once" ]
echo Good > "$fixture/hardware/battery/health"
echo 90 > "$fixture/hardware/battery/capacity"
if (. "$commands/trip" >/dev/null); then exit 1; fi
echo 60 > "$fixture/hardware/battery/capacity"
(. "$commands/trip")
(. "$commands/snapshot") | grep -qx '@trip_target=90'
(. "$commands/snapshot") | grep -Eq '^@trip_until=[0-9]{10}$'
(
  set -- "$dir"/trip.*
  chmod 644 "$1/request"
  (. "$commands/snapshot") | grep -qx '@trip_target=0'
  chmod 600 "$1/request"
  chmod 755 "$1"
  (. "$commands/snapshot") | grep -qx '@trip_target=0'
  chmod 700 "$1"
  mkdir "$dir/trip.foreign-owned"  # never mistake an unknown directory for a grant.
  (. "$commands/snapshot") | grep -qx '@trip_target=0'
  rmdir "$dir/trip.foreign-owned"
)
for conflict in resume schedule trip; do
  if (. "$commands/$conflict" >/dev/null); then exit 1; fi
done
# A daemon blocked inside wait_plug can leave an expired well-formed record.
# Plain read leaves it in place. The next explicit grant safely replaces it.
(
  set -- "$dir"/trip.*; previous=$1
  now=$(date +%s)
  echo "$((now-2000)) $((now-200)) 50 75 90 1" > "$previous/request"
  (. "$commands/snapshot") | grep -qx '@trip_target=0'
  [ -d "$previous" ]
  (. "$commands/trip")
  [ ! -e "$previous" ]
  (. "$commands/snapshot") | grep -qx '@trip_target=90'
)
(. "$commands/cancelTrip")
(. "$commands/snapshot") | grep -qx '@trip_target=0'
[ -f "$dir/holding" ]
rm "$dir/holding"
(. "$commands/trip")  # granting during the normal filling phase is supported.
(. "$commands/cancelTrip")
[ ! -f "$dir/holding" ]
touch "$dir/holding"
echo 'PASS: independent trip authorization, bounds, sensors, conflicts, both phases, cancellation and persisted readback'
echo stale > "$dir/alarm-lease"
(. "$commands/disable")
(. "$commands/disable")
[ ! -e "$dir/alarm-lease" ]
[ ! -e "$dir/enabled" ]
if (. "$commands/resume" >/dev/null); then exit 1; fi
[ ! -e "$dir/enabled" ]
if (. "$commands/trip" >/dev/null); then exit 1; fi
[ ! -e "$dir/enabled" ]
if [ "$(id -u)" = 0 ]; then
  # Fresh installation uses a real hard link. Recent SELinux policies allow
  # this under su on the dedicated emulator but deny it to an ordinary shell.
  rm -rf "$dir"
  rm -f "$plugin"
  (. "$commands/enable")
  (. "$commands/snapshot") | grep -qx '@hold_loaded=true'
  [ -f "$dir/holding" ] && [ -f "$dir/enabled" ]
  echo 'PASS: first-time plugin installation and readback'
fi
echo 'PASS: verified legacy migration, rollback, ownership checks and cancellation'
