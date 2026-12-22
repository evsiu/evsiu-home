#!/usr/bin/env bash
# Drives evsiu Home with remote keys on an emulated TV and checks what the remote is on after every press (Demo.kt logs it).
#   scripts/emulator-check.sh app-debug.apk OUT_DIR      (needs scripts/demo-server.py on the host's port 4320)
set -uo pipefail
apk="$1"; out="$2"; mkdir -p "$out"; fails=0
say() { echo "$1" | tee -a "$out/summary.txt"; }
focus() { adb logcat -d -s evsiuFocus:I | grep -o '\[.*\]' | tail -1 | tr -d '[]\r'; }
shot() { adb exec-out screencap -p > "$out/$1.png"; }
key() { adb shell input keyevent "$@"; sleep 0.7; }
# is NAME [keys...]: after the keys, the remote is on NAME
is() {
  local want="$1"; shift
  [ $# -gt 0 ] && key "$@"
  local got; for _ in 1 2 3 4 5 6; do got="$(focus)"; [ "$got" = "$want" ] && break; sleep 0.5; done
  if [ "$got" = "$want" ]; then say "ok    ${*:-start} -> $want"; else say "FAIL  ${*:-start} -> wanted '$want', the remote is on '$got'"; fails=$((fails + 1)); shot "fail-$fails"; fi
}
UP=DPAD_UP; DOWN=DPAD_DOWN; LEFT=DPAD_LEFT; RIGHT=DPAD_RIGHT; OK=DPAD_CENTER

adb install -r -g "$apk"
adb shell cmd package set-home-activity com.evsiu.home/.HomeActivity
adb logcat -c
apps='com.evsiu.cinema.tv=evsiu Media;com.google.android.youtube.tv=YouTube;com.zidoo.music=Zidoo Music;com.android.tv.settings=Settings;com.zidoo.zidoofile=File Manager;com.zidoo.poster=Movie Center;com.android.gallery=Photos;com.android.browser=Browser;com.zidoo.update=System Update;com.zidoo.cast=Screen Cast;com.zidoo.remote=Remote Control;com.zidoo.store=App Store;com.android.calendar=Calendar;demo.icon.square=Tidewave;demo.icon.logo=Verdant;demo.icon.layered=Wavelength'
adb shell "am start -W -n com.evsiu.home/.HomeActivity --es demoServer http://10.0.2.2:4320 --es demoApps '$apps'"
sleep 9
is "Ana"; shot 00-whos-watching-on-wake   # the emulator has just booted, which counts as waking up
is "evsiu Media" BACK; sleep 1; shot 01-home
is "YouTube" $RIGHT
is "Zidoo Music" $RIGHT; sleep 1; shot 02-app-focused
is "Settings" $RIGHT
is "App Store" $RIGHT
is "App Store" $RIGHT
is "Photos" $DOWN; sleep 1; shot 03-second-row
is "Movie Center" $LEFT
is "System Update" $DOWN; sleep 1; shot 04-last-row
is "Who's watching" MENU; sleep 1; shot 04b-control-center-over-apps
is "System Update" BACK
is "Verdant" $RIGHT $RIGHT
is "Wavelength" $DOWN; sleep 1; shot 04c-tiles-made-from-phone-icons
is "Wavelength" $DOWN
is "Browser" $UP $UP
is "evsiu Media" $UP
is "Resume" $UP; sleep 1; shot 05-top-shelf
is "More info" $RIGHT
is "More info" $RIGHT; sleep 1; shot 06-top-shelf-next
is "evsiu Media" $DOWN
is "Who's watching" MENU; sleep 1; shot 07-control-center
is "Sleep" $RIGHT
is "Click sounds" $DOWN
is "Settings" $DOWN $DOWN
is "Ask who's watching" $OK; sleep 1; shot 08-settings
is "Screen saver" $DOWN
is "Start after" $OK; sleep 1; shot 09-settings-screen-saver
is "Screen saver" BACK
is "evsiu Media" BACK
is "YouTube" $RIGHT
is "Move" --longpress $OK; sleep 1; shot 10-hold-menu
is "New folder" $DOWN
is "YouTube" BACK
is "Move" --longpress $OK   # on its own: --longpress would hold every key that follows it
is "New folder" $DOWN
is "Folder" $OK; sleep 2; shot 11-folder-made
is "YouTube" $OK; sleep 1; shot 12-folder-open
is "Remove from folder" --longpress $OK; sleep 1; shot 12b-folder-menu
is "YouTube" BACK
is "Folder" BACK
is "Settings" $RIGHT $RIGHT
is "Ask who's watching" $OK
key $DOWN $DOWN $DOWN $DOWN $DOWN $DOWN $DOWN; sleep 1; shot 12c-settings-further-down
is "Settings" BACK
is "Who's watching" MENU
is "Ana" $OK; sleep 1; shot 13-whos-watching
is "Ben" $RIGHT
is "Settings" BACK
# a fast run over the grid: nothing may freeze, and the remote ends where it should
adb shell dumpsys gfxinfo com.evsiu.home reset > /dev/null
adb shell "for i in 1 2 3 4 5 6; do input keyevent DPAD_LEFT DPAD_LEFT DPAD_LEFT DPAD_DOWN DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_UP; done"
is "Settings"
# the app's own work per frame (what the drawing chip does here is software, many times slower than any TV box)
adb shell dumpsys gfxinfo com.evsiu.home framestats | python3 -c '
import sys
t = []
for line in sys.stdin:
    f = line.strip().split(",")
    if len(f) > 14 and f[0].isdigit() and f[0] == "0":
        t.append((int(f[9]) - int(f[5])) / 1e6)   # HandleInputStart .. SyncQueued: input, animation, layout, draw on the main thread
t.sort()
if t: print(f"main thread per frame: {len(t)} frames, half under {t[len(t)//2]:.1f} ms, 95% under {t[int(len(t)*.95)]:.1f} ms, worst {t[-1]:.1f} ms")
else: print("main thread per frame: no numbers")' | tee -a "$out/summary.txt"
adb shell dumpsys gfxinfo com.evsiu.home | grep -E "Total frames|Janky|percentile" | head -7 | tee -a "$out/summary.txt"
# Home pressed while on Home (the emulator keeps its own launcher as the default one, so the press is sent directly)
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n com.evsiu.home/.HomeActivity > /dev/null
is "evsiu Media"
adb logcat -d > "$out/logcat.txt"
crash=$(grep -cE "FATAL EXCEPTION|ANR in com.evsiu" "$out/logcat.txt" || true)
[ "$crash" = 0 ] || { say "FAIL  $crash crash or freeze lines in the log"; grep -A12 "FATAL EXCEPTION" "$out/logcat.txt" | head -40; fails=$((fails + 1)); }
say "$fails failed"
[ "$fails" = 0 ]
