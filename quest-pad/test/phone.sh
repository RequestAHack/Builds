#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, searches for a cheat.
PKG=com.requestahack.questpad; n=0
shot() { n=$((n+1)); adb exec-out screencap -p > s.png; python3 - "$n-$1" <<'P'
import sys,base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((640,760)); b=io.BytesIO(); i.save(b,'JPEG',quality=60)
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
cheats() { adb logcat -d -s QuestPad:I | grep 'cheats: ' | tail -${1:-1}; }
adb install -r "$1"; adb logcat -G 16M; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb push test.qst /sdcard/Android/data/$PKG/files/quests/Islands_of_Zelda.qst
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4; shot list
find_tap "Islands of Zelda"; sleep 45; shot loading; sleep 60; shot started
for i in 1 2; do pad START; sleep 3; shot start$i; done
pad A; sleep 1; pad A; sleep 1; pad START; sleep 4; shot named
pad START; sleep 8; shot begin; walk 100 0 700; sleep 1; shot walked
pad CHEATS; sleep 3; shot cheats; cheats
find_tap "Start or Continue"; sleep 2; shot search; find_tap "Start New Search|Start or Restart|Restart Cheat|Start Search"; sleep 12; shot searching; cheats
adb logcat -d | tail -40 | cut -c1-200; find_tap "Not Equal to Before"; sleep 10; echo "PAUSED: changed while the menu was open"; cheats
find_tap "Equal to Before"; sleep 8; cheats
adb shell input keyevent BACK; sleep 1; find_tap "Memory Editor"; sleep 3; shot editor
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 3; shot back
walk 0 100 700; sleep 1; pad FAST_FORWARD 2000; shot fast; pad MENU; sleep 2; shot menu; find_tap "On-Screen Overlay"; sleep 2; shot overlay
find_tap "Edit On-Screen"; sleep 2; shot edit; find_tap Done; sleep 1
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 6; shot sideways; pad START; sleep 3; shot sideways-start
adb shell settings put system user_rotation 0; sleep 3
if false && [ -n "$ONLINE" ]; then
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es online "$ONLINE"; sleep 120; shot online
  pad START; sleep 5; pad A; sleep 1; pad A; sleep 1; pad START; sleep 4; pad START; sleep 12; shot online-play
fi
echo LOGS; adb logcat -d | grep -E " (QuestPad|Isolated Web Content|GeckoConsole|AndroidRuntime|Gecko) *:" | cut -c1-230 | (head -150; echo ...; tail -60)
