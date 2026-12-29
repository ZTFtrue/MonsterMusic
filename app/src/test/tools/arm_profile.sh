#!/bin/sh
# Run during steady playback. Compare identical track, effects, route and charge state.
set -eu
pkg=${1:-com.ztftrue.music.debug}
interval=${2:-60}
case "$pkg" in com.ztftrue.music|com.ztftrue.music.debug) ;; *) exit 2;; esac
case "$interval" in ''|*[!0-9]*|0) exit 2;; esac
abi=$(adb shell getprop ro.product.cpu.abi | tr -d '\r')
case "$abi" in arm*) ;; *) echo "Physical ARM device required ($abi)" >&2; exit 1;; esac
pid=$(adb shell pidof -s "$pkg" | tr -d '\r')
test -n "$pid"
snapshot() {
    adb shell dumpsys battery | grep -Ei 'powered:|charge counter:|temperature:|level:|voltage:'
    adb shell dumpsys thermalservice | grep -i 'thermal status' || true
}
ticks() { adb shell cat "/proc/$pid/stat" | sed 's/^.*) //' | awk '{print $12+$13}'; }
hz=$(adb shell getconf CLK_TCK | tr -d '\r')
echo "$abi $pkg pid=$pid"
snapshot
start=$(ticks)
t0=$(adb shell cat /proc/uptime | cut -d' ' -f1)
sleep "$interval"
end=$(ticks)
t1=$(adb shell cat /proc/uptime | cut -d' ' -f1)
test -n "$start" && test -n "$end"
awk -v a="$start" -v b="$end" -v hz="$hz" -v dt="$(awk "BEGIN {print $t1-$t0}")" 'BEGIN {printf "CPU (one core): %.2f%%\n",100*(b-a)/hz/dt}'
snapshot
