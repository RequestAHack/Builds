#!/bin/bash
# A Boy and His Cursor on the running emulator, played by touch: a click breaks the block, so that Link can walk to the diamond.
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
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
adb shell wm size 540x1170; adb shell wm density 210; adb install -r "$1"; adb logcat -G 16M; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity; sleep 4; adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity --es online quests/purezc/416; sleep 110; shot online
# a place in the room, 256 by 176, on the game's picture, 320 by 240
spot() { set -- $1 $2 $(adb logcat -d | grep -oE "questpad: canvas [0-9.]+ [0-9.]+ [0-9.]+ [0-9.]+" | tail -1 | cut -d' ' -f3-); python3 -c "
import sys
x,y,l,t,w,h=map(float,sys.argv[1:]); print(int(l+(x+32)/320*w),int(t+(y+64)/240*h))" $1 $2 $3 $4 $5 $6; }
adb logcat -d | grep "questpad: canvas" | tail -1 | cut -c1-200
walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; pad START; sleep 4; pad START; sleep 8; for i in 1 2 3 4; do pad A 150; sleep 2; pad START 150; sleep 2; done; shot begun
sleep 160; shot talked; adb shell input tap $(spot 88 104); sleep 2; shot off-nothing
menu "Touch: Inv"; find_tap "(?<=text=\")Off"; sleep 1; shot ways; find_tap "Touch and Click"; sleep 2; shot page; back; sleep 1
adb shell input tap $(spot 88 104); sleep 2; shot clicked-the-block
menu "Touch: Inv"; find_tap "(?<=text=\")Touch and Click"; sleep 1; find_tap "(?<=text=\")Drag"; sleep 2; back; sleep 1
A=$(spot 200 60); set -- $A; adb shell input swipe $1 $2 $1 $(($2-11)) 400; sleep 1; shot dragged-up; adb shell input tap $A; sleep 2; shot tapped
for i in 1 2 3 4; do walk 34 0 1500; sleep 2; done; sleep 2; shot walked
adb logcat -d -s QuestPad:I | grep -iE "button|mouse" | tail -5
adb logcat -d | grep -E "clicks don't stop|FATAL|AndroidRuntime: *at|JavaScript Error" | cut -c1-250 | head
