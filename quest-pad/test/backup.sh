#!/bin/bash
# Saves and a save state go to a file, the app is emptied, and the file brings them back; then a .sav for another quest.
PKG=com.requestahack.questpad; n=0
shot() { n=$((n+1)); adb exec-out screencap -p > s.png; python3 - "$n-$1" <<'P'
import sys,base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((560,560)); b=io.BytesIO(); i.save(b,'JPEG',quality=60)
print('SHOT',sys.argv[1],base64.b64encode(b.getvalue()).decode())
P
}
try_tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'(?:text|content-desc)=\"[^\"]*(?:'+sys.argv[1]+r')[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None" "$1"); [ "$xy" = None ] || [ -z "$xy" ] || adb shell input tap $xy; }
find_tap() { for t in 1 2 3 4; do try_tap "$1"; [ "$xy" = None ] || [ -z "$xy" ] || break; sleep 1; done; echo "tap $1: $xy"; }
at() { adb logcat -d -s QuestPad:I | grep ' pad ' | tail -1 | grep -oE " $1=[0-9]+,[0-9]+" | cut -d= -f2 | tr , ' '; }
pad() { set -- $(at $1) ${2:-500}; adb shell input swipe $1 $2 $1 $2 $3; }
walk() { set -- $(at DPAD) $1 $2 $3; adb shell input swipe $(($1+$3)) $(($2+$4)) $(($1+$3)) $(($2+$4)) $5; }
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
app() { adb shell am force-stop com.google.android.documentsui; adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4; }
said() { adb logcat -d -s QuestPad | grep "saves: " | tail -1 | sed 's/^/CHECK /'; }
quests() { adb push test.qst /sdcard/Android/data/$PKG/files/quests/$1 >/dev/null; }
files() { find_tap "Back up or restore"; sleep 1; [ -z "$2" ] || shot choices; find_tap "$1"; sleep 5; }
adb shell wm size 540x1170; adb shell wm density 210; adb install -r "$1"; adb logcat -G 16M; adb logcat -c
app; quests Islands_of_Zelda.qst; app; shot first
find_tap "Islands of Zelda"; sleep 45
begin() { walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; pad START; sleep 4; pad START; sleep 8; walk 0 34 400; sleep 8; pad START; sleep 6; }
begin; shot begun; menu "Save State"; find_tap "Slot 1"; sleep 1; find_tap '(?<=")(?i:ok)(?=")'; sleep 8; shot saved; sleep 12
adb logcat -d | grep -oE "questpad: (saves of|state kept).*" | tail -3
app; files "Back up saves" yes; shot where; find_tap '(?<=")(?i:save)(?=")'; sleep 25; shot backed-up; said
B=$(adb shell 'ls /sdcard/Download/*.zip' | head -1 | tr -d '\r'); adb pull "$B" b.zip >/dev/null; python3 - <<'P'
import zipfile
z=zipfile.ZipFile('b.zip'); print('CHECK zip', z.testzip())
for i in z.infolist(): print('CHECK  ', i.filename, i.file_size)
s=[n for n in z.namelist() if n.endswith('.sav')]
b=z.read(s[0]); open('pc.sav','wb').write(b); import base64; print('CHECK sav', base64.b64encode(b).decode())
P
# as on a new phone
adb shell pm clear $PKG; app; shot emptied
files "Restore a backup"; shot pick; find_tap '(?<=text=")Quest Pad backu'; sleep 30; shot restored; said
find_tap '(?<=")(?i:ok)(?=")'; sleep 1; shot list-again
files "Restore a backup"; find_tap '(?<=text=")Quest Pad backu'; sleep 25; said; find_tap '(?<=")(?i:ok)(?=")'; sleep 1
find_tap "Islands of Zelda"; sleep 3; shot continues; find_tap "Continue"; sleep 50; shot opened; adb logcat -d | grep -oE "questpad: saves of.*" | tail -1
pad START; sleep 8; menu "Load State"; shot slots; find_tap "Slot 1"; sleep 3; find_tap '(?<=")(?i:ok)(?=")'; sleep 10; shot loaded; adb logcat -d | grep -E "questpad: state|state .*rror" | cut -c1-200 | tail -4
# the save of one quest file, for the same quest under another name
quests Second_Quest.qst; adb push pc.sav /sdcard/Download/from-pc.sav >/dev/null; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/from-pc.sav >/dev/null
app; files "Import a .sav"; shot pick-sav; find_tap '(?<=text=")from-pc'; sleep 15; shot which; find_tap "Second Quest"; sleep 6; shot imported; said; find_tap '(?<=")(?i:ok)(?=")'
find_tap "Second Quest"; sleep 3; shot second-asks; find_tap "Continue"; sleep 50; shot second-opened; pad START; sleep 8; shot second-plays; app; files "Back up saves"; find_tap '(?<=")(?i:save)(?=")'; sleep 25; said; adb logcat -d | grep -oE "questpad: saves of.*" | tail -1
adb logcat -d | grep -E "FATAL|AndroidRuntime: *at|questpad: (list|read|write|look|put|finish):|W QuestPad" | cut -c1-250 | head -20
