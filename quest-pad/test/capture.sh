#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, then the D-pad, save states and recording.
SHORT=1; PKG=com.requestahack.questpad; n=0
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
walk -34 0 600; sleep 1
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
states() { adb logcat -d -s QuestPad:I | grep ' state ' | tail -1; }
if [ -z "$SHORT" ]; then
menu "Save State"; shot states; find_tap "Slot 1"; sleep 5; states; shot saved
walk 34 0 1500; sleep 1; shot walked
menu "Load State"; find_tap "Slot 1"; sleep 5; states; shot loaded
walk 0 34 700; sleep 1; shot plays-on; menu "Load State"; find_tap "Slot 1"; sleep 5; states; shot loaded-again
fi
rec() { adb logcat -d -s QuestPad:* | grep -E 'capture|mic|Recording' | tail -${1:-3}; }
video() { f=$(adb shell ls -t '"/sdcard/Movies/Quest Pad"' | head -1 | tr -d '\r'); adb pull "/sdcard/Movies/Quest Pad/$f" $1.mp4; ls -l $1.mp4
  ffprobe -v error -show_entries stream=codec_name,profile,width,height,nb_frames,duration,sample_rate,channels,avg_frame_rate -of compact $1.mp4 | sed 's/^/VIDEO /'
  ffmpeg -hide_banner -i $1.mp4 -af volumedetect -vn -f null - 2>&1 | grep -E 'mean_volume|max_volume' | sed 's/^/VIDEO /'
  ffmpeg -hide_banner -i $1.mp4 -vn -af astats=measure_perchannel=none -f null - 2>&1 | grep -E 'Peak count|Zero|Flat|Crest|Entropy|RMS level|Peak level' | sed 's/^/VIDEO /'
  ffmpeg -v error -y -i $1.mp4 -lavfi showspectrumpic=s=512x256:legend=0:stop=12000 s.png && python3 -c "
import base64,io
from PIL import Image
b=io.BytesIO(); Image.open('s.png').convert('RGB').save(b,'JPEG',quality=75); print('SHOT','$1-spectrum',base64.b64encode(b.getvalue()).decode())"
  for t in 1 4 8; do ffmpeg -v error -ss $t -i $1.mp4 -frames:v 1 -y s.png && python3 -c "
import base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((560,620)); b=io.BytesIO(); i.save(b,'JPEG',quality=70); print('SHOT','$1-$t',base64.b64encode(b.getvalue()).decode())"; done; }
menu "Record Video"; shot record-page; find_tap "Microphone"; sleep 1; find_tap '(?<=text=")ON(?=")'; sleep 1; shot mic-on; find_tap "Start Recording"; sleep 2
walk 34 0 1500; shot recording; walk 0 34 800; pad MENU 100; sleep 3; shot menu-while-recording; adb shell input keyevent BACK; sleep 1; walk -34 0 1500; walk 0 -34 800; walk 34 0 1000; sleep 2
menu "Stop Recording"; sleep 4; rec 5; shot stopped; video first
menu "Record Video"; find_tap "Microphone"; sleep 1; find_tap '(?<=text=")OFF(?=")'; sleep 1; find_tap "Shape"; sleep 1; find_tap "16:9"; sleep 1; find_tap "Pictures per"; sleep 1; find_tap '(?<=text=")30(?=")'; sleep 1; shot wide; find_tap "Start Recording"; sleep 2
walk -34 0 1500; walk 0 34 800; walk 34 0 1500; sleep 6; menu "Stop Recording"; sleep 5; rec 3; video second
adb logcat -d | grep -E "PixelCopy|MediaCodec|c2.android" | tail -5 | cut -c1-200
echo LOGS; adb logcat -d | grep -E " (QuestPad|Isolated Web Content|AndroidRuntime|MediaCodec|ACodec|MPEG4Writer) *:" | grep -vE "Reading|Tried to read|key " | cut -c1-230 | tail -90
