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
# The pointer search: steps 1 and 2 across a new start, and the cheat it makes. Where the value is, a known pointer cheat says.
adb root; sleep 12; adb wait-for-device; adb shell true; sleep 2; D=/data/data/$PKG/files/cheats; O=$(adb shell stat -c %u /data/data/$PKG/files | tr -d '\r'); adb shell mkdir -p $D
adb push test/pointer.cht $D/Islands_of_Zelda.qst.cht 2>/dev/null || adb push "$(dirname "$0")/pointer.cht" $D/Islands_of_Zelda.qst.cht; adb shell chown -R $O:$O $D; adb shell restorecon -R $D
where() { pad CHEATS 100; sleep 3; for i in 1 2 3; do adb shell input swipe 200 1000 200 300 200; done; sleep 1; find_tap "Bombs stay"; sleep 3; for i in 1 2; do adb shell input swipe 200 900 200 500 300; done; sleep 2; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; A=$(adb shell cat /sdcard/u.xml | grep -oE 'Browse Address: [0-9A-F]{8}' | head -1 | cut -d' ' -f3); echo "CHECK value at $A"; shot details; adb shell input keyevent BACK; sleep 1; for i in 1 2 3; do adb shell input swipe 200 300 200 1000 200; done; sleep 1; find_tap "Pointer Search"; sleep 2; find_tap "Memory Address"; sleep 1; adb shell input keyevent 123; for i in 1 2 3 4 5 6 7 8 9; do adb shell input keyevent 67; done; adb shell input text $A; sleep 1; shot typed; find_tap "(?<=text=\")(?:OK|Ok)(?=\")"; sleep 2; }
again "" 45; pad CHEATS 100; sleep 2; find_tap "Reload Game"; back
where; shot page; find_tap "Step 1"; sleep 8; shot remembered; find_tap "Step 2"; sleep 3; shot same
again "" 45; where; shot page-2; find_tap "Step 2"; sleep 10; shot found; find_tap "Pointer #0"; sleep 1; shot pick; find_tap "Create Pointer Cheat"; sleep 1
again "" 45; where; find_tap "Check Again"; sleep 1; find_tap "(?<=text=\")(?:OK|Ok)(?=\")"; sleep 4; shot checked; adb shell input keyevent BACK; sleep 1; for i in 1 2 3; do adb shell input swipe 200 1000 200 300 200; done; sleep 1; shot list; find_tap "Cheat #1"; sleep 2; for i in 1 2; do adb shell input swipe 200 900 200 500 300; done; sleep 1; shot made
adb logcat -d | grep -E "FATAL|AndroidRuntime|engine:" | head
# Select and Up in the inventory, both ways round, then Save and Quit
back; for q in 1 2; do again "" 45; pad START 100; sleep 4; walk 0 34 400; sleep 5; pad START 100; sleep 3; shot inventory; M=$(at MAP); U=$(at DPAD); set -- $U; U="$1 $(($2-34))"
if [ $q = 1 ]; then adb shell "input swipe $M $M 1500 & sleep 0.5; input swipe $U $U 600; wait"; else adb shell "input keyevent 0"; adb shell "input swipe $U $U 1500 & sleep 0.5; input swipe $M $M 600; wait"; fi; sleep 3; shot over-$q; done
adb logcat -d | grep -E "Select and Up" | cut -c1-160
