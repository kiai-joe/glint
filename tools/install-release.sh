#!/usr/bin/env bash
# Builds the signed release and installs it over the Glint already on the connected phone,
# keeping its data. It never uninstalls: if the update can't be done in place, it stops and says why.
set -u
cd "$(dirname "$0")/.."

PKG=com.edgelite.app
APK=app/build/outputs/apk/release/app-release.apk
OUT="test-output/$(date +%Y%m%d-%H%M%S)-release"
mkdir -p "$OUT"
LOG="$OUT/install.txt"

say()  { echo "$*" | tee -a "$LOG"; }
stop() { say ""; say "STOPPED: $*"; say "Nothing was changed on the phone."; exit 1; }

# ---- tools
ADB="${ADB:-adb}"
for t in "$ADB" "$HOME/platform-tools/adb" "$HOME/Android/Sdk/platform-tools/adb"; do
  if command -v "$t" >/dev/null 2>&1; then ADB="$t"; break; fi
done
command -v "$ADB" >/dev/null 2>&1 || stop "adb was not found. Run again with ADB=/path/to/adb in front."
SDK="$(sed -n 's/^sdk\.dir=//p' local.properties 2>/dev/null)"
SDK="${SDK:-$HOME/Android/Sdk}"
SIGNER="${APKSIGNER:-$(ls -d "$SDK"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)}"
[ -n "$SIGNER" ] && [ -x "$SIGNER" ] || stop "apksigner was not found in $SDK/build-tools."

cert() { "$SIGNER" verify --print-certs "$1" 2>/dev/null | sed -n 's/.*certificate SHA-256 digest: *//p' | head -1; }
info() { "$ADB" shell dumpsys package "$PKG" 2>/dev/null | tr -d '\r' | sed -n "s/^ *$1=\([^ ].*\)$/\1/p" | head -1; }

# ---- phone
"$ADB" get-state >/dev/null 2>&1 || stop "no single phone is ready. Connect one phone and allow USB debugging on it."
say "Phone: $("$ADB" shell getprop ro.product.model | tr -d '\r')"

# ---- build
say "Building the signed release (this takes a minute or two)..."
./gradlew assembleRelease > "$OUT/gradle.txt" 2>&1 || { tail -30 "$OUT/gradle.txt"; stop "the build failed. Details are in $OUT/gradle.txt"; }
[ -f "$APK" ] || stop "no signed app was built. Check that keystore.properties points at your key."
NEW="$(cert "$APK")"
[ -n "$NEW" ] || stop "the built app isn't signed. Check that keystore.properties points at your key."

# ---- is it safe to update in place?
OLDPATH="$("$ADB" shell pm path "$PKG" 2>/dev/null | tr -d '\r' | sed -n 's/^package://p' | grep -m1 'base\.apk$')"
FIRST=""
if [ -n "$OLDPATH" ]; then
  "$ADB" pull "$OLDPATH" "$OUT/.installed.apk" >/dev/null 2>&1 || stop "couldn't read the installed app to check its key."
  OLD="$(cert "$OUT/.installed.apk")"; rm -f "$OUT/.installed.apk"
  [ -n "$OLD" ] || stop "couldn't read the installed app's key."
  FIRST="$(info firstInstallTime)"
  say "On the phone now: version $(info versionName), first installed $FIRST"
  if [ "$OLD" != "$NEW" ]; then
    say "Key on the phone: $OLD"
    say "Your release key: $NEW"
    stop "the Glint on the phone was signed with a different key, most likely a debug build.
Android can only replace it by uninstalling, which would erase its data.
In Glint, use Settings > Backup & restore to save a backup file first, then decide."
  fi
else
  say "Glint isn't on this phone yet, so there is no data to keep."
fi

# ---- install, keeping data (-r = replace in place)
say "Installing..."
RESULT="$("$ADB" install -r "$APK" 2>&1 | tr -d '\r')"
echo "$RESULT" >> "$LOG"
echo "$RESULT" | grep -q '^Success' || { echo "$RESULT"; stop "the phone refused the update."; }

AFTER="$(info firstInstallTime)"
say "Installed version $(info versionName)."
if [ -n "$FIRST" ]; then
  if [ "$FIRST" = "$AFTER" ]; then say "Updated in place: the first-install date is unchanged, so the data was kept."
  else say "WARNING: the first-install date changed from $FIRST to $AFTER. Check your setup in Glint."; fi
fi
"$ADB" shell am start -n "$PKG/app.glint.MainActivity" >/dev/null 2>&1
say "Done. Glint is open on the phone."
