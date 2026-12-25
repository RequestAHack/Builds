#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad.
PKG=com.requestahack.questpad; n=0
shot() { n=$((n+1)); adb exec-out screencap -p > s.png; python3 - "$n-$1" <<'P'
import sys,base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((420,760)); b=io.BytesIO(); i.save(b,'JPEG',quality=60)
print('SHOT',sys.argv[1],base64.b64encode(b.getvalue()).decode())
P
}
find_tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'text=\"[^\"]*'+sys.argv[1]+r'[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None" "$1"); echo "tap $1: $xy"; adb shell input tap $xy; }
pad() { xy=$(adb logcat -d -s QuestPad:I | grep ' pad ' | tail -1 | grep -oE " $1=[0-9]+,[0-9]+" | cut -d= -f2 | tr , ' '); set -- $xy; adb shell input swipe $1 $2 $1 $2 ${3:-150}; }
adb install -r "$1"; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb push test.qst /sdcard/Android/data/$PKG/files/quests/Islands_of_Zelda.qst
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4; shot list
find_tap "Islands of Zelda"; sleep 45; shot loading; sleep 60; shot started
for i in 1 2; do pad START; sleep 3; shot start$i; done
pad A; sleep 1; pad A; sleep 1; pad START; sleep 4; shot named
pad START; sleep 8; shot begin; pad ArrowDown 2>/dev/null; pad START; sleep 4; shot later
if [ -n "$ONLINE" ]; then
  adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es online "$ONLINE"; sleep 120; shot online
  pad START; sleep 5; pad A; sleep 1; pad A; sleep 1; pad START; sleep 4; pad START; sleep 12; shot online-play
fi
echo LOGS; adb logcat -d | grep -E "questpad|QuestPad|GeckoConsole|FATAL|AndroidRuntime|SharedArray|Loading '|abort" | cut -c1-260 | grep -v "Compile" | tail -90
