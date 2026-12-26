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
last_dump=""
fail() { echo "::error::$*"
  if [ -n "${last_dump:-}" ] && [ -f "$last_dump" ]; then echo "on screen ($last_dump):"; grep -o 'content-desc="[^"]*"\|text="[^"]*"' "$last_dump" | grep -v '=""' | head -40; fi
  echo "Valence's log:"; adb logcat -d -s Valence:* ValenceUi:* AndroidRuntime:E 2>/dev/null | tail -40
  adb logcat -d -b all > "$out/logcat-at-failure.txt" 2>/dev/null || true
  adb shell dumpsys activity activities > "$out/activities.txt" 2>/dev/null || true
  exit 1
}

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
  resumed="$(grep 'topResumedActivity' <<< "$acts" | head -n 1)"
  [ -n "$resumed" ] || resumed="$(grep -E 'ResumedActivity:' <<< "$acts" | head -n 1)"
  grep -qF "$pkg/io.github.namanwtf.valence.HomeActivity" <<< "$resumed" || grep -qF "$pkg/.HomeActivity" <<< "$resumed" && break
  echo "::warning::something else is on screen (try $try): $resumed"
  [ "$try" -lt 4 ] && { adb shell input keyevent KEYCODE_BACK; sleep 1; }
done
echo "$resumed"
grep -qF "$pkg/io.github.namanwtf.valence.HomeActivity" <<< "$resumed" || grep -qF "$pkg/.HomeActivity" <<< "$resumed" \
  || fail "Valence's home activity is not on screen"

# the home screen is drawn (Compose semantics reach the accessibility tree). A cold start of a debug build on a busy CI
# emulator can take several seconds to its first frame, so the screen is read again a few times before this fails.
# (the first time, the compatibility report covers it as a dialog: that counts as drawn, and it is dismissed further down)
drawn=0
for _ in 1 2 3 4 5 6 7 8; do
  # a fresh dump each time: a file left from an earlier run must never count
  adb shell rm -f /sdcard/home.xml > /dev/null 2>&1; rm -f "$out/home.xml"
  adb shell uiautomator dump /sdcard/home.xml 2>&1 | grep -q "dumped to" && adb pull /sdcard/home.xml "$out/home.xml" > /dev/null 2>&1
  grep -q 'content-desc="Valence home"\|text="Got it"' "$out/home.xml" 2>/dev/null && { drawn=1; break; }
  sleep 2
done
if [ "$drawn" = 0 ]; then
  echo "on screen instead:"; grep -o 'text="[^"]*"\|content-desc="[^"]*"' "$out/home.xml" 2>/dev/null | grep -v '=""' | head -n 20 || true
  fail "the home screen was not drawn (no 'Valence home' node)"
fi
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

# Using it: a swipe up opens the drawer, typing finds an app, Back closes the drawer.
# A dump right after a change can fail while the screen is still moving: never reuse an old file, try again a few times.
dump() {
  rm -f "$out/$1.xml"
  for _ in 1 2 3 4; do
    adb shell rm -f /sdcard/ui.xml
    if adb shell uiautomator dump /sdcard/ui.xml 2>&1 | grep -q "dumped to" && adb pull /sdcard/ui.xml "$out/$1.xml" > /dev/null 2>&1; then
      last_dump="$out/$1.xml"
      return 0
    fi
    sleep 2
  done
  fail "could not read the screen ($1)"
}
has() { grep -q "content-desc=\"$2\"" "$out/$1.xml" 2>/dev/null; }
# Another app's crash dialog ("Quickstep keeps stopping": the API 34 emulator's gesture service can crash when the display is
# resized) is closed and noted, and the screen read again. A crash of Valence is never dismissed: the log check below fails it.
dump_past_crashes() {
  dump "$1"
  for _ in 1 2; do
    grep -q 'keeps stopping\|isn.t responding' "$out/$1.xml" || return 0
    if grep -q 'text="Valence[^"]*keeps stopping\|text="Valence[^"]*isn.t responding' "$out/$1.xml"; then fail "Valence crashed ($1)"; fi
    echo "::warning::another app's crash dialog was on screen ($1): $(grep -o 'text="[^"]*\(keeps stopping\|responding\)"' "$out/$1.xml" | head -n 1)"
    xy="$(center "$1" 'Close app')"; [ -n "$xy" ] || xy="$(center "$1" 'Close')"
    if [ -n "$xy" ]; then adb shell input tap $xy; else adb shell input keyevent KEYCODE_BACK; fi
    sleep 2
    dump "$1"
  done
}
center() { python3 - "$out/$1.xml" "$2" <<'PY'
import re, sys
xml, desc = open(sys.argv[1], encoding="utf-8").read(), sys.argv[2]
for node in re.findall(r"<node [^>]*>", xml):
    if f'content-desc="{desc}"' in node or f' text="{desc}"' in node:
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
}
shot() { adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png "$out/$1.png" > /dev/null 2>&1 || true; }
adb shell input keyevent KEYCODE_HOME
# the last cold start can leave a second home activity behind, which Home replaces: swipe only once the home screen is drawn
for _ in 1 2 3 4 5; do
  sleep 2
  dump ready
  # the first-run compatibility report, a dialog over the home screen, counts as drawn too
  { has ready "Valence home" || grep -q 'text="Got it"' "$out/ready.xml"; } && break
done
{ has ready "Valence home" || grep -q 'text="Got it"' "$out/ready.xml"; } || fail "the home screen was not drawn after Home"
sleep 1
size="$(adb shell wm size | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -n 1)"
w="${size% *}"; h="${size#* }"
# The first time Valence is home it shows what works on this phone, as a dialog, until "Got it" is tapped. It can come a
# moment after the home screen (it waits for the window's insets), so look a few times; if an earlier screen showed it, it
# must be found and dismissed here.
expect_report=0
grep -q 'text="Got it"' "$out/home.xml" "$out/ready.xml" 2>/dev/null && expect_report=1
report=absent
for try in 1 2 3 4 5 6; do
  dump firstrun
  if grep -q 'text="Got it"' "$out/firstrun.xml"; then
    [ "$report" = shown ] || shot compat
    report=shown
    xy="$(center firstrun 'Got it')"
    [ -n "$xy" ] || fail "the compatibility report is on screen but its 'Got it' button could not be found"
    adb shell input tap $xy
    sleep 2
  elif [ "$report" = shown ]; then
    report=dismissed
    break
  elif [ "$expect_report" = 0 ] && [ "$try" -ge 2 ]; then
    break
  else
    sleep 2
  fi
done
case "$report" in
  dismissed) echo "compatibility report shown and dismissed" ;;
  shown) fail "the compatibility report did not go away when 'Got it' was tapped" ;;
  absent) [ "$expect_report" = 0 ] || fail "the compatibility report was on screen earlier but could not be found to dismiss" ;;
esac
# Re-capture the home screen now the first-run report is gone (home.png above was taken while the report was still over the
# home): press Home to settle on the first page, let it draw, then shoot. This is what home.png is meant to show.
adb shell input keyevent KEYCODE_HOME
sleep 2
for _ in 1 2 3 4; do
  dump home
  has home "Valence home" && break
  sleep 2
done
has home "Valence home" || fail "the home screen was not drawn after the first-run report was dismissed"
shot home
# The Now page, left of the first page: a swipe right shows it (its header greets by the time of day), a swipe left goes back.
adb shell input swipe $((w * 2 / 10)) $((h / 2)) $((w * 9 / 10)) $((h / 2)) 300
sleep 2
for n in 1 2 3; do
  dump_past_crashes now
  has now "Now" && grep -q 'text="Good [a-z]*' "$out/now.xml" && break
  [ "$n" = 3 ] || sleep 2
done
has now "Now" || fail "a swipe right did not show the Now page"
grep -q 'text="Good [a-z]*' "$out/now.xml" || fail "the Now page shows no header"
shot now
adb shell input swipe $((w * 8 / 10)) $((h / 2)) $((w / 10)) $((h / 2)) 300
sleep 2
echo "now page shown"
adb shell input swipe $((w / 2)) $((h * 7 / 10)) $((w / 2)) $((h * 2 / 10)) 250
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
  dump_past_crashes "$name"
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

# Edit mode: an icon is held, then carried. An app carried out of the drawer lands on the home screen; that icon carried
# to the top is then removed from it. Nothing here depends on what the emulator image put in the dock (a large-screen image
# can have no phone or messages app, so no dock). The finger is moved in steps, as a person would, after the long press.
carry() { # x1 y1 x2 y2
  adb shell input motionevent DOWN "$1" "$2"
  sleep 1.2
  for f in 1 2 3 4 5 6; do
    adb shell input motionevent MOVE $(( $1 + ($3 - $1) * f / 6 )) $(( $2 + ($4 - $2) * f / 6 ))
    sleep 0.15
  done
  sleep 0.8
  adb shell input motionevent UP "$3" "$4"
  sleep 2
}
adb shell input keyevent KEYCODE_HOME
sleep 2
# where to let go: the middle of the first page, a little below it, read from the screen (a wide screen shows two pages,
# with the hinge gap between them; a landscape page is short, under the date). Home may still be settling: a few tries.
page_point() {
python3 - "$out/edit0.xml" <<'PY'
import re, sys
xml = open(sys.argv[1], encoding="utf-8").read()
for node in re.findall(r"<node [^>]*>", xml):
    if 'content-desc="Home screen page 1"' in node:
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((x1 + x2) // 2, y1 + (y2 - y1) * 3 // 5)
        break
PY
}
px=""; py=""
for n in 1 2 3 4 5; do
  dump_past_crashes edit0
  read -r px py <<< "$(page_point)"
  [ -n "${py:-}" ] || [ "$n" = 5 ] && break
  sleep 2
done
before="$(grep -o 'content-desc="Settings"' "$out/edit0.xml" | wc -l)"
if [ -z "${py:-}" ]; then
  echo "nodes on screen (edit0):"
  grep -o '<node [^>]*>' "$out/edit0.xml" | sed -n 's/.*text="\([^"]*\)".*class="\([^"]*\)".*content-desc="\([^"]*\)".*bounds="\([^"]*\)".*/\2 "\1" "\3" \4/p' | grep -v '"" ""' | head -n 60
  fail "the home screen shows no page (no 'Home screen page 1' node): the pages have no room"
fi
xy="$(center edit0 'Open search')"
[ -n "$xy" ] || fail "no search pill on the home screen"
adb shell input tap $xy
sleep 1
adb shell input text sett
sleep 2
dump_past_crashes edit1
xy="$(center edit1 'Settings')"
[ -n "$xy" ] || fail "searching for 'sett' did not show Settings"
adb logcat -c
carry ${xy% *} ${xy#* } "$px" "$py"
dump_past_crashes edit2
shot edit-added
adb logcat -d -s ValenceUi | grep -q "drop NewApp on OnCell" || fail "carrying Settings out of the drawer to $px,$py did not drop it on the home screen"
if has edit2 "App drawer"; then fail "the drawer stayed open after an app was carried out of it"; fi
added="$(grep -o 'content-desc="Settings"' "$out/edit2.xml" | wc -l)"
[ "$added" -gt "$before" ] || fail "Settings is not on the home screen after it was carried there ($before -> $added)"
echo "carried Settings out of the drawer"

xy="$(center edit2 'Settings')"
[ -n "$xy" ] || fail "the Settings icon just added is not on the home screen"
adb logcat -c
carry ${xy% *} ${xy#* } $((w / 2)) $((h * 6 / 100))
dump_past_crashes edit3
shot edit-removed
adb logcat -d -s ValenceUi | grep -q "drop Item on Remove" || fail "carrying Settings to the top did not drop it on Remove"
after="$(grep -o 'content-desc="Settings"' "$out/edit3.xml" | wc -l)"
[ "$after" -lt "$added" ] || fail "Settings is still on the home screen after it was carried to Remove ($added -> $after)"
echo "carried Settings off the home screen"

# Dark mode: switch the system to its dark theme and capture the home and the Now page, so app icons and the Discover surface
# can be checked there too. Non-fatal — this is for the screenshot record, not an assertion — and the theme is put back after.
size="$(adb shell wm size | tr -d '\r' | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -n 1)"
w="${size% *}"; h="${size#* }"
if adb shell cmd uimode night yes > /dev/null 2>&1; then
  sleep 3
  adb shell input keyevent KEYCODE_HOME; sleep 3
  shot home_dark
  adb shell input swipe $((w * 2 / 10)) $((h / 2)) $((w * 9 / 10)) $((h / 2)) 300; sleep 2
  shot now_dark
  adb shell input swipe $((w * 8 / 10)) $((h / 2)) $((w / 10)) $((h / 2)) 300; sleep 1
  adb shell cmd uimode night no > /dev/null 2>&1 || true
  sleep 2
  echo "dark-mode screenshots captured"
fi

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
