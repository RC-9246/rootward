#!/usr/bin/env bash
# Build an in-place upgrade pair only when the signing certificate matches the
# locally verified ACC 2.3.1 and Shizuku 1.9 APKs. Never create a replacement key.
set -euo pipefail
cd "$(dirname "$0")"
if [[ -z "${ACC_SIGNING_DIR:-}" || ! -r "$ACC_SIGNING_DIR/accpanel.p12" || ! -r "$ACC_SIGNING_DIR/passphrase" ]]; then
    echo "Set ACC_SIGNING_DIR to the original, private Rootward signing folder." >&2
    exit 1
fi
export ACC_SIGNING_DIR="$(cd "$ACC_SIGNING_DIR" && pwd)"
export ROOTWARD_REQUIRE_ORIGINAL=1
./build.sh
./shizuku/build.sh
echo 'Verified both original signing certificates. No files were published.'
