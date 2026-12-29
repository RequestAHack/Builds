#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, and moves the mouse of Panoply of Calatia, whose Sprite follows it.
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
adb shell am start -W -n $PKG/.MainActivity; sleep 4
echo sprite > flash; adb push flash /sdcard/Android/data/$PKG/files/flash
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es online "$ONLINE"; sleep 100; shot online
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
play() { walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; pad START; sleep 4; shot named; pad START; sleep 8; walk 0 34 300; sleep 5; for i in $(seq 14); do if [ $((i%3)) = 1 ]; then pad START 150; else pad A 150; fi; sleep 0.3; done; for i in $(seq 24); do pad A 100; sleep 2; done; }
play; shot talk; for i in $(seq 30); do walk 0 -34 900; sleep 1; done; shot ambush; for i in $(seq 30); do pad A 120; sleep 1.2; done; shot after; for i in $(seq 6); do pad A 120; sleep 1; walk 0 34 200; sleep 1; done; shot field
adb logcat -d | grep -E "has the Sprite|FATAL|AndroidRuntime" | cut -c1-200 | head -5
# sideways, and Drag before anything else moved the pointer
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 6; adb shell input swipe 585 200 586 200 100; sleep 1; shot sideways; adb logcat -d | grep "pad " | tail -1 | cut -c1-600
pad MENU 100; sleep 2; adb shell input swipe 585 450 585 100 400; sleep 2; shot side-menu; find_tap "Touch Mouse"; sleep 2; shot side-page; find_tap "(?<=text=\")Off"; sleep 1; find_tap "(?<=text=\")Drag"; sleep 2; shot side-drag; back
slide() { adb shell input swipe $1 $2 $3 $4 ${5:-600}; sleep 1; }
slide 585 300 685 350; shot right-100-down-50; slide 585 300 485 200; shot left-100-up-100; slide 585 300 600 300 900; shot right-15-slowly; slide 440 200 740 200 120; shot right-300-flicked
slide 585 250 565 250; shot back-20-at-once; slide 585 200 300 500 150; shot far-down-left; slide 585 400 585 100 150; slide 585 400 585 100 150; shot far-up; slide 585 250 685 330; shot back-again
adb logcat -d | grep -E "FATAL|AndroidRuntime: *at" | head
