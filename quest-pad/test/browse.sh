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
try_tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'(?:text|content-desc)=\"[^\"]*(?:'+sys.argv[1]+r')[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None" "$1"); [ "$xy" = None ] || [ -z "$xy" ] || adb shell input tap $xy; }
find_tap() { for t in 1 2 3 4; do try_tap "$1"; [ "$xy" = None ] || [ -z "$xy" ] || [ "$xy" = "0 0" ] || break; sleep 1; done; echo "tap $1: $xy"; }
sees() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -q "$2" && echo "CHECK ok: $1" || echo "CHECK WRONG: $1"; }
# A quest is played so that the engine is kept, others are downloaded, and one of those starts with no internet.
DIR=/sdcard/Android/data/$PKG/files; tab() { find_tap "(?<=\")$1(?=\")"; }
seek() { adb shell input tap 270 80; sleep 2; adb shell input text "$1"; sleep 2; adb shell input keyevent 66; sleep 1; find_tap "$2"; sleep 4; }
fresh() { adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 4; find_tap "Browse quests online"; sleep 12; }
adb shell wm size 540x1170; adb shell wm density 210; adb install -r "$1"; adb logcat -G 16M; adb logcat -c
fresh; sleep 65; fresh; sees "warm up" "Rite"; sleep 2
seek "islands%sof%szelda" "The Islands of Zelda"; adb shell input tap 311 1113; sleep 110; shot playing; adb logcat -d | grep -oE "questpad: ready for offline.*" | tail -1
adb shell input keyevent BACK; sleep 2; find_tap "Quit to quest list"; sleep 2; find_tap "(?i:quit)(?=\"[^>]*Button)"; sleep 4; shot came-back
fresh; seek "wizzrobe" "Big Day Out"; tab "Download for offline play"; sleep 2; shot downloading; sleep 45; shot downloaded; sees "says so" "It plays without internet"
adb shell find $DIR/online -type f | sed 's/.*files.online.//' | head -60; adb shell du -sh $DIR/online $DIR/online-part
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 4; adb logcat -c
fresh; shot offline-list; find_tap "(?<=\")Downloaded(?=\")"; sleep 3; shot kept; find_tap "Big Day Out"; sleep 4; shot offline-quest; adb shell input tap 311 1113; sleep 70; shot offline-playing
press() { adb shell input swipe $1 $2 $1 $2 ${4:-300}; sleep ${3:-1}; }; press 200 943; press 485 970; press 485 970; press 330 1125 4 500; shot offline-named; press 330 1125 10 500; shot offline-further; for i in 1 2 3 4 5 6; do press 330 1125 2 200; press 485 970 2 200; done; shot offline-in-the-game
adb logcat -d | grep -E "from the download|only the downloaded|error fetching|questpad: (saves of|diagonal|no answer)" | cut -c1-200 | head -20
adb shell input keyevent BACK; sleep 2; find_tap "Quit to quest list"; sleep 2; find_tap "(?i:quit)(?=\"[^>]*Button)"; sleep 4; shot back-again; find_tap "Remove download"; sleep 1; find_tap "Tap again"; sleep 3; shot removed; adb shell ls $DIR/online/quests/purezc
adb logcat -d | grep -E "FATAL|AndroidRuntime: *at|download:|browse:" | cut -c1-250 | head -30
