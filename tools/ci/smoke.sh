#!/usr/bin/env bash
# Install a Valence APK on the running emulator, make it the home app, press Home, and check that Valence's home activity is
# the one on screen, with no crash or ANR. Also measures cold starts and fails over the budget in tools/ci/budgets.env.
# No runtime permission is granted: Valence must work without any.
#
# Usage: tools/ci/smoke.sh APK OUT_DIR [PACKAGE]
set -uo pipefail
apk="$1"; out="$2"; pkg="${3:-io.github.namanwtf.valence.debug}"
home="$pkg/io.github.namanwtf.valence.HomeActivity"
mkdir -p "$out"
fail() { echo "::error::$*"; adb logcat -d -b all > "$out/logcat-at-failure.txt" 2>/dev/null || true; adb shell dumpsys activity activities > "$out/activities.txt" 2>/dev/null || true; exit 1; }

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 1; done'
adb install -r "$apk" > "$out/install.txt" 2>&1 || { cat "$out/install.txt"; fail "install failed"; }
adb logcat -c

# make Valence the home app (the role holder) and go home
adb shell cmd role add-role-holder android.app.role.HOME "$pkg" 0 > /dev/null 2>&1 \
  || adb shell cmd role add-role-holder android.app.role.HOME "$pkg" > /dev/null 2>&1 \
  || adb shell cmd package set-home-activity "$home" > /dev/null 2>&1 || true
holder="$(adb shell cmd role get-role-holders android.app.role.HOME 2>/dev/null | tr -d '\r')"
echo "home role holder: $holder"
grep -qxF "$pkg" <<< "$holder" || fail "Valence could not be made the home app (holder: $holder)"
# A fresh emulator image can still show a setup or welcome screen of its own (Google's large-screen welcome, for one) over
# the home screen: mark setup done, then press Back and Home a few times until the home activity is the one resumed.
adb shell settings put secure user_setup_complete 1 > /dev/null 2>&1 || true
adb shell settings put global device_provisioned 1 > /dev/null 2>&1 || true
for try in 1 2 3 4; do
  adb shell input keyevent KEYCODE_HOME
  sleep 4
  # the activity on top only: in split screen another one can be resumed as well
  acts="$(adb shell dumpsys activity activities | tr -d '\r')"
  resumed="$(grep -E 'topResumedActivity' <<< "$acts" | head -n 1)"
  [ -n "$resumed" ] || resumed="$(grep -E 'ResumedActivity:' <<< "$acts" | head -n 1)"
  grep -qF "$pkg/io.github.namanwtf.valence.HomeActivity" <<< "$resumed" || grep -qF "$pkg/.HomeActivity" <<< "$resumed" && break
  echo "::warning::something else is on screen (try $try): $resumed"
  [ "$try" -lt 4 ] && { adb shell input keyevent KEYCODE_BACK; sleep 1; }
done
echo "$resumed"
grep -qF "$pkg/io.github.namanwtf.valence.HomeActivity" <<< "$resumed" || grep -qF "$pkg/.HomeActivity" <<< "$resumed" \
  || fail "Valence's home activity is not on screen"

# the home screen is drawn (Compose semantics reach the accessibility tree)
adb shell uiautomator dump /sdcard/home.xml > /dev/null 2>&1 && adb pull /sdcard/home.xml "$out/home.xml" > /dev/null 2>&1
grep -q 'content-desc="Valence home"' "$out/home.xml" 2>/dev/null || fail "the home screen was not drawn (no 'Valence home' node)"
adb shell screencap -p /sdcard/home.png && adb pull /sdcard/home.png "$out/home.png" > /dev/null 2>&1 || true

# Cold starts: bring another app to the front (so the system does not restart home by itself), kill Valence, start its home
# activity and read TotalTime. Only launches that report LaunchState COLD count. The budget is for the CI emulator (software
# rendering, no hardware acceleration of the GPU), set in tools/ci/budgets.env; a phone is several times faster.
. "$(dirname "$0")/budgets.env"
# BUDGET names the emulator's budget in budgets.env (COLD_START_<BUDGET>)
budget_var="COLD_START_${BUDGET:?set BUDGET to a name in budgets.env}"
COLD_START_BUDGET_MS="${!budget_var:-}"
[ -n "$COLD_START_BUDGET_MS" ] || fail "no budget $budget_var in budgets.env"
: > "$out/cold-start.txt"
times=()
for i in 1 2 3 4 5 6; do
  adb shell am start -W -a android.settings.SETTINGS > /dev/null 2>&1
  sleep 1
  adb shell am force-stop "$pkg"
  sleep 1
  res="$(adb shell am start -W -n "$home" -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r')"
  state="$(sed -n 's/^LaunchState: //p' <<< "$res")"; t="$(sed -n 's/^TotalTime: //p' <<< "$res")"
  echo "start $i: ${state:-?} ${t:-?} ms" | tee -a "$out/cold-start.txt"
  # the first launch after install also compiles and warms caches: not counted
  if [ "$i" -gt 1 ] && [ "$state" = "COLD" ] && [ -n "$t" ]; then times+=("$t"); fi
  sleep 2
done
[ "${#times[@]}" -ge 3 ] || fail "fewer than 3 cold starts could be measured"
median="$(printf '%s\n' "${times[@]}" | sort -n | awk '{a[NR]=$1} END {print a[int((NR+1)/2)]}')"
echo "cold start median: $median ms (budget on this emulator: $COLD_START_BUDGET_MS ms)" | tee -a "$out/cold-start.txt"
over_budget=0
[ "$median" -le "$COLD_START_BUDGET_MS" ] || over_budget=1

# A hang shows as an ANR only when input waits for it: touch the home screen, then give the system time to notice.
size="$(adb shell wm size | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -n 1)"
w="${size% *}"; h="${size#* }"
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell input tap $((w / 2)) $((h / 2))
sleep 8
adb logcat -d -b all > "$out/logcat.txt" 2>/dev/null || adb logcat -d > "$out/logcat.txt"
adb shell dumpsys dropbox --print data_app_anr > "$out/dropbox-anr.txt" 2>/dev/null || true
adb shell dumpsys dropbox --print data_app_crash > "$out/dropbox-crash.txt" 2>/dev/null || true
if grep -q -E "ANR in $pkg|Process: $pkg" "$out/logcat.txt" || grep -q -E "Process: $pkg|Package: $pkg" "$out/dropbox-anr.txt" "$out/dropbox-crash.txt"; then
  fail "Valence crashed or stopped responding (see logcat.txt and dropbox-*.txt)"
fi
[ "$over_budget" = 0 ] || fail "cold start median $median ms is over the budget of $COLD_START_BUDGET_MS ms"
echo "smoke ok"
