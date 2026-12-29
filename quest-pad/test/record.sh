#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, then the D-pad, save states, recording and streaming.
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
walk -34 0 600; sleep 1
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
states() { adb logcat -d -s QuestPad:I | grep ' state ' | tail -1; }
if [ -z "$SHORT" ]; then
menu "Save State"; shot states; find_tap "Slot 1"; sleep 5; states; shot saved
walk 34 0 1500; sleep 1; shot walked
menu "Load State"; find_tap "Slot 1"; sleep 5; states; shot loaded
walk 0 34 700; sleep 1; shot plays-on; menu "Load State"; find_tap "Slot 1"; sleep 5; states; shot loaded-again
fi
video() { for f in "$@"; do ffprobe -v error -show_entries stream=codec_name,profile,width,height,nb_frames,duration,sample_rate,channels -of compact "$f" | sed "s/^/VIDEO $(basename "$f") /"; done; }
still() { ffmpeg -v error -ss $2 -i "$1" -frames:v 1 -y s.png && python3 -c "
import base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((560,620)); b=io.BytesIO(); i.save(b,'JPEG',quality=70); print('SHOT','$3',base64.b64encode(b.getvalue()).decode())"; }
latest() { f=$(adb shell ls -t '"/sdcard/Movies/Quest Pad"' | head -1 | tr -d '\r'); adb pull "/sdcard/Movies/Quest Pad/$f" "$1" >/dev/null; echo "PULLED $f as $1"; }
said() { adb logcat -d -s QuestPad-record:* QuestPad:E | grep -v "video: {" | tail -${1:-6} | cut -c1-260; }
# ---- the real game
menu "Record Video"; shot record-page; adb shell input swipe 270 900 270 300 400; sleep 1; shot sound-settings; adb shell input swipe 270 300 270 1000 200; sleep 1
find_tap "Start Recording"; sleep 3; walk 34 0 1500; shot recording; walk 0 34 800; pad MENU 100; sleep 3; shot menu-while-recording; adb shell input keyevent BACK; sleep 1; walk -34 0 1500; pad MIC 80; sleep 2; shot mic-on; pad RECORD 80; sleep 4; shot stopped; said
latest game.mp4; video game.mp4; still game.mp4 1 game-1; still game.mp4 4 game-4; ffmpeg -hide_banner -i game.mp4 -af volumedetect -vn -f null - 2>&1 | grep -E 'mean_volume|max_volume' | sed 's/^/VIDEO /'
# ---- flashes and beeps instead, to measure by
adb shell am force-stop $PKG; echo flash > flash; adb push flash /sdcard/Android/data/$PKG/files/flash; adb shell am start -W -n $PKG/.MainActivity; sleep 4; find_tap "Islands of Zelda"; sleep 45; shot flashing
adb logcat -d | grep "questpad: \(flash\|beep\)" | tail -3
pad RECORD 80; sleep 6; pad MENU 100; sleep 3; adb shell input keyevent BACK; sleep 6; pad MENU 100; sleep 1; adb shell input keyevent BACK; sleep 5; pad RECORD 80; sleep 4; said; latest pause.mp4
# from the menu, H.264 at 30 with the voice on
menu "Record Video"; find_tap "Frame Rate"; sleep 1; find_tap '(?<=text=")30(?=")'; sleep 1; find_tap "Start Recording"; sleep 9; pad RECORD 80; sleep 4; said; latest thirty.mp4
pad MIC 80; sleep 1
# the app out of sight: the recording is saved
pad RECORD 80; sleep 6; adb shell input keyevent HOME; sleep 5; said; latest home.mp4; adb shell am start -W -n $PKG/.MainActivity; adb shell am start -n $PKG/.GameActivity >/dev/null 2>&1; sleep 4; shot back-again
# ---- streams, to a server here
if ! at LIVE | grep -q .; then echo "no LIVE button"; fi
endlive() { adb shell input keyevent TAB; adb shell input keyevent TAB; adb shell input keyevent ENTER; }
fill() { adb shell input keyevent KEYCODE_MOVE_END; adb shell input keyevent $(yes KEYCODE_DEL | head -50); adb shell input text "$1"; adb shell input keyevent ENTER; sleep 1; }
ffmpeg -v error -y -listen 1 -i rtmp://0.0.0.0:1935/app/testkey123 -c copy -flush_packets 1 live.flv </dev/null & F=$!
pad LIVE 80; sleep 2; shot live-page; find_tap "Service"; sleep 1; find_tap "Custom"; sleep 1; find_tap "Stream Key"; sleep 1; fill testkey123; find_tap '(?<=text=")Server(?=")'; sleep 1; fill rtmp://10.0.2.2:1935/app; shot live-set
find_tap '(?<=text=")Go Live(?=")'; sleep 1; find_tap "Closes this menu"; sleep 8; shot live; pad MENU 100; sleep 3; adb shell input keyevent BACK; sleep 6
pad LIVE 80; sleep 2; shot end-question; endlive; sleep 5; said 12; shot live-over; for i in 1 2 3 4 5; do kill -0 $F 2>/dev/null && sleep 1; done; kill $F 2>/dev/null
# a server that is lost and comes back
python3 quest-pad/test/record/cut.py & C=$!
pad MENU 100; sleep 2; find_tap "Go Live"; sleep 2; find_tap '(?<=text=")Server(?=")'; sleep 1; fill rtmp://10.0.2.2:1936/app; find_tap "Closes this menu"; sleep 24; pad LIVE 80; sleep 2; endlive; sleep 6; said 14; pkill -P $C; kill $C 2>/dev/null
# sideways
adb shell wm size 1170x540; sleep 5; shot sideways; pad RECORD 80; sleep 5; shot sideways-recording; pad RECORD 80; sleep 4; said 2; latest side.mp4; still side.mp4 2 side-1; adb shell wm size 540x1170; sleep 3
adb logcat -d | grep -c testkey123 | sed 's/^/KEY IN LOG /'
video *.mp4 *.flv
python3 quest-pad/test/record/check.py pause.mp4 thirty.mp4 home.mp4 side.mp4 live.flv again1.flv again2.flv
adb logcat -d | grep "questpad: \(beep\|listening\)" | tail -12
echo LOGS; adb logcat -d | grep -E " (QuestPad|QuestPad-record|Isolated Web Content|AndroidRuntime|DEBUG|libc|MediaCodec|ACodec|MPEG4Writer) *:" | grep -vE "Reading|Tried to read|key |video: \{" | cut -c1-230 | tail -90
