#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, and keeps save states over closing the app and updating it.
PKG=com.requestahack.questpad; n=0
adb() { timeout 90 "$(type -P adb)" "$@" || echo "adb $1 $2: $?" >&2; }
shot() { n=$((n+1)); adb exec-out screencap -p > s.png; python3 - "$n-$1" <<'P'
import sys,base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((560,620)); b=io.BytesIO(); i.save(b,'JPEG',quality=60)
print('SHOT',sys.argv[1],base64.b64encode(b.getvalue()).decode())
P
}
find_tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'text=\"[^\"]*(?:'+sys.argv[1]+r')[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None" "$1"); echo "tap $1: $xy"; [ "$xy" = None ] || adb shell input tap $xy; }
at() { adb logcat -d -s QuestPad:I | grep ' pad ' | tail -1 | grep -oE " $1=[0-9]+,[0-9]+" | cut -d= -f2 | tr , ' '; }
pad() { set -- $(at $1) ${2:-500}; adb shell input swipe $1 $2 $1 $2 $3; }
walk() { set -- $(at DPAD) $1 $2 $3; adb shell input swipe $(($1+$3)) $(($2+$4)) $(($1+$3)) $(($2+$4)) $5; }
back() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'content-desc=\"Return to game\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None"); [ "$xy" = None ] && adb shell input keyevent BACK || adb shell input tap $xy; sleep 1; }
cheats() { adb logcat -d -s QuestPad:I | grep 'cheats: ' | tail -${1:-1}; }

adb shell wm size 540x1170; adb shell wm density 210; adb install -r "$1"; adb logcat -G 16M; adb logcat -c
adb shell pm grant $PKG android.permission.RECORD_AUDIO
adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb push test.qst /sdcard/Android/data/$PKG/files/quests/Islands_of_Zelda.qst
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4
find_tap "Islands of Zelda"; sleep 40
start() { sleep 8; for i in 1 2 3; do walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; pad START; sleep 4; pad START; sleep 6; walk 0 34 400; sleep 6; done; }
start; shot begin
adb logcat -d -s QuestPad:I | grep 'ways ' | tail -2
latest() { f=$(adb shell ls -t '"/sdcard/Movies/Quest Pad"' | head -1 | tr -d '\r'); adb pull "/sdcard/Movies/Quest Pad/$f" "$1" >/dev/null; echo "PULLED $f as $1"; }
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
newgame() { # once and twice are not enough; a controller's keys do it too (newgame keys)
  find_tap '(?<=text=")SELECT'; adb shell input tap $xy; sleep 1; echo "CHECK the arrow must not be there yet:"; find_tap "New game  "; sleep 3; shot no-arrow
  if [ -n "$1" ]; then for k in 109 109 109; do adb shell input keyevent $k; done; sleep 1; shot arrow-keys; adb shell input keyevent 22
  else find_tap '(?<=text=")SELECT'; adb shell "input tap $xy; input tap $xy"; sleep 1; shot arrow; find_tap "New game  "; fi; }
states() { adb logcat -d -s QuestPad:I | grep ' state' | tail -${1:-2} | sed 's/^/CHECK /'; }
again() { adb shell am force-stop $PKG; sleep 2; [ -z "$1" ] || adb install -r "$1"; adb shell am start -W -n $PKG/.MainActivity; sleep 4; find_tap "Islands of Zelda"; sleep 2; find_tap "Continue|Choose from"; sleep ${2:-40}; }
APK=$1
walk -34 0 600; sleep 1; menu "Save State"; shot empty; find_tap "Slot 1"; sleep 5; states; shot saved; walk 34 0 1500; sleep 1; menu "Save State"; find_tap "Slot 2"; sleep 5; shot saved-2
again; shot new-start; menu "Load State"; shot kept; find_tap "Slot 1"; sleep 5; states; shot loaded; walk 34 0 700; sleep 1; shot walks
pad RECORD 80; sleep 2; walk -34 0 900; walk 34 0 900; sleep 4; pad RECORD 80; sleep 4; latest after.mp4; echo "CHECK sound after a load: $(ffmpeg -hide_banner -i after.mp4 -af volumedetect -vn -f null - 2>&1 | grep mean_volume)"
for q in 1 2 3; do menu "Load State"; find_tap "Slot 2"; sleep 5; states 1; walk -34 0 900; sleep 1; shot again-$q; menu "Load State"; find_tap "Slot 1"; sleep 5; states 1; walk 34 0 900; sleep 1; shot once-more-$q; done
again "$APK"; menu "Load State"; find_tap "Slot 2"; sleep 5; states; shot after-update; walk 0 34 700; sleep 1; shot walks-2; menu "Load State"; find_tap "Slot 1"; sleep 5; states; shot loaded-1
sv() { adb logcat -d -s QuestPad:I | grep 'saves of this' | tail -1 | sed 's/^/CHECK /'; }
sv; adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4; find_tap "Islands of Zelda"; sleep 2; shot ask; newgame; sleep 1; shot sure; find_tap "(?:CANCEL|Cancel)(?=\")"; sleep 2; shot cancelled; newgame; sleep 1; find_tap "(?:NEW GAME|New Game)(?=\")"; sleep 40; shot name-page; start; sv; shot second-game
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4; find_tap "Islands of Zelda"; sleep 2; shot ask-2; find_tap "Choose from"; sleep 45; shot press; adb logcat -d | grep -E "questpad:|QuestPad|Gecko.*(rror|OOM|kill)|lowmemory|am_kill|ANR" | grep -v "key " | tail -30 | cut -c1-220; pad START; sleep 3; shot choose; sv
menu "Saved Games"; shot saves-menu; newgame keys; sleep 2; find_tap "(?:NEW GAME|New Game)(?=\")"; sleep 45; shot third; start; sv; shot third-game
menu "Saved Games"; find_tap "Choose a saved"; sleep 2; find_tap "(?:CHOOSE|Choose)(?=\")"; sleep 45; pad START; sleep 3; shot list-of-three; pad START; sleep 10; shot third-chosen
adb shell am force-stop $PKG; adb shell svc wifi disable; adb shell svc data disable; sleep 3; again "" 45; shot offline; menu "Load State"; find_tap "Slot 2"; sleep 5; states; shot offline-loaded; walk 0 -34 700; shot offline-walks
echo LOGS; adb logcat -d | grep -E " (QuestPad|Isolated Web Content|AndroidRuntime) *:" | grep -vE "key |expires|START|boot image|leaving|main entry|Shutting" | cut -c1-230 | tail -70
adb logcat -d | grep -E "state put back|Assertion|Aborted" | cut -c1-200 | tail
for q in 1 2 3 4 5 6; do pad MENU 100; sleep 1; find_tap "$([ $((q%2)) = 0 ] && echo Load State || echo Save State)"; adb shell input keyevent BACK; adb shell input keyevent BACK; sleep 1; done; back; walk -34 0 900; sleep 1; shot closed-early; walk 34 0 900; sleep 1; shot closed-early-2; menu "Save State"; find_tap "Slot 3"; sleep 3; states 2; menu "Load State"; find_tap "Slot 3"; sleep 3; states 2; walk -34 0 600; shot slot-3
adb logcat -d | grep -oE "questpad: (state (load|save) [0-9] took.*ms|state taken.*|state kept.*|state [0-9] at hand.*|state goes in.*)" | sed 's/^/CHECK /' | tail -60
