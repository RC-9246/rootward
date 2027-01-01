#!/usr/bin/env bash
# Side-by-side builds use separate app IDs. Never use the stable signing folder by default.
set -euo pipefail
cd "$(dirname "$0")"
export ACC_SIGNING_DIR="${ACC_SIGNING_DIR:-$PWD/../signing-preview}"
./build.sh --preview
./shizuku/build.sh --preview
