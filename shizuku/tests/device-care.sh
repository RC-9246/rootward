#!/usr/bin/env bash
# Run the Android SQLite, wake-stat and local Shelly protocol tests against a dedicated emulator.
set -euo pipefail
serial=${1:?Pass the test emulator serial, e.g. emulator-5554}
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo "Use a test emulator." >&2; exit 2; }
[[ "$(adb -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')" -ge 24 ]] || exit 2
tests=$(cd "$(dirname "$0")" && pwd)
src="$tests/../app/src/main/java/io/local/rootward"
sdk=${ANDROID_HOME:?Set ANDROID_HOME}
platform="$sdk/platforms/android-37.2/android.jar"
stage=$(mktemp -d)
guest=$(adb -s "$serial" shell mktemp -d /data/local/tmp/rootward-device.XXXXXX | tr -d '\r')
[[ "$guest" =~ ^/data/local/tmp/rootward-device\.[a-zA-Z0-9]{6}$ ]] || exit 1
server=""
cleanup() {
    if [[ -n "$server" ]]; then kill "$server" 2>/dev/null || true; fi
    adb -s "$serial" shell rm -rf "$guest" >/dev/null || true
    rm -rf "$stage"
}
trap cleanup EXIT
mkdir "$stage/classes"
javac -encoding UTF-8 --release 8 -cp "$platform" -d "$stage/classes" "$src/analysis/TemperatureReading.java" "$src/analysis/WakeStats.java" \
    "$src"/shizuku/{BatteryAnalysis,ThresholdPace,UsageWindow,SessionSeries,SessionStats,LongTerm,OutletClient,HaSwitch,ShellyPlug,OutletPolicy}.java \
    "$tests"/{LongTermDeviceTest,ShellyDeviceTest}.java
jar cf "$stage/classes.jar" -C "$stage/classes" .
"$sdk/build-tools/37.0.0/d8" --release --min-api 24 --lib "$platform" --output "$stage/tests.jar" "$stage/classes.jar"
adb -s "$serial" push "$stage/tests.jar" "$guest/tests.jar"
adb -s "$serial" shell chmod 444 "$guest/tests.jar"
python3 "$tests/shelly-fixture.py" > "$stage/port" 2>"$stage/http.log" &
server=$!
for attempt in {1..100}; do [[ -s "$stage/port" ]] && break; sleep 0.05; done
port=$(cat "$stage/port")
[[ "$port" =~ ^[0-9]+$ ]] || exit 1
for test in LongTermDeviceTest ShellyDeviceTest; do
    adb -s "$serial" shell CLASSPATH="$guest/tests.jar" app_process / "io.local.rootward.shizuku.$test" "http://10.0.2.2:$port"
done
