#!/bin/bash
# A Boy and His Cursor as its player has it: downloaded, the phone on its side, either of its two versions.
PKG=com.requestahack.questpad; n=0
shot() { n=$((n+1)); adb exec-out screencap -p > s.png; python3 - "$n-$1" <<'P'
import sys,base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((700,700)); b=io.BytesIO(); i.save(b,'JPEG',quality=65)
print('SHOT',sys.argv[1],base64.b64encode(b.getvalue()).decode())
P
}
try_tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'(?:text|content-desc)=\"[^\"]*(?:'+sys.argv[1]+r')[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None" "$1"); [ "$xy" = None ] || [ -z "$xy" ] || adb shell input tap $xy; }
find_tap() { for t in 1 2 3 4; do try_tap "$1"; [ "$xy" = None ] || [ -z "$xy" ] || [ "$xy" = "0 0" ] || break; sleep 1; done; echo "tap $1: $xy"; }
sees() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -q "$2" && echo "CHECK ok: $1" || echo "CHECK WRONG: $1"; }
# A quest is played so that the engine is kept, others are downloaded, and one of those starts with no internet.
DIR=/sdcard/Android/data/$PKG/files; tab() { find_tap "(?<=\")$1(?=\")"; }
at() { adb logcat -d -s QuestPad:I | grep ' pad ' | tail -1 | grep -oE " $1=[0-9]+,[0-9]+" | cut -d= -f2 | tr , ' '; }
pad() { set -- $(at $1) ${2:-500}; adb shell input swipe $1 $2 $1 $2 $3; }
walk() { set -- $(at DPAD) $1 $2 $3; adb shell input swipe $(($1+$3)) $(($2+$4)) $(($1+$3)) $(($2+$4)) $5; }
seek() { adb shell input tap 270 80; sleep 2; adb shell input text "$1"; sleep 2; adb shell input keyevent 66; sleep 1; find_tap "$2"; sleep 4; }
fresh() { adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4; find_tap "Browse quests online"; sleep 12; }
back() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'content-desc=\"Return to game\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None"); [ "$xy" = None ] && adb shell input keyevent BACK || adb shell input tap $xy; sleep 1; }
menu() { pad MENU 100; sleep 3; find_tap "$1"; sleep 2; }
# on its side the picture is 720 by 540, in the middle of 1170; the room's 256 by 176 begins at (32, 64) of 320 by 240
spot() { echo $((225+($1+32)*720/320)) $((($2+64)*540/240)); }
adb shell wm size 540x1170; adb shell wm density 210; adb install -r "$1"; adb logcat -G 16M; adb logcat -c
fresh; sleep 65; fresh; seek "cursor" "A Boy and His Cursor"; find_tap "Download for offline play"; sleep 50; shot downloaded
for v in Updated 2Weeks; do
  [ $v = Updated ] || { fresh; seek "cursor" "A Boy and His Cursor"; }
  find_tap "Play A Boy.*$v"; sleep 5; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 85; shot $v-sideways
  walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; pad START; sleep 4; pad START; sleep 8; for i in 1 2 3 4; do pad A 150; sleep 2; pad START 150; sleep 2; done; shot $v-begun
  sleep 30; menu "Touch: Inv"; find_tap "(?<=text=\")Off"; sleep 1; find_tap "Touch and Click"; sleep 2; shot $v-set; back; sleep 2; shot $v-back
  sleep 130; shot $v-talked
  adb shell input tap $(spot 88 104); sleep 2; shot $v-clicked; adb shell input tap $(spot 88 94); sleep 2; shot $v-clicked-higher
  for i in 1 2 3; do walk 34 0 1500; sleep 2; done; sleep 2; shot $v-walked
  adb shell settings put system user_rotation 0; sleep 2
done
adb logcat -d | grep -E "from the download|clicks don't stop|engine's settings|FATAL|AndroidRuntime: *at|JavaScript Error" | cut -c1-250 | head -20
