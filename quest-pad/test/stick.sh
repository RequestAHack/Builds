#!/bin/bash
# Measures which way the analog stick steers for touches of every kind.
PKG=com.requestahack.questpad
at() { adb logcat -d -s QuestPad:I | grep ' pad ' | tail -1 | grep -oE " $1=[0-9]+,[0-9]+" | cut -d= -f2 | tr , ' '; }
adb shell wm size 540x1170; adb shell wm density 210; adb install -r "$1"; adb logcat -G 16M; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb push test.qst /sdcard/Android/data/$PKG/files/quests/Islands_of_Zelda.qst
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import re,sys
m=re.search(r'text=\"Islands of Zelda\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',sys.stdin.read()); print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2)")
adb shell input tap $xy; sleep 40
adb shell input tap $(at MODE); sleep 2
cat > s.py <<'P'
import subprocess, math, sys, time
cx, cy = map(int, sys.argv[1:3]); R = 540 * 0.2
def sh(c): return subprocess.run(['adb', 'shell', c], capture_output=True, text=True).stdout
def held(points, slide=6):
    """Finger down at the first point, slid through the rest (in stick radii from its middle); the arrows then held."""
    p = [(cx + x * R, cy + y * R) for x, y in points]
    c = ['log -t QuestPad STICKTEST', 'input motionevent DOWN %d %d' % p[0]]
    for a, b in zip(p, p[1:]):
        c += ['input motionevent MOVE %d %d' % (a[0] + (b[0] - a[0]) * k / slide, a[1] + (b[1] - a[1]) * k / slide) for k in range(1, slide + 1)]
    sh('; '.join(c)); time.sleep(0.4)
    log = subprocess.run(['adb', 'logcat', '-d', '-s', 'QuestPad:*'], capture_output=True, text=True).stdout
    sh('input motionevent UP %d %d' % p[-1]); time.sleep(0.2)
    now = set()
    for l in log[log.rindex('STICKTEST'):].splitlines():
        w = l.split()
        if 'key' in w and 'Arrow' in l:
            i = w.index('key'); (now.add if w[i + 2] == 'true' else now.discard)(w[i + 1][5:])
    return '+'.join(sorted(now)) or '-'
bad = 0
def case(name, points, want):
    global bad
    got = held(points); ok = got == want; bad += not ok
    print('STICK', 'ok ' if ok else 'BAD', name.ljust(46), 'wanted', want.ljust(11), 'got', got, flush=True)
W = ['Right', 'Down+Right', 'Down', 'Down+Left', 'Left', 'Left+Up', 'Up', 'Right+Up']
for k in range(16):
    for off in ([0] if k % 2 == 0 else [-8, 8]):  # beside the borders between two ways
        d = k * 22.5 + off; t = math.radians(d)
        case('from the middle, %d degrees' % d, [(0, 0), (0.8 * math.cos(t), 0.8 * math.sin(t))], W[int((d + 22.5) % 360 // 45)])
for n, s, w in (('left', -1, 'Left'), ('right', 1, 'Right')):
    o = 'right' if s < 0 else 'left'
    case('lands on the %s half, resting' % n, [(0.45 * s, 0)], '-')
    case('lands on the %s half, slides %s a little' % (o, n), [(-0.45 * s, 0), (-0.1 * s, 0)], w)
    case('far out to the %s, then back %s' % (o, n), [(0, 0), (-2.2 * s, 0), (-1.3 * s, 0)], w)
    case('tap on the %s edge' % n, [(0.9 * s, 0)], w)
    case('tiny wobble %s' % n, [(0, 0), (0.08 * s, 0)], '-')
print('STICK', bad, 'wrong')
P
echo "STICKAT $(at LEFT_STICK)"; python3 s.py $(at LEFT_STICK)
adb exec-out screencap -p > s.png; python3 -c "
import base64,io
from PIL import Image
i=Image.open('s.png').convert('RGB'); i.thumbnail((560,620)); b=io.BytesIO(); i.save(b,'JPEG',quality=60); print('SHOT','1-stick',base64.b64encode(b.getvalue()).decode())"
