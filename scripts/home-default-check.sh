#!/usr/bin/env bash
# When does the box show another home screen than evsiu Home? A stand-in for the box's own launcher (the same app under another id)
# is installed next to it on an emulated TV; after each event this prints which home is the default and what is on the screen.
#   scripts/home-default-check.sh evsiu-home.apk stand-in.apk OUT_DIR
set -uo pipefail
apk="$1"; rival="$2"; out="$3"; mkdir -p "$out"; fails=0
ME=com.evsiu.home; RIVAL=com.example.boxhome; APP=com.android.tv.settings
say() { echo "$1" | tee -a "$out/home-default.txt"; }
def() { adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | tr -d '\r'; }
front() { adb shell dumpsys activity activities | grep -m1 -oE 'mResumedActivity.*' | grep -oE '[a-z][A-Za-z0-9_.]*/[A-Za-z0-9_.]*' | head -1; }
# after WHAT: evsiu Home must still be the default; "home" also asks it to be the screen shown
after() {
  sleep "${3:-5}"; local d f; d="$(def)"; f="$(front)"
  if [[ "$d" == $ME/* ]] && { [ "${2:-}" != home ] || [[ "$f" == $ME/* ]]; }; then say "ok    $1: default $d, on screen $f"
  else say "FAIL  $1: default $d, on screen $f"; fails=$((fails + 1)); fi
}
default() { adb shell cmd package set-home-activity $ME/com.evsiu.home.HomeActivity > /dev/null; adb shell cmd role add-role-holder android.app.role.HOME $ME; sleep 2; }
app() { adb shell am start -W -a android.settings.SETTINGS -p $APP > /dev/null; sleep 2; }
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tee -a "$out/home-default.txt"
adb install -r -g "$apk"; adb install -r -g "$rival"
for p in $(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | grep -oE '^ *[a-z][a-z0-9.]*/' | tr -d ' /' | sort -u); do
  case "$p" in $ME|$RIVAL|$APP|com.android.settings) ;; *) adb shell pm disable-user --user 0 "$p" ;; esac
done
default
adb shell input keyevent HOME;                               after "Home pressed" home
app; adb shell am crash $APP;                                after "an app opened from Home crashed" home
app; adb shell input keyevent BACK BACK BACK;                after "an app was closed with Back" home
app; adb shell am crash $ME;                                 after "evsiu Home crashed behind an app"
default; adb shell input keyevent HOME; sleep 3; adb shell am crash $ME; after "evsiu Home crashed on screen" home 8
default; adb shell input keyevent HOME; sleep 3; adb install -r -g "$apk" > /dev/null; after "evsiu Home was updated" "" 8 # (Android shows the last app)
default; adb install -r -g "$rival" > /dev/null;             after "the box's own home was updated"
default; adb shell input keyevent HOME; sleep 2
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -p $RIVAL > /dev/null; sleep 3
app; adb shell am crash $APP;                                after "an app opened from the box's own home crashed" "" 5
adb shell input keyevent HOME;                               after "then Home pressed" home
app; adb shell am crash $APP;                                after "an app opened from evsiu Home crashed after that" home
# a build that crashes at every start goes to Android as before, so the box can always show a home screen
default; adb shell input keyevent HOME; sleep 3
for i in 1 2 3 4; do adb shell am crash $ME; sleep 4; done
d="$(def)"; if [[ "$d" == $ME/* ]]; then say "FAIL  four crashes in a row: still the default, the box could be stuck"; fails=$((fails + 1)); else say "ok    four crashes in a row: Android decides ($d)"; fi
sleep 62 # (those crashes no longer count)
default; sleep 15 # (Android writes the choice to disk some seconds later)
adb reboot; adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done; after "the box was switched off and on" home 25
adb logcat -d | grep -E "evsiuHome|Clearing package preferred" | tail -20 | tee -a "$out/home-default.txt"
say "$fails failed"
[ "$fails" = 0 ]
