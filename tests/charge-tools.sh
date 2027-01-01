#!/system/bin/sh
# Supply the signed tool script and ManualCommands' freezer-runtime. Run as root on a test emulator.
set -eu
fixture=$(mktemp -d "${TMPDIR:-/data/local/tmp}/rootward-tools.XXXXXX")
trap 'rm -rf "$fixture"' EXIT
base=$fixture/data
dir=$base/rootward-hold
lock=$fixture/runtime/acc.lock
mkdir -p "$dir" "$fixture/runtime" "$fixture/hw/battery" "$fixture/dev/freezer/test" "$fixture/cgroup/test"
sed -e 's|/dev/.vr25/acc/|$fixture/runtime/|g' -e 's|/sys/class/power_supply/|$fixture/hw/|g' \
    -e 's|/dev/freezer|$fixture/dev/freezer|g' -e 's|/proc/|$fixture/proc/|g' "$1" > "$fixture/tools"
sed -e 's|/proc/|$fixture/proc/|g' -e 's|/dev/freezer|$fixture/dev/freezer|g' \
    -e 's|/sys/fs/cgroup|$fixture/cgroup|g' "$2" > "$fixture/runtime-lib"
. "$fixture/runtime-lib"
. "$fixture/tools"
has() { [ -e "$1" ] || [ -L "$1" ]; }
reg() { [ -f "$1" ] && [ ! -L "$1" ]; }
private_dir() { return 1; }
secure_parent() { [ "$1" = "$base" ] && [ -d "$1" ]; }
yes_() { "$@" || { echo "failed: $*" >&2; exit 1; }; }
no_() { if "$@"; then echo "unexpected success: $*" >&2; exit 1; fi; }
acc=fixture_acc
g=$fixture/hw/battery/constant_charge_current
fixture_acc() {
    case "$1" in
        -v) echo 'v2023.10.16 (202310160)';;
        -D) return 0;;
        -sp) echo "max_charging_current=$(command cat "$fixture/config")";;
        -sc)
            if [ "$2" = - ]; then : > "$fixture/config"; echo 1500000 > "$g"
            else echo "$2" > "$fixture/config"
                if [ ! -f "$fixture/decline" ]; then echo "$((1000*$2))" > "$g"; fi
            fi;;
        *) return 2;;
    esac
}
: > "$fixture/config"; echo 1500000 > "$g"
: > "$fixture/runtime/.ch-curr-read"
echo 'battery/constant_charge_current::v000::1500000' > "$fixture/runtime/ch-curr-ctrl-files"
run() { (do_tool "$@"); }
for rate in 500 750 1000; do
    yes_ run slow "$rate"
    yes_ test "$(command cat "$g")" = "$((1000*rate))"
    no_ run slow 500
    yes_ run undo
    yes_ test "$(command cat "$g")" = 1500000
done
touch "$fixture/decline"; no_ run slow 500
yes_ test ! -s "$fixture/config"; yes_ test ! -e "$base/rootward-controls/slow"
rm "$fixture/decline"; yes_ run slow 750
echo 900 > "$fixture/config"; no_ run undo
yes_ test "$(command cat "$fixture/config")" = 900
yes_ test -f "$base/rootward-controls/slow"
echo 750 > "$fixture/config"; yes_ run undo
echo 'other/constant_charge_current::v000::1500000' > "$fixture/runtime/ch-curr-ctrl-files"
no_ run slow 1000; yes_ test ! -s "$fixture/config"

# Simulate the kernel's exported freezer records for only these fake PIDs.
for n in 101 102 103; do mkdir -p "$fixture/proc/$n"; done
echo 101 > "$lock"; printf '/data/adb/vr25/acc/accd.sh\0' > "$fixture/proc/101/cmdline"
printf 'Uid:\t0 0 0 0\n' > "$fixture/proc/101/status"; echo '2:freezer:/test' > "$fixture/proc/101/cgroup"
printf '101\n102\n103\n' > "$fixture/dev/freezer/test/cgroup.procs"; : > "$fixture/dev/freezer/cgroup.procs"
echo FROZEN > "$fixture/dev/freezer/test/freezer.state"
for n in 102 103; do echo sleep > "$fixture/proc/$n/comm"; done
echo 'PPid: 101' > "$fixture/proc/102/status"; echo 'PPid: 99' > "$fixture/proc/103/status"
cat() {
    if [ "$1" = "$fixture/dev/freezer/test/freezer.state" ] && [ "$(command cat "$fixture/dev/freezer/cgroup.procs")" = 101 ]; then
        command echo THAWED
    else command cat "$@"; fi
}
echo() {
    case "${1:-}" in 101|102|103) printf '%s\n' "$1" >> "$fixture/moved";; esac
    command echo "$@"
}
yes_ test "$(run status | sed -n 's/^freezer=//p')" = frozen
yes_ run recover
yes_ test "$(tr '\n' , < "$fixture/moved")" = '102,101,'
yes_ test "$(command cat "$fixture/dev/freezer/test/freezer.state")" = FROZEN
echo '0::/test' > "$fixture/proc/101/cgroup"; echo 'frozen 1' > "$fixture/cgroup/test/cgroup.events"
yes_ test "$(run status | sed -n 's/^hierarchy=//p')" = v2; no_ run recover
echo 'Uid: 10000' > "$fixture/proc/101/status"
yes_ test "$(run status | sed -n 's/^freezer=//p')" = unknown; no_ run recover
echo 'PASS current limits, readback, rollback, external change, frozen identity and isolated recovery'

# Verify the application-facing acknowledgements against the actual tool logic.
# All state, inputs and target files, including the alarm clock, are synthetic.
mkdir -p "$fixture/proc/sys/kernel/random"
echo '1000.00 300.00' > "$fixture/proc/uptime"
echo '12345678-abcd-1234-abcd-1234567890ab' > "$fixture/proc/sys/kernel/random/boot_id"
touch "$dir/enabled"
private_dir() { [ ! -f "$fixture/no-access" ]; }
valid_plugin() { return 0; }
loaded() { return 0; }
fixture_acc() {
    [ "$1" = -sp ] || return 2
    printf 'resume_capacity=50\npause_capacity=75\nresume_temp=%s\n' "$(command cat "$fixture/resume")"
}
echo 8 > "$fixture/resume"
yes_ run cold 5 8
yes_ test "$(command cat "$dir/cold")" = '5 8'
no_ run cold 5 9
echo bogus > "$fixture/resume"; no_ run cold 4 7
yes_ test "$(command cat "$dir/cold")" = '5 8'
yes_ run cold 0 0; no_ test -e "$dir/cold"
end=$(($(date +%s)+1200))
no_ run alarm "$end" 71
yes_ test "$(run alarm "$end" 90)" = alarm=recorded
yes_ test -f "$dir/alarm-lease"
touch "$fixture/no-access"
no_ run alarm-clear
rm "$fixture/no-access"
# A failed deletion and a command claiming success without removing the
# lease must both leave its cancellation unconfirmed.
(rm() { return 1; }; no_ run alarm-clear)
(rm() { return 0; }; no_ run alarm-clear)
yes_ test -f "$dir/alarm-lease"
yes_ test "$(run alarm-clear)" = alarm=cleared
no_ test -e "$dir/alarm-lease"
yes_ test "$(run alarm-clear)" = alarm=cleared
mkdir "$dir/alarm-lease"
no_ run alarm "$end" 90
no_ run alarm-clear
echo 'PASS cold/hot overlap, alarm readback, inaccessible directory, failed removal and idempotent cancellation'
