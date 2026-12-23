#!/usr/bin/env bash
# Builds Glint, runs the unit tests, installs on the phone connected over adb, and records what
# happens while you go through the checklist. Everything lands in test-output/<time>/ so it can
# be read back afterwards. Only Glint's own log lines and crashes are kept, not the whole phone log.
set -u
cd "$(dirname "$0")/.."

PKG=com.edgelite.app
OUT="test-output/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"

ADB="${ADB:-adb}"
command -v "$ADB" >/dev/null 2>&1 || ADB="$HOME/platform-tools/adb"
command -v "$ADB" >/dev/null 2>&1 || ADB="$HOME/Android/Sdk/platform-tools/adb"
if ! command -v "$ADB" >/dev/null 2>&1 && [ ! -x "$ADB" ]; then
  echo "adb not found. Set ADB=/path/to/adb and run again." | tee "$OUT/error.txt"; exit 1
fi

say() { echo; echo "== $*"; }

say "Phone"
"$ADB" devices -l | tee "$OUT/devices.txt"
if ! "$ADB" get-state >/dev/null 2>&1; then
  echo "No phone is connected (or it needs you to allow USB debugging)." | tee "$OUT/error.txt"; exit 1
fi
{
  echo "model: $("$ADB" shell getprop ro.product.model)"
  echo "android: $("$ADB" shell getprop ro.build.version.release) (sdk $("$ADB" shell getprop ro.build.version.sdk))"
  echo "maker: $("$ADB" shell getprop ro.product.manufacturer)"
} | tr -d '\r' | tee "$OUT/phone.txt"

say "Unit tests and debug build (this takes a minute)"
if ./gradlew testDebugUnitTest assembleDebug > "$OUT/gradle.txt" 2>&1; then
  echo "build ok"
else
  echo "build or tests FAILED - see $OUT/gradle.txt"; tail -30 "$OUT/gradle.txt"
fi
cp -r app/build/test-results "$OUT/" 2>/dev/null

APK=app/build/outputs/apk/debug/app-debug.apk
[ -f "$APK" ] || { echo "No APK was built." | tee -a "$OUT/error.txt"; exit 1; }

say "Installing"
"$ADB" install -r "$APK" 2>&1 | tee "$OUT/install.txt"

say "Granting what adb is allowed to grant"
{
  "$ADB" shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
  "$ADB" shell cmd notification allow_listener "$PKG/app.glint.EdgeListener"
  "$ADB" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
} 2>&1 | tee "$OUT/grants.txt"
echo "(The accessibility switch for lock-screen glows has to be turned on by hand on the phone.)"

"$ADB" logcat -c
"$ADB" logcat -v threadtime > "$OUT/.full-log.txt" 2>&1 &
LOGPID=$!

"$ADB" shell am start -n "$PKG/app.glint.MainActivity" >/dev/null 2>&1
sleep 2
"$ADB" exec-out screencap -p > "$OUT/01-home.png" 2>/dev/null

cat <<'EOF'

== Now try these on the phone (take your time):
  1. Lock the phone. Get a message. Tap the glow; while the PIN prompt is up, get another
     message. Unlock: the panel should open.
  2. Double-tap a glow: it clears and "Cleared · Undo" appears. Tap Undo: it comes back.
  3. Home > Notifications: "Keep a history" is off. Turn it on, get a message, check "This week".
  4. Edit a glow > Starred contacts only. Then in phone Settings remove Glint's contacts
     permission and get a message from someone not starred: it should still glow.
  5. Anything else you want checked.

Press Enter here when you're done.
EOF
read -r _

"$ADB" exec-out screencap -p > "$OUT/02-end.png" 2>/dev/null
kill "$LOGPID" 2>/dev/null; sleep 1

# keep only Glint's lines and crashes, not other apps' logs
PIDS=$("$ADB" shell pidof "$PKG" | tr -d '\r')
grep -E "glint|edgelite|AndroidRuntime|FATAL|ANR in|$PKG${PIDS:+|$(echo "$PIDS" | tr ' ' '|')}" \
  "$OUT/.full-log.txt" | grep -Ev "^\s*$" > "$OUT/glint-log.txt"
rm -f "$OUT/.full-log.txt"

"$ADB" shell dumpsys activity services "$PKG" > "$OUT/services.txt" 2>&1
"$ADB" shell dumpsys jobscheduler | grep -A3 "$PKG" > "$OUT/jobs.txt" 2>&1
"$ADB" shell appops get "$PKG" > "$OUT/appops.txt" 2>&1
"$ADB" shell dumpsys package "$PKG" | grep -E "versionName|granted=|targetSdk" > "$OUT/package.txt" 2>&1

say "Done"
echo "Results are in $OUT"
grep -c "FATAL EXCEPTION" "$OUT/glint-log.txt" | xargs -I{} echo "crashes: {}"
