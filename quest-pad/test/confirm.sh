#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, and switches the questions before saving and loading a state on and off.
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
states() { adb logcat -d -s QuestPad:I | grep ' state' | tail -${1:-2} | sed 's/^/CHECK /'; }
again() { adb shell am force-stop $PKG; sleep 2; [ -z "$1" ] || adb install -r "$1"; adb shell am start -W -n $PKG/.MainActivity; sleep 4; find_tap "Islands of Zelda"; sleep 2; find_tap "Continue|Choose from"; sleep ${2:-40}; }
APK=$1
seen() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -q "$1" && echo yes || echo no; }
count() { adb logcat -d -s QuestPad:I | grep -cE " state $1 $2 *\$"; }
is() { [ "$2" = "$3" ] && echo "CHECK ok: $1" || echo "CHECK WRONG: $1: $2, not $3"; }
OK='(?<=text=\")OK(?=\")'; NO='(?<=text=\")(?:Cancel|CANCEL)(?=\")'
menu "Save State"; shot save-page; find_tap "Slot 1"; sleep 2; shot ask-save
is "saving asks at first" $(seen "Save a state in slot 1") yes; find_tap "$NO"; sleep 3; is "no saves nothing" $(count save 1) 0
find_tap "Slot 1"; sleep 2; find_tap "$OK"; sleep 5; is "yes saves" $(count save 1) 1
menu "Load State"; find_tap "Slot 1"; sleep 2; shot ask-load
is "loading asks at first" $(seen "Load the state in slot 1") yes; find_tap "$NO"; sleep 3; is "no loads nothing" $(count load 1) 0
find_tap "Slot 1"; sleep 2; find_tap "$OK"; sleep 5; is "yes loads" $(count load 1) 1
menu "Ask Before"; shot switches; find_tap "Ask Before Saving"; sleep 1; shot saving-off; back; sleep 1
menu "Save State"; find_tap "Slot 1"; sleep 5; is "off: replaces at once" $(count save 1) 2
menu "Load State"; find_tap "Slot 1"; sleep 2; is "loading still asks" $(seen "Load the state in slot 1") yes; find_tap "$NO"; sleep 1; find_tap "Ask Before Loading"; sleep 1; shot loading-off; find_tap "Slot 1"; sleep 5; is "off: loads at once" $(count load 1) 2
again; menu "Load State"; find_tap "Slot 1"; sleep 5; is "off after a new start" $(count load 1) 3; shot loaded
menu "Save State"; find_tap "Ask Before Saving"; sleep 1; find_tap "Slot 1"; sleep 2; shot ask-replace; is "on again: asks to replace" $(seen "Replace the state in slot 1") yes; find_tap "$NO"; back
adb logcat -d | grep -E "FATAL|AndroidRuntime: *at" | head
