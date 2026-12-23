#!/usr/bin/env bash
# Collects what Glint needs to find a crash or why it didn't start, from the phone connected
# over adb. Nothing is installed or changed on the phone. Results go to test-output/<time>-<label>.
#   bash tools/glint-diag.sh boot   # after a restart, before opening Glint
#   bash tools/glint-diag.sh lock   # right after corners crashed or vanished
set -u
cd "$(dirname "$0")/.."
PKG=com.edgelite.app
LABEL="${1:-diag}"
OUT="test-output/$(date +%Y%m%d-%H%M%S)-$LABEL"
mkdir -p "$OUT"
ADB="${ADB:-adb}"
command -v "$ADB" >/dev/null 2>&1 || ADB="$HOME/platform-tools/adb"
command -v "$ADB" >/dev/null 2>&1 || ADB="$HOME/Android/Sdk/platform-tools/adb"
command -v "$ADB" >/dev/null 2>&1 || { echo "adb not found. Set ADB=/path/to/adb and run again." | tee "$OUT/error.txt"; exit 1; }
"$ADB" get-state >/dev/null 2>&1 || { echo "No phone connected over adb." | tee "$OUT/error.txt"; exit 1; }
s() { "$ADB" shell "$@" 2>&1; }

echo "Collecting into $OUT"
{
  echo "model: $(s getprop ro.product.model)"
  echo "android: $(s getprop ro.build.version.release) (sdk $(s getprop ro.build.version.sdk))"
  echo "build: $(s getprop ro.build.display.id)"
  echo "uptime: $(s uptime)"
  echo "glint pid: $(s pidof $PKG)"
  echo "standby bucket: $(s am get-standby-bucket $PKG)"
  echo "version: $(s dumpsys package $PKG | grep -m1 versionName)"
} > "$OUT/phone.txt"

# why Glint's process ended recently (crash, killed for memory, killed by the system, ...)
s dumpsys activity exit-info $PKG > "$OUT/exit-info.txt"
# crashes and "app not responding" for any app; Glint's lines are what matter
"$ADB" logcat -b crash -d -v time > "$OUT/crash-buffer.txt" 2>&1
# everything logged since the phone started that mentions Glint
"$ADB" logcat -b main,system,events -d -v time 2>&1 \
  | grep -iE "edgelite|app\.glint|Glint|AndroidRuntime|NotificationListener|AccessibilityManager|BOOT_COMPLETED" \
  > "$OUT/glint-log.txt"
# is the notification reader connected, is the lock-screen service on, is the check job there
s dumpsys notification | grep -iE -A2 "edgelite|Live notification listeners|enabled_listeners" > "$OUT/listener.txt"
s settings get secure enabled_accessibility_services > "$OUT/accessibility.txt"
s dumpsys accessibility | grep -iE -B2 -A6 "edgelite|Glint" >> "$OUT/accessibility.txt"
s dumpsys jobscheduler $PKG | grep -iE -A8 "JOB #|7302|7303" > "$OUT/jobs.txt"
s dumpsys deviceidle whitelist | grep -i edgelite > "$OUT/battery-exempt.txt"
s appops get $PKG > "$OUT/appops.txt"
# how Android ranks Glint's process right now (cached or frozen processes get events late)
s dumpsys activity processes $PKG | grep -iE "edgelite|oom|adj|procState|cached|frozen|curSchedGroup" > "$OUT/process.txt"
# Glint's own notes (debug builds): screen events, corners shown or hidden, services connecting
"$ADB" logcat -d -v time -s Glint > "$OUT/glint-notes.txt" 2>&1
s dumpsys window windows | grep -iE -B1 -A3 "Glint corner|edgelite" > "$OUT/windows.txt"

echo "Done. Tell Claude the folder: $OUT"
