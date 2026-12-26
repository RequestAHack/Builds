#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, the D-pad and the analog, and sets their sensitivity.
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
adb shell pm grant $PKG android.permission.RECORD_AUDIO
adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb push test.qst /sdcard/Android/data/$PKG/files/quests/Islands_of_Zelda.qst
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4
find_tap "Islands of Zelda"; sleep 40
walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; pad START; sleep 3; pad START; sleep 6; walk 0 34 400; sleep 6; shot begin
adb logcat -d -s QuestPad:I | grep 'ways ' | tail -2
cat > d.py <<'P'
import subprocess, math, sys, time
cx, cy = map(int, sys.argv[1:3]); R = 540 * 0.2
def sh(c): return subprocess.run(['adb', 'shell', c], capture_output=True, text=True).stdout
def held(a):
    p = [(cx + 0.7 * R * math.cos(math.radians(d)), cy + 0.7 * R * math.sin(math.radians(d))) for d in a]
    c = ['log -t QuestPad STICKTEST', 'input motionevent DOWN %d %d' % p[0]] + ['input motionevent MOVE %d %d' % q for q in p[1:]]
    sh('; '.join(c)); time.sleep(0.4)
    log = subprocess.run(['adb', 'logcat', '-d', '-s', 'QuestPad:*'], capture_output=True, text=True).stdout
    sh('input motionevent UP %d %d' % p[-1]); time.sleep(0.2)
    now = set()
    for l in log[log.rindex('STICKTEST'):].splitlines():
        w = l.split()
        if 'key' in w and 'Arrow' in l: i = w.index('key'); (now.add if w[i + 2] == 'true' else now.discard)(w[i + 1][5:])
    return '+'.join(sorted(now)) or '-'
bad = 0
def case(n, a, want):
    global bad
    g = held(a); bad += g != want; print('STICK', 'ok ' if g == want else 'BAD', n.ljust(44), 'wanted', want.ljust(6), 'got', g, flush=True)
W = ['Right', 'Down', 'Left', 'Up']
for d in range(0, 360, 20): case('D-pad, %d degrees' % d, [d], W[(d + 45) % 360 // 90])
for i, w in enumerate(W):
    b = i * 90
    case('held %s, thumb drifts 50 degrees' % w, [b, b + 25, b + 50], w); case('held %s, thumb drifts 50 the other way' % w, [b, b - 25, b - 50], w)
    case('held %s, then rolled on 65 degrees' % w, [b, b + 30, b + 65], W[(i + 1) % 4])
print('STICK', bad, 'wrong')
P
[ -n "$SHORT" ] || python3 d.py $(at DPAD)
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
menu "Controller Sensitivity"; shot sensitivity; find_tap "D-Pad"; sleep 1; shot d-pad-page; find_tap "Try It"; sleep 2; shot try
adb shell "input motionevent DOWN 270 655; input motionevent MOVE 330 655; input motionevent MOVE 335 690; sleep 0.3"; shot try-right; adb shell "input motionevent MOVE 270 740; sleep 0.3"; shot try-down; adb shell input motionevent UP 270 740
adb shell input keyevent BACK; sleep 1; find_tap '(?<=text=")Sensitivity(?=")'; sleep 1; shot levels; find_tap '(?<=text=")Low(?=")'; sleep 1; find_tap "Start Distance"; sleep 1; find_tap '(?<=text=")50%(?=")'; sleep 1; shot custom; adb shell input keyevent BACK; sleep 1; shot low; adb shell input keyevent BACK; sleep 1
W=$(adb logcat -d -s QuestPad:I | grep -c 'key Arrow'); walk 40 0 400; echo "CHECK a touch 37% out with 50% set: $(( $(adb logcat -d -s QuestPad:I | grep -c 'key Arrow') - W )) keys, wanted 0"
W=$(adb logcat -d -s QuestPad:I | grep -c 'key Arrow'); walk 75 0 400; echo "CHECK a touch 69% out: $(( $(adb logcat -d -s QuestPad:I | grep -c 'key Arrow') - W )) keys, wanted 2"
pad MODE 80; sleep 1; for f in 20 60; do W=$(adb logcat -d -s QuestPad:I | grep -c 'key Arrow'); walk $f 0 400; echo "CHECK analog touched $f px out: $(( $(adb logcat -d -s QuestPad:I | grep -c 'key Arrow') - W )) keys, wanted 0 then 2"; done; python3 d.py $(at DPAD) | sed 's/D-pad/Analog/'; shot analog
menu "Controller Sensitivity"; find_tap "Analog"; sleep 1; shot analog-page; find_tap "Try It"; sleep 1; adb shell "input motionevent DOWN 270 655; input motionevent MOVE 180 655; sleep 0.3"; shot try-analog; adb shell input motionevent UP 180 655
echo LOGS; adb logcat -d | grep -E " (QuestPad|AndroidRuntime) *:" | grep -v "key " | cut -c1-230 | tail -40
