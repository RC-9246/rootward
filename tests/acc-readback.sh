#!/usr/bin/env bash
# Host-only integration test. The fake su runs as the current account.
set -eu
project=$(cd "$(dirname "$0")/.." && pwd)
export ROOTWARD_FIXTURE=$(mktemp -d)
trap 'rm -rf "$ROOTWARD_FIXTURE"' EXIT
cd "$ROOTWARD_FIXTURE"
mkdir -p bin runtime supplies/gauge unexpected classes
printf '99\n' > unexpected/capacity
printf '61\n' > supplies/gauge/capacity
printf '376\n' > supplies/gauge/temp
printf 'Not charging\n' > supplies/gauge/status
echo 9 > daemon
cat > configuration <<'CFG'
resume_capacity=50
pause_capacity=75
shutdown_capacity=5
shutdown_temp=55
resume_temp=40
max_temp=45
max_charging_current=1250
max_charging_voltage=4100
cooldown_capacity=4050
cooldown_charge=55
cooldown_pause=5
cooldown_temp=37
cooldown_current=
prioritize_batt_idle_mode=no
CFG
cat > bin/acc <<'ACC'
#!/bin/sh
case "$*" in
    "-v") if [ -s "$ROOTWARD_FIXTURE/version" ]; then cat "$ROOTWARD_FIXTURE/version"
          else echo "v2023.10.16 (202310160)"; fi ;;
    "-sp "*) cat "$ROOTWARD_FIXTURE/configuration" ;;
    "-s "*) printf '%s\n' "$*" >> "$ROOTWARD_FIXTURE/settings-written"
        if [ ! -e "$ROOTWARD_FIXTURE/mismatch" ]; then
            shift
            for field do
                awk -v f="$field" -F= '$1 != substr(f,1,index(f,"=")-1)' configuration > next
                printf '%s\n' "$field" >> next
                mv next configuration
            done
        fi ;;
    "-D") exit "$(cat "$ROOTWARD_FIXTURE/daemon")" ;;
    "-D start") echo 0 > "$ROOTWARD_FIXTURE/daemon"; echo 1 >> "$ROOTWARD_FIXTURE/started" ;;
    *) exit 1 ;;
esac
ACC
cat > bin/su <<'SU'
#!/bin/sh
[ "$1" = -c ] || exit 1
printf '%s\n' "$2" | sed \
    -e 's/$(id -u)/0/g' \
    -e 's|^for acc in .*; do |for acc in "$ROOTWARD_FIXTURE/bin/acc"; do |' \
    -e 's|/sys/class/power_supply|"$ROOTWARD_FIXTURE/supplies"|g' \
    -e 's|/dev/.vr25/acc/|"$ROOTWARD_FIXTURE/runtime/"|g' \
    -e 's|/data/adb/vr25/acc-data|"$ROOTWARD_FIXTURE/data"|g' | /bin/sh
SU
cat > bin/date <<'CLOCK'
#!/bin/sh
if [ "$1" = +%s ] && [ -s "$ROOTWARD_FIXTURE/wall" ]; then cat "$ROOTWARD_FIXTURE/wall"
else /bin/date "$@"; fi
CLOCK
chmod +x bin/acc bin/su bin/date
export PATH="$ROOTWARD_FIXTURE/bin:$PATH"
src="$project/app/src/main/java/io/local/accpanel"
javac -d classes "$src/StrictHold.java" "$src/CareProfile.java" "$src/AccBackend.java" "$project/tests/AccReadbackTest.java"
java -cp classes io.local.accpanel.AccReadbackTest
