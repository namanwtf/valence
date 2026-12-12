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
fail() { echo "::error::$*"; adb logcat -d > "$out/logcat.txt" 2>/dev/null || true; adb shell dumpsys activity activities > "$out/activities.txt" 2>/dev/null || true; exit 1; }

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
adb shell input keyevent KEYCODE_HOME
sleep 4

resumed="$(adb shell dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity:' | head -n 3 | tr -d '\r')"
echo "$resumed"
grep -q "$pkg/io.github.namanwtf.valence.HomeActivity\|$pkg/.HomeActivity" <<< "$resumed" || fail "Valence's home activity is not on screen"

# the home screen is drawn (Compose semantics reach the accessibility tree)
adb shell uiautomator dump /sdcard/home.xml > /dev/null 2>&1 && adb pull /sdcard/home.xml "$out/home.xml" > /dev/null 2>&1
grep -q 'content-desc="Valence home"' "$out/home.xml" 2>/dev/null || fail "the home screen was not drawn (no 'Valence home' node)"
adb shell screencap -p /sdcard/home.png && adb pull /sdcard/home.png "$out/home.png" > /dev/null 2>&1 || true

# Cold starts: bring another app to the front (so the system does not restart home by itself), kill Valence, start its home
# activity and read TotalTime. Only launches that report LaunchState COLD count. The budget is for the CI emulator (software
# rendering, no hardware acceleration of the GPU), set in tools/ci/budgets.env; a phone is several times faster.
. "$(dirname "$0")/budgets.env"
# debug builds (no R8, debuggable) are much slower to start: CI passes a looser budget for them
COLD_START_BUDGET_MS="${BUDGET_OVERRIDE_MS:-$COLD_START_BUDGET_MS}"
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
[ "$median" -le "$COLD_START_BUDGET_MS" ] || fail "cold start median $median ms is over the budget of $COLD_START_BUDGET_MS ms"

# Using it: a swipe up opens the drawer, typing finds an app, Back closes the drawer.
dump() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml "$out/$1.xml" > /dev/null 2>&1; }
has() { grep -q "content-desc=\"$2\"" "$out/$1.xml" 2>/dev/null; }
center() { python3 - "$out/$1.xml" "$2" <<'PY'
import re, sys
xml, desc = open(sys.argv[1], encoding="utf-8").read(), sys.argv[2]
for node in re.findall(r"<node [^>]*>", xml):
    if f'content-desc="{desc}"' in node:
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
}
shot() { adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png "$out/$1.png" > /dev/null 2>&1 || true; }
adb shell input keyevent KEYCODE_HOME
sleep 3
size="$(adb shell wm size | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -n 1)"
w="${size% *}"; h="${size#* }"
adb shell input swipe $((w / 2)) $((h * 6 / 10)) $((w / 2)) $((h * 2 / 10)) 250
sleep 2
dump drawer
has drawer "App drawer" || fail "a swipe up did not open the drawer"
shot drawer
xy="$(center drawer 'Search apps')"
[ -n "$xy" ] || fail "the drawer has no search field"
adb shell input tap $xy
sleep 1
adb shell input text sett
sleep 2
dump search
has search "Settings" || fail "searching for 'sett' did not show Settings"
shot search
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
sleep 2
dump closed
if has closed "App drawer"; then fail "Back did not close the drawer"; fi
has closed "Valence home" || fail "the home screen is not back after closing the drawer"
echo "drawer and search ok"

# Fold and unfold: the display is resized across the cover/inner line (600 dp smallest width) and back. The drawer must stay
# open with its search text, in the same process, and the activity must not be created again.
density="$(adb shell wm density | tr -d '\r' | sed -n 's/^Physical density: //p')"
sw=$(( (w < h ? w : h) * 160 / density ))
if [ "$sw" -ge 600 ]; then other="$((400 * density / 160))x$((880 * density / 160))"; else other="$((720 * density / 160))x$((800 * density / 160))"; fi
pid_before="$(adb shell pidof "$pkg" | tr -d '\r')"
xy="$(dump fold0; center fold0 'Open search')"
[ -n "$xy" ] || fail "no search pill on the home screen"
adb shell input tap $xy
sleep 1
adb shell input text sett
sleep 1
adb logcat -c
for step in "$other" reset; do
  adb shell wm size "$step"
  sleep 4
  name="fold-${step//x/-}"
  dump "$name"
  shot "$name"
  has "$name" "App drawer" || fail "the drawer closed when the display changed to $step"
  grep -q 'text="sett"' "$out/$name.xml" || fail "the search text was lost when the display changed to $step"
done
pid_after="$(adb shell pidof "$pkg" | tr -d '\r')"
[ "$pid_before" = "$pid_after" ] || fail "the process changed across fold and unfold ($pid_before -> $pid_after)"
if adb logcat -d | grep -q "home screen created"; then fail "the home activity was created again on fold or unfold"; fi
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
sleep 1
echo "fold and unfold ok (display $w x $h, $sw dp, then $other and back)"

adb logcat -d -b all > "$out/logcat.txt" 2>/dev/null || adb logcat -d > "$out/logcat.txt"
if grep -q -E "ANR in $pkg|Process: $pkg" "$out/logcat.txt"; then fail "Valence crashed or stopped responding (see logcat.txt)"; fi
echo "smoke ok"
