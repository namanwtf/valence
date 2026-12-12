#!/usr/bin/env bash
# Install a Valence APK on the running emulator, make it the home app, press Home, and check that Valence's home activity is
# the one on screen, with no crash. Also measures a cold start (am start -W) a few times and prints the times.
#
# Usage: tools/ci/smoke.sh APK OUT_DIR [PACKAGE]
set -uo pipefail
apk="$1"; out="$2"; pkg="${3:-io.github.namanwtf.valence.debug}"
home="$pkg/io.github.namanwtf.valence.HomeActivity"
mkdir -p "$out"
fail() { echo "::error::$*"; adb logcat -d > "$out/logcat.txt" 2>/dev/null || true; adb shell dumpsys activity activities > "$out/activities.txt" 2>/dev/null || true; exit 1; }

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 1; done'
adb install -r -g "$apk" > "$out/install.txt" 2>&1 || { cat "$out/install.txt"; fail "install failed"; }
adb logcat -c

# make Valence the home app (the role holder) and go home
adb shell cmd role add-role-holder android.app.role.HOME "$pkg" 0 > /dev/null 2>&1 \
  || adb shell cmd role add-role-holder android.app.role.HOME "$pkg" > /dev/null 2>&1 \
  || adb shell cmd package set-home-activity "$home" > /dev/null 2>&1 || true
holder="$(adb shell cmd role get-role-holders android.app.role.HOME 2>/dev/null | tr -d '\r')"
echo "home role holder: $holder"
[[ "$holder" == *"$pkg"* ]] || fail "Valence could not be made the home app (holder: $holder)"
adb shell input keyevent KEYCODE_HOME
sleep 4

resumed="$(adb shell dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity:' | head -n 3 | tr -d '\r')"
echo "$resumed"
grep -q "$pkg/io.github.namanwtf.valence.HomeActivity\|$pkg/.HomeActivity" <<< "$resumed" || fail "Valence's home activity is not on screen"

# the home screen is drawn (Compose semantics reach the accessibility tree)
adb shell uiautomator dump /sdcard/home.xml > /dev/null 2>&1 && adb pull /sdcard/home.xml "$out/home.xml" > /dev/null 2>&1
grep -q 'content-desc="Valence home"' "$out/home.xml" 2>/dev/null || fail "the home screen was not drawn (no 'Valence home' node)"
adb shell screencap -p /sdcard/home.png && adb pull /sdcard/home.png "$out/home.png" > /dev/null 2>&1 || true

# cold starts: kill the process, start the home activity, read TotalTime
: > "$out/cold-start.txt"
for i in 1 2 3 4 5; do
  adb shell am force-stop "$pkg"
  sleep 1
  t="$(adb shell am start -W -n "$home" -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | sed -n 's/^TotalTime: //p')"
  echo "cold start $i: ${t:-?} ms" | tee -a "$out/cold-start.txt"
  sleep 2
done

if adb logcat -d | grep -E "FATAL EXCEPTION|ANR in" | grep -q -E "$pkg|FATAL EXCEPTION"; then
  adb logcat -d > "$out/logcat.txt"
  grep -q "Process: $pkg" "$out/logcat.txt" && fail "Valence crashed or stopped responding (see logcat.txt)"
fi
adb logcat -d > "$out/logcat.txt"
echo "smoke ok"
