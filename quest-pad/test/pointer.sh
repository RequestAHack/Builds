#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, and keeps save states over closing the app and updating it.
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
newgame() { # once and twice are not enough; a controller's keys do it too (newgame keys)
  find_tap '(?<=text=")SELECT'; adb shell input tap $xy; sleep 1; echo "CHECK the arrow must not be there yet:"; find_tap "New game  "; sleep 3; shot no-arrow
  if [ -n "$1" ]; then for k in 109 109 109; do adb shell input keyevent $k; done; sleep 1; shot arrow-keys; adb shell input keyevent 22
  else find_tap '(?<=text=")SELECT'; adb shell "input tap $xy; input tap $xy"; sleep 1; shot arrow; find_tap "New game  "; fi; }
states() { adb logcat -d -s QuestPad:I | grep ' state' | tail -${1:-2} | sed 's/^/CHECK /'; }
again() { adb shell am force-stop $PKG; sleep 2; [ -z "$1" ] || adb install -r "$1"; adb shell am start -W -n $PKG/.MainActivity; sleep 4; find_tap "Islands of Zelda"; sleep 2; find_tap "Continue|Choose from"; sleep ${2:-40}; }
APK=$1
# The pointer search: steps 1 and 2 across a new start, and the cheat it makes. Where the value is, a known pointer cheat says.
down() { for i in 1 2 3; do adb shell input swipe 200 900 200 300 200; done; sleep 2; }
up() { for i in 1 2 3; do adb shell input swipe 200 300 200 1000 200; done; sleep 2; }
enter() { adb shell input keyevent 123; for i in 1 2 3 4 5 6 7 8 9; do adb shell input keyevent 67; done; adb shell input text $1; sleep 1; find_tap "(?<=text=\")(?:OK|Ok)(?=\")"; sleep 2; }
where() { pad CHEATS 100; sleep 3; down; find_tap "002A1F64"; sleep 3; adb shell input swipe 200 700 200 400 500; sleep 2; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; A=$(adb shell cat /sdcard/u.xml | grep -oE 'Browse Address: [0-9A-F]{8}' | head -1 | cut -d' ' -f3); echo "CHECK value at $A"; shot details; adb shell input keyevent BACK; sleep 2; up; find_tap "Pointer Search"; sleep 2; find_tap "Memory Address"; sleep 1; enter $A; }
play() { pad START 100; sleep 4; walk 0 34 400; sleep 6; }
play; pad CHEATS 100; sleep 3; find_tap "Add New Cheat to Bottom"; sleep 2; down; shot added; find_tap "Cheat #0"; sleep 2; find_tap "Memory Address"; sleep 1; enter 2A1F64; find_tap '(?<=text=")Pointer(?=")'; sleep 1; find_tap "1 offset"; sleep 2; find_tap "Pointer Offset 1"; sleep 1; enter 212; shot base; adb shell input keyevent BACK; sleep 1; back
where; shot page; find_tap "Step 1"; sleep 8; shot remembered; find_tap "Step 2"; sleep 3; shot same
again "" 45; play; where; shot page-2; find_tap "Step 2"; sleep 10; shot found; find_tap "Pointer #0"; sleep 1; shot pick; find_tap "Create Pointer Cheat"; sleep 1
again "" 45; play; where; find_tap "Check Again"; sleep 1; find_tap "(?<=text=\")(?:OK|Ok)(?=\")"; sleep 4; shot checked; adb shell input keyevent BACK; sleep 1; down; shot list; find_tap "Cheat #1"; sleep 2; shot made
adb logcat -d | grep -E "FATAL|AndroidRuntime|engine:" | head
# Select and Up in the inventory with two fingers (raw touches: "input" has only one), Select first and Up first, then Save and Quit
cat > two.py <<'P'
import re,subprocess,sys
sh=lambda c: subprocess.run(['adb','shell',c],capture_output=True,text=True).stdout
w=[tuple(map(int,m)) for m in re.findall(r'(\d+)x(\d+)',sh('wm size'))]; P,O=w[0],w[-1]
dev=None
for b in re.split(r'(?=add device)',sh('getevent -p')):
    x,y=re.search(r'0035\s+:.*?max (\d+)',b),re.search(r'0036\s+:.*?max (\d+)',b)
    if x and y: dev=(re.search(r'(/dev/input/event\d+)',b)[1],int(x[1]),int(y[1])); break
s=min(P[0]/O[0],P[1]/O[1]); ox,oy=(P[0]-O[0]*s)/2,(P[1]-O[1]*s)/2
def at(x,y): return round((x*s+ox)/P[0]*dev[1]),round((y*s+oy)/P[1]*dev[2])
a=list(map(int,sys.argv[1:5])); one,two=at(*a[:2]),at(*a[2:])
e=lambda *v: 'sendevent %s %d %d %d; '%((dev[0],)+v)
def down(k,p): return e(3,47,k)+e(3,57,100+k)+e(3,53,p[0])+e(3,54,p[1])+e(3,48,5)+e(3,58,50)+(e(1,330,1) if k==0 else '')+e(0,0,0)
def up(k): return e(3,47,k)+e(3,57,4294967295 if False else -1)+(e(1,330,0) if k==1 else '')+e(0,0,0)
print('TWO',P,O,dev,one,two); r=subprocess.run(['adb','shell',down(0,one)+'sleep 0.3; '+down(1,two)+'sleep 1.2; '+up(0)+up(1)],capture_output=True,text=True); print(r.stdout[-300:],r.stderr[-300:])
P
adb root; sleep 12; adb wait-for-device; adb shell true; sleep 2
again "" 45; play; M=$(at MAP); set -- $(at DPAD); U="$1 $(($2-34))"
pad START 100; sleep 3; shot inventory; python3 two.py $M $U; sleep 3; shot over; pad START 100; sleep 6; shot goes-on
python3 two.py $M $U; sleep 2; shot while-playing; pad MAP 100; sleep 2; shot after-map
pad START 100; sleep 3; shot inventory-2; python3 two.py $U $M; sleep 3; shot over-2; walk 0 34 100; sleep 1; shot save-and-quit; pad START 100; sleep 8; shot saved
adb logcat -d | grep -E "Select and Up" | cut -c1-160
