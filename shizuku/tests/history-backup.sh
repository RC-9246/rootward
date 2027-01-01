#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
base="$here/../app/src/main/java/io/local/rootward"
src="$base/shizuku"
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
mkdir "$stage/classes"
javac --release 8 -encoding UTF-8 -d "$stage/classes" "$src/HistoryBackupFormat.java" "$here/HistoryBackupFormatTest.java"
java -Xmx32m -cp "$stage/classes" io.local.rootward.shizuku.HistoryBackupFormatTest
if [[ -z "${1:-}" ]]; then exit 0; fi
serial=$1
[[ "$serial" =~ ^emulator-[0-9]+$ ]] && [[ "$(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || { echo 'Use a dedicated emulator.'; exit 1; }
sdk=${ANDROID_HOME:?Set ANDROID_HOME}
platform="$sdk/platforms/android-37.2/android.jar"
javac --release 8 -encoding UTF-8 -cp "$platform:$stage/classes" -d "$stage/classes" "$src"/{HistoryBackupStore,LongTerm,BatteryAnalysis,ThresholdPace,UsageWindow,SessionSeries,SessionStats}.java "$base/analysis/TemperatureReading.java" "$here/HistoryBackupDeviceTest.java"
jar cf "$stage/classes.jar" -C "$stage/classes" .
"$sdk/build-tools/37.0.0/d8" --release --min-api 23 --lib "$platform" --output "$stage/tests.jar" "$stage/classes.jar"
guest=$(adb -s "$serial" shell mktemp -d /data/local/tmp/rootward-transfer.XXXXXX | tr -d '\r')
[[ "$guest" =~ ^/data/local/tmp/rootward-transfer\.[a-zA-Z0-9]{6}$ ]] || exit 1
trap 'adb -s "$serial" shell rm -rf "$guest" >/dev/null || true; rm -rf "$stage"' EXIT
adb -s "$serial" push "$stage/tests.jar" "$guest/tests.jar"
adb -s "$serial" shell chmod 444 "$guest/tests.jar"
adb -s "$serial" shell CLASSPATH="$guest/tests.jar" app_process / io.local.rootward.shizuku.HistoryBackupDeviceTest
