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
# everything opened so far, one per line; `seen` lines of it were looked at already (clearing the log right after a line leaves that line in it)
seen=0
opened() { adb logcat -d -s evsiuOpen:I | grep -o '\[.*\]' | tr -d '[]\r'; }
fresh() { opened | tail -n +$((seen + 1)) | tr '\n' ' ' | sed 's/ $//'; }
# opens WHAT WANT: everything opened since the last look (nothing = "")
opens() {
  local got; for _ in 1 2 3 4 5 6; do got="$(fresh)"; [ "$got" = "$2" ] && break; sleep 0.5; done
  if [ "$got" = "$2" ]; then say "ok    $1 opens '${2:-nothing}'"; else say "FAIL  $1: wanted '$2', it opened '$got'"; fails=$((fails + 1)); shot "fail-$fails"; fi
  seen=$(opened | wc -l)
}
UP=DPAD_UP; DOWN=DPAD_DOWN; LEFT=DPAD_LEFT; RIGHT=DPAD_RIGHT; OK=DPAD_CENTER

adb install -r -g "$apk"
adb shell cmd package set-home-activity com.evsiu.home/.HomeActivity
adb logcat -c
# the apps of the real box by name (its pictures are not here: most get their letter or our own picture), and three phone icons
apps='com.evsiu.cinema.tv=evsiu Media;de.szalkowski.activitylauncher=Activity Launcher;com.zidoo.usb.install=ApkInstaller;com.apple.android.music=Apple Music;com.zidoo.clear=ClearManager;com.android.chrome=Chrome;com.eversolo.eversolocd=CD;com.zidoo.control.center=Control Center;com.android.vending=Google Play Store;com.zidoo.poster=Home Theater 5.0;com.zidoo.imageplayer=ImagePlayer;com.zidoo.key.installation=Installation;com.zidoo.fileexplorer=Media Center;com.zidoo.audioplayer=Music Player 8.0;com.zidoo.custom.power=Power;com.zidoo.rs232.control=RS-232;com.spotify.tv.android=Spotify;com.zidoo.setupwizard=SetUpWizard;com.zidoo.shortcut.key=ShortCut keys;com.android.quick.settings=Settings;com.aspiro.tidal=TIDAL;com.zidoo.ota.update=Update;com.zidoo.cnc=ZIUICancer;com.zidoo.launcher=Zidoo Home;demo.icon.square=Tidewave;demo.icon.logo=Verdant;demo.icon.layered=Wavelength'
start() { adb shell "am start -W -n com.evsiu.home/.HomeActivity --es demoServer http://10.0.2.2:4320 --es demoApps '$apps'"; }
start
sleep 9
is "Ana"; shot 00-whos-watching-on-wake   # the emulator has just booted, which counts as waking up
is "evsiu Media" BACK; sleep 2; shot 01-home
is "Apple Music" $RIGHT; sleep 1; shot 02-app-focused
# the capsule with the time, for a remote without a Menu key: Up from an app, OK opens the Control Center, Back returns to it
is "Control Center" $UP; sleep 1; shot 02c-capsule
is "Control Center" $LEFT $UP $RIGHT
is "Apple Music" $DOWN
is "Control Center" $UP
is "Who's watching" $OK
is "Click sounds" $RIGHT
is "Control Center" BACK
is "Apple Music" BACK
is "Spotify" $RIGHT
is "Home Theater 5.0" $RIGHT; sleep 1; shot 02b-our-own-tile-focused
is "Settings" $RIGHT
is "Zidoo Home" $RIGHT
is "Zidoo Home" $RIGHT
is "Media Center" $DOWN; sleep 1; shot 03-second-row
is "ImagePlayer" $LEFT
is "Wavelength" $DOWN; sleep 1; shot 04-third-row
is "Who's watching" MENU; sleep 1; shot 04b-control-center-over-apps
is "Wavelength" BACK
is "Verdant" $LEFT
is "Verdant" $DOWN
is "Home Theater 5.0" $UP $UP
is "evsiu Media" $LEFT $LEFT $LEFT
is "Resume" $UP; sleep 1; shot 05-top-shelf
# OK opens the title on the screen: it does not change by itself while the remote is on Play (the row does, every 9 s), and an OK straight
# after an arrow opens the title that arrow brought
seen=$(opened | wc -l); key $OK; first="$(fresh)"; n="${first##*/t}"; seen=$(opened | wc -l)
case "$first" in evsiu://play/t[0-3]) say "ok    Play opens '$first'";; *) say "FAIL  Play opened '$first'"; fails=$((fails + 1)); n=0;; esac
sleep 22; key $OK; opens "Play 22 s later" "$first"
adb shell input keyevent $LEFT $OK; opens "Left with OK right behind it" "evsiu://play/t$(( (n + 3) % 4 ))"
key $RIGHT; key $RIGHT; key $LEFT; sleep 1.5; key $OK; opens "Play, back on the first title" "$first"
# an app that closes leaves presses behind (the release of its Back, one more OK): they are not for Home
adb shell am start -W -a android.settings.SETTINGS > /dev/null; sleep 4
adb shell input keyevent BACK $OK; sleep 2; opens "OK as another app closes" ""
adb shell am force-stop com.android.tv.settings; sleep 1
is "More info" $RIGHT
is "More info" $RIGHT; sleep 1; shot 06-top-shelf-next
is "Control Center" $UP; sleep 1; shot 06b-capsule-over-the-shelf
is "Resume" $DOWN
is "evsiu Media" $DOWN
is "Who's watching" MENU; sleep 1; shot 07-control-center
is "Click sounds" $RIGHT
is "Zidoo Home" $RIGHT
is "Settings" $RIGHT
is "General" $OK; sleep 1; shot 08-settings
is "App size" $OK; sleep 1; shot 09-settings-general
is "App size" $OK
is "General" BACK
is "evsiu Media" BACK; sleep 1; shot 09b-large-tiles
is "Settings" $RIGHT $RIGHT $RIGHT $RIGHT
is "General" $OK
is "App size" $OK
is "App size" $OK
is "Settings" BACK BACK
is "Home Theater 5.0" $LEFT
is "Move" --longpress $OK; sleep 1; shot 10-hold-menu
is "New folder" $DOWN
is "Folder" $OK; sleep 2; shot 11-folder-made
is "Home Theater 5.0" $OK; sleep 1; shot 12-folder-open
is "Remove from folder" --longpress $OK; sleep 1; shot 12b-folder-menu
is "Home Theater 5.0" BACK
is "Folder" BACK
is "Move" --longpress $OK
is "Rename folder" $DOWN
is "Movies and TV" $OK; sleep 1; shot 12c-rename-folder
is "Music" $DOWN
is "Music" $OK
is "Settings" $RIGHT
is "General" $OK
is "Video and Audio" $DOWN $DOWN $DOWN $DOWN
is "Dolby Vision" $OK; sleep 1; shot 12d-settings-video-audio
is "Video and Audio" BACK
is "Settings" BACK
is "Box tools" $DOWN $LEFT $LEFT $LEFT $LEFT
is "Control Center" $OK; sleep 1; shot 12e-box-tools-open
is "Box tools" BACK
is "Settings" $UP $RIGHT $RIGHT $RIGHT $RIGHT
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
# the title's preview plays behind the shelf, the apps slide away, and the first press brings them back
check() { curl -fs "http://127.0.0.1:4320/check/$1"; }
check "set?previews=1" > /dev/null
is "Apple Music" $RIGHT
is "evsiu Media" $LEFT; sleep 14; shot 14-preview-playing
key $RIGHT; key $RIGHT
# the report goes out in batches, up to 30 s after the preview stopped
for i in $(seq 1 20); do check diag | grep -q 'home-trailer' && break; sleep 2; done
if check diag | grep -q 'home-trailer' && ! check diag | grep 'home-trailer' | grep -q '"error"'; then say "ok    preview played: $(check diag | grep -o '"firstFrameMs":[0-9-]*' | tail -1)"
else say "FAIL  preview: $(check diag | grep 'home-trailer' | tail -1 | cut -c1-900)"; fails=$((fails + 1)); fi
# a start while the server is away shows last time's shelf; signed out says so on evsiu Media's own colours
check "set?previews=0&signedout=1" > /dev/null
adb shell am force-stop com.evsiu.home; start; sleep 7; key BACK; shot 15-signed-out
check "set?signedout=0" > /dev/null
adb logcat -d > "$out/logcat.txt"
crash=$(grep -cE "FATAL EXCEPTION|ANR in com.evsiu" "$out/logcat.txt" || true)
[ "$crash" = 0 ] || { say "FAIL  $crash crash or freeze lines in the log"; grep -A12 "FATAL EXCEPTION" "$out/logcat.txt" | head -40; fails=$((fails + 1)); }
say "$fails failed"
[ "$fails" = 0 ]
