#!/usr/bin/env bash
# Usage from the repository root: bash shizuku/tests/run-model-probe.sh [path-to-older-source-root]
set -euo pipefail
tests="$(cd "$(dirname "$0")" && pwd)"
here="$(cd "$tests/../.." && pwd)"
out=$(mktemp -d "${TMPDIR:-/tmp}/rootward-models.XXXXXX")
trap 'rm -rf "$out"' EXIT
probe() {
    local src="$1/shizuku/app/src/main/java/io/local/rootward" classes="$out/$2"
    mkdir -p "$classes"
    javac -encoding UTF-8 --release 8 -d "$classes" "$src/analysis/TemperatureReading.java" \
      "$src"/shizuku/{BatteryAnalysis,ThresholdPace,UsageWindow,SessionSeries,SessionStats,AccessoryTrial,CareForecast,TrendHistory}.java \
      "$tests/ModelProbe.java"
    echo "=== $2 ==="
    java -Xmx32m -cp "$classes" io.local.rootward.shizuku.ModelProbe
}
if [[ "$#" -eq 1 ]]; then probe "$1" baseline; fi
probe "$here" candidate
