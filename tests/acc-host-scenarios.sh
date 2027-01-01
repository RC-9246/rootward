#!/usr/bin/env bash
# Host only. No device, daemon or elevated privileges. Optional argument is
# the original v7 rootward_hold.sh from the ACC 2.4 archive.
set -eu
project=$(cd "$(dirname "$0")/.." && pwd)
previous=${1:-"$project/../baseline/app/src/main/res/raw/rootward_hold.sh"}
stage=$(mktemp -d "${TMPDIR:-/tmp}/rootward-scenarios.XXXXXX")
trap 'rm -rf "$stage"' EXIT
export TMPDIR=$stage
src="$project/app/src/main/java/io/local/accpanel"
raw="$project/app/src/main/res/raw"; plugin="$raw/rootward_hold.sh"
tests="$project/tests"
unzip -q "$raw/acc_module.zip" install/accd.sh install/misc-functions.sh install/batt-interface.sh -d "$stage"
bash "$tests/acc-readback.sh"
bash "$tests/alarm-lease.sh"
bash "$tests/acc-transition.sh"
bash "$tests/strict-hold.sh" "$plugin" "$stage" "$stage/install"
bash "$tests/oneplus-hold.sh" "$plugin" "$stage/install"
bash "$tests/trip-hold.sh" "$plugin" "$stage/install" "$stage"
mkdir -p "$stage/cmd" "$stage/classes"
javac --release 8 -encoding UTF-8 -d "$stage/classes" "$src/StrictHold.java" "$tests/ManualCommands.java"
java -cp "$stage/classes" io.local.accpanel.ManualCommands "$plugin" "$stage/cmd" --host
for command in "$stage"/cmd/*; do bash -n "$command"; done
if [ -f "$previous" ]; then
  ROOTWARD_TEST_HOST=$(uname -s) bash "$tests/migrate-hold.sh" "$stage/cmd" "$previous" loaded-v7-pid
else
  echo 'SKIP v7 migration. Pass the unmodified ACC 2.4 rootward_hold.sh as argument 1.' >&2
  [ "$#" = 0 ] || exit 1
fi
