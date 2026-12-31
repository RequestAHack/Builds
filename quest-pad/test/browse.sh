#!/bin/bash
# The online quest list on the running emulator: opens it, looks at a quest, searches, plays one, comes back.
PKG=com.requestahack.questpad; n=0
shot() { n=$((n+1)); adb exec-out screencap -p > s.png; python3 - "$n-$1" <<'P'
import sys,base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((620,620)); b=io.BytesIO(); i.save(b,'JPEG',quality=65)
print('SHOT',sys.argv[1],base64.b64encode(b.getvalue()).decode())
P
}
find_tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'(?:text|content-desc)=\"[^\"]*(?:'+sys.argv[1]+r')[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None" "$1"); echo "tap $1: $xy"; [ "$xy" = None ] || adb shell input tap $xy; }
sees() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -q "$2" && echo "CHECK ok: $1" || echo "CHECK WRONG: $1"; }
adb shell wm size 540x1170; adb shell wm density 210; adb install -r "$1"; adb logcat -G 16M; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity; sleep 4; find_tap "Browse quests online"; sleep 15; shot list; sees "the list" "Rite of the Storm"; echo WHY; adb logcat -d | grep -E "questpad|Fatal|DEBUG|lowmemory|am_kill|WebViewFactory|ActivityManager|libc  " | grep -vE "GC|QuestPad" | cut -c1-210 | tail -45; adb logcat -b events -d | grep -E "questpad" | cut -c1-200 | tail -20
adb shell input swipe 270 1000 270 300 300; sleep 3; shot further; adb shell input swipe 270 300 270 1100 200; adb shell input swipe 270 300 270 1100 200; sleep 2
find_tap "Rite of the Storm"; sleep 5; shot one; sees "a quest" "PureZC"; adb shell input swipe 270 900 270 200 300; sleep 2; shot one-further
adb shell input keyevent BACK; sleep 2; sees "back to the list" "Go Gollab"; find_tap "Search quests or authors"; sleep 1; adb shell input text "islands%sof%szelda"; sleep 2; shot search; adb shell input keyevent 66; sleep 1; sees "the search" "1 quest"
find_tap "The Islands of Zelda"; sleep 3; find_tap '(?<=")Play(?=")'; sleep 75; shot playing; adb logcat -d | grep -oE "questpad: saves of [^,]*" | tail -1
adb shell input keyevent BACK; sleep 2; find_tap "Quit to quest list"; sleep 2; find_tap '(?<=")Quit(?=")'; sleep 3; shot came-back; adb shell input keyevent BACK; sleep 2; find_tap '(?<=")Played(?=")'; sleep 2; shot played
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; find_tap '(?<=")All(?=")'; sleep 3; shot sideways; find_tap "Rite of the Storm"; sleep 4; shot one-sideways; adb shell settings put system user_rotation 0; sleep 3
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 4; adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 3; find_tap "Browse quests online"; sleep 6; shot offline
adb logcat -d | grep -E "FATAL|AndroidRuntime: *at|browse:" | cut -c1-250 | head
