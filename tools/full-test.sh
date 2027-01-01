#!/usr/bin/env bash
# Tests every part of Glint on the phone connected over adb: about 15 to 20 minutes.
#
# It installs a SEPARATE app (com.edgelite.app.phonetest) beside your Glint and removes it at the end.
# Your own Glint is never updated, cleared or uninstalled. Results and screenshots go to
# test-output/<time>-full/. Keep the phone unlocked and leave it alone until this says it's done;
# near the end it locks the phone and asks you to unlock it once.
#   bash tools/full-test.sh
set -u
cd "$(dirname "$0")/.."
REAL=com.edgelite.app
PKG=$REAL.phonetest
OUT="test-output/$(date +%Y%m%d-%H%M%S)-full"
mkdir -p "$OUT"
say()  { echo "$*" | tee -a "$OUT/run.txt"; }
stop() { say ""; say "STOPPED: $*"; exit 1; }

ADB="${ADB:-adb}"
for t in "$ADB" "$HOME/platform-tools/adb" "$HOME/Android/Sdk/platform-tools/adb"; do
  if command -v "$t" >/dev/null 2>&1; then ADB="$t"; break; fi
done
command -v "$ADB" >/dev/null 2>&1 || stop "adb was not found. Run again with ADB=/path/to/adb in front."
"$ADB" get-state >/dev/null 2>&1 || stop "no phone is connected, more than one is, or it needs you to allow USB debugging. With two phones, put ANDROID_SERIAL=<serial> in front (see: adb devices)."
s() { "$ADB" shell "$@" 2>/dev/null | tr -d '\r'; }
real() { s dumpsys package "$REAL" | grep -E "versionName=|firstInstallTime=|lastUpdateTime=" | sort -u; }

say "Phone: $(s getprop ro.product.model), Android $(s getprop ro.build.version.release)"
BEFORE="$(real)"

say "1/4  Code checks and builds (a few minutes)…"
if bash gradlew testDebugUnitTest > "$OUT/unit-tests.txt" 2>&1; then say "     unit tests passed"; else say "     unit tests FAILED, see $OUT/unit-tests.txt"; fi
if bash gradlew lintDebug > "$OUT/lint-run.txt" 2>&1; then say "     lint passed"; else say "     lint found problems, see $OUT/lint.txt"; fi
cp app/build/reports/lint-results-debug.txt "$OUT/lint.txt" 2>/dev/null
cp app/build/intermediates/lint_intermediate_text_report/debug/*/lint-results-debug.txt "$OUT/lint.txt" 2>/dev/null
bash gradlew -PphoneTest assembleDebug assembleDebugAndroidTest > "$OUT/build.txt" 2>&1 || { tail -25 "$OUT/build.txt"; stop "the test app didn't build, see $OUT/build.txt"; }
APP=app/build/outputs/apk/debug/app-debug.apk
TEST=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
[ -f "$APP" ] && [ -f "$TEST" ] || stop "the test app wasn't where it was expected."
# never go on with something that could land on top of the real app
NAME="$(sed -n 's/.*"applicationId": *"\([^"]*\)".*/\1/p' app/build/outputs/apk/debug/output-metadata.json | head -1)"
[ "$NAME" = "$PKG" ] || stop "the test app is called '$NAME' instead of $PKG, so it was not installed."

ACC="$(s settings get secure enabled_accessibility_services)"
ACC_ON="$(s settings get secure accessibility_enabled)"
cleanup() {
  trap - EXIT INT TERM
  "$ADB" shell dumpsys battery reset >/dev/null 2>&1
  "$ADB" uninstall "$PKG.test" >/dev/null 2>&1
  "$ADB" uninstall "$PKG" >/dev/null 2>&1
  # the accessibility switches go back exactly as they were, your Glint's included
  if [ -n "$ACC" ] && [ "$ACC" != "null" ]; then
    "$ADB" shell settings put secure enabled_accessibility_services "$ACC" >/dev/null 2>&1
    "$ADB" shell settings put secure accessibility_enabled "${ACC_ON:-1}" >/dev/null 2>&1
  fi
  if [ "$(real)" = "$BEFORE" ]; then say "Your own Glint: untouched."; else say "CHECK: your own Glint changed during the test:"; say "$BEFORE"; say "$(real)"; fi
}
trap cleanup EXIT INT TERM

say "2/4  Installing the test app beside your Glint…"
"$ADB" uninstall "$PKG" >/dev/null 2>&1
"$ADB" install -t "$APP" >> "$OUT/run.txt" 2>&1 || stop "the phone refused the test app (on some phones: turn on \"Install via USB\")."
"$ADB" install -t "$TEST" >> "$OUT/run.txt" 2>&1 || stop "the phone refused the tests."

say "3/4  Testing. Unlock the phone and leave it alone…"
"$ADB" logcat -b crash -c >/dev/null 2>&1
"$ADB" shell am instrument -w "$PKG.test/app.glint.PhoneTest" 2>&1 | tee "$OUT/instrument.txt"

say "4/4  Collecting results…"
"$ADB" exec-out run-as "$PKG" tar -cf - -C files phone-test > "$OUT/phone-test.tar" 2>/dev/null
tar -xf "$OUT/phone-test.tar" -C "$OUT" 2>/dev/null && rm -f "$OUT/phone-test.tar"
"$ADB" logcat -b crash -d -v time 2>/dev/null | grep -A40 "$PKG" > "$OUT/crashes.txt"
echo
R="$OUT/phone-test/results.txt"
if [ -f "$R" ]; then
  grep -E "^(FAIL|SKIP)" "$R" | tee -a "$OUT/run.txt"
  grep -E "^DONE" "$R" | tee -a "$OUT/run.txt" || say "The test stopped before the end; the last thing it did: $(tail -1 "$R")"
else say "No results came back, see $OUT/instrument.txt"; fi
say "Results are in $OUT"
