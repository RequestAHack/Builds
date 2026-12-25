#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, searches for a cheat.
PKG=com.requestahack.questpad; n=0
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
adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb push test.qst /sdcard/Android/data/$PKG/files/quests/Islands_of_Zelda.qst
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4; shot list
find_tap "Islands of Zelda"; sleep 40; shot started
walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; shot named; pad START; sleep 3; shot picked; pad START; sleep 6; walk 0 34 400; sleep 6; shot begin; adb shell input tap 270 200; sleep 2; adb shell input tap 60 20; sleep 2; shot tapped
walk 34 0 500; sleep 1; shot walked
pad CHEATS; sleep 3; cheats; find_tap "Start or Continue"; sleep 1; for i in 1 2; do find_tap "▶"; done; sleep 1; shot search
find_tap "Start or Restart"; sleep 8; shot searching; cheats
find_tap "Not Equal to Before"; sleep 5; echo "PAUSED: changed while the menu was open"; cheats 2
find_tap "Start or Restart"; sleep 8
for i in 1 2 3; do
  back; walk 34 0 500; pad CHEATS; sleep 2; find_tap "Greater Than Before"; sleep 4; cheats
  back; walk -34 0 300; pad CHEATS; sleep 2; find_tap "Less Than Before"; sleep 4; cheats
  back; sleep 1; pad CHEATS; sleep 2; find_tap '(?<=text=")Equal to Before(?=")'; sleep 4; cheats
done
shot found; adb shell input swipe 270 900 270 200 300; sleep 2; shot found2; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
t=re.findall(r'text=\"([^\"]*)\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
for a,b in zip(t,t[1:]):
    v=re.match(r'(\d+) ',b[0])
    if a[0].startswith('Match Address') and v and int(v[1])>300000 and int(v[1])%10000==0 and int(a[2])<1000: print((int(a[1])+int(a[3]))//2,(int(a[2])+int(a[4]))//2)
" > m.txt; cat m.txt
while read x y; do adb shell input tap $x $y </dev/null; sleep 1; find_tap "Create Code" </dev/null; sleep 1; done < m.txt
adb shell input keyevent BACK; sleep 1; adb shell input swipe 270 900 270 100 200; sleep 1; adb shell input swipe 270 900 270 100 200; sleep 2; shot list2
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
for m in re.finditer(r'text=\"Cheat #\d+:[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read()): print((int(m[2])+int(m[4]))//2)
" > m.txt
while read y; do adb shell input tap 487 $y </dev/null; sleep 1; done < m.txt
shot enabled; back; shot frozen1; walk 34 0 900; shot frozen2; walk -34 0 900; shot frozen3
walk 0 34 400; shot frozen-down; pad CHEATS; sleep 2; find_tap "Delete All"; sleep 1; find_tap "OK"; sleep 1; back; walk -34 0 500; shot freed
walk 0 34 700; sleep 1; pad FAST_FORWARD 2000; shot fast; pad MODE; sleep 1; walk 34 0 600; shot analog; walk 34 34 600 & sleep 1; shot analog-held; wait; pad MENU; sleep 2; shot menu; find_tap "On-Screen Overlay"; sleep 2; shot overlay
back; pad MENU; sleep 2; find_tap "Move and Resize"; sleep 2; shot edit; set -- $(at DPAD); adb shell input swipe $1 $2 $(($1+40)) $(($2-60)) 600; sleep 1; for i in 1 2 3; do find_tap "−"; done; shot edited; find_tap Done; sleep 2; shot edit-done; pad MODE; sleep 1; shot dpad-moved
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 6; shot sideways; pad START; sleep 3; shot sideways-start
adb shell settings put system user_rotation 0; sleep 3
if [ -n "$ONLINE" ]; then
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es online "$ONLINE"; sleep 120; shot online
  walk 34 0 300; sleep 1; pad A 300; sleep 1; pad START; sleep 4; pad START; sleep 15; pad A; sleep 5; shot online-a; pad START; sleep 5; pad START; sleep 8; shot online-play; walk 34 0 600; shot online-walk
fi
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 5; adb shell ping -c1 -W2 1.1.1.1 | tail -2
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4; find_tap "Islands of Zelda"; sleep 45; shot offline; pad START; sleep 8; walk 0 34 400; sleep 6; shot offline-play; walk 34 0 500; shot offline-walk
echo LOGS; adb logcat -d | grep -E " (QuestPad|Isolated Web Content|GeckoConsole|AndroidRuntime|Gecko) *:" | cut -c1-230 | grep -vE "Tried to read an invalid|Reading|optimizer" | (head -90; echo ...; tail -90)
