#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, and moves the mouse of Panoply of Calatia, whose Sprite follows it.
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
adb shell am start -W -n $PKG/.MainActivity; sleep 4
echo sprite > flash; adb push flash /sdcard/Android/data/$PKG/files/flash
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es online "$ONLINE"; sleep 100; shot online
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
play() { walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; pad START; sleep 4; shot named; pad START; sleep 8; walk 0 34 300; sleep 5; for i in $(seq 14); do if [ $((i%3)) = 1 ]; then pad START 150; else pad A 150; fi; sleep 0.3; done; for i in $(seq 24); do pad A 100; sleep 2; done; }
play; shot talk; for i in $(seq 30); do walk 0 -34 900; sleep 1; done; shot ambush; for i in $(seq 30); do pad A 120; sleep 1.2; done; shot after; for i in $(seq 6); do pad A 120; sleep 1; walk 0 34 200; sleep 1; done; shot field
adb logcat -d | grep -E "has the Sprite|FATAL|AndroidRuntime" | cut -c1-200 | head -5
touch() { adb shell input swipe $1 $2 $1 $2 300; sleep 1; }
touch 200 200; shot off-nothing-moves
menu "Touch Mouse"; shot page-off; find_tap "(?<=text=\")Off"; sleep 1; shot ways; find_tap "Follow Finger"; sleep 2; shot page-finger; back
touch 120 250; shot at-120-250; touch 400 330; shot at-400-330; adb shell input swipe 400 330 200 200 800; sleep 1; shot slid-to-200-200
walk 34 0 500; shot walked-on
menu "Touch Mouse"; find_tap "Pointer Position"; sleep 1; find_tap "Above Finger"; sleep 1; shot page-above; back; touch 270 300; shot above-270-300
menu "Touch Mouse"; find_tap "Follow Finger"; sleep 1; find_tap "(?<=text=\")Drag"; sleep 1; shot page-drag; back
adb shell input swipe 270 300 370 350 600; sleep 1; shot dragged-100-50; adb shell input swipe 300 1130 200 1130 600; sleep 1; shot dragged-back-below
# two fingers: Link walks while the pointer is dragged
cat > two.py <<'P'
import json,re,subprocess,sys
sh=lambda c,i=None: subprocess.run(['adb','shell',c],input=i,capture_output=True,text=True,timeout=60)
w=[tuple(map(int,m)) for m in re.findall(r'(\d+)x(\d+)',sh('wm size').stdout)]; P,O=w[0],w[-1]
s=min(P[0]/O[0],P[1]/O[1]); ox,oy=(P[0]-O[0]*s)/2,(P[1]-O[1]*s)/2
at=lambda x,y:(round(x*s+ox),round(y*s+oy))
x1,y1,x2,y2,dx,dy=map(int,sys.argv[1:7])
ax=lambda c,m:{"code":c,"info":{"value":0,"minimum":0,"maximum":m,"fuzz":0,"flat":0,"resolution":0}}
out=[{"id":1,"command":"register","name":"Two Fingers","vid":0x18d1,"pid":0x1234,"bus":"usb","configuration":[{"type":100,"data":[1,3]},{"type":101,"data":[330]},{"type":103,"data":[47,53,54,57]},{"type":110,"data":[1]}],"abs_info":[ax(47,9),ax(53,P[0]-1),ax(54,P[1]-1),ax(57,65535)]},{"id":1,"command":"delay","duration":2500}]
ev=lambda *e: out.append({"id":1,"command":"inject","events":list(e)}); wait=lambda ms: out.append({"id":1,"command":"delay","duration":ms})
a,b=at(x1,y1),at(x2,y2)
ev(3,47,0,3,57,100,3,53,a[0],3,54,a[1],1,330,1,0,0,0); wait(200)
ev(3,47,1,3,57,101,3,53,b[0],3,54,b[1],0,0,0); wait(50)
for i in range(1,21):
    c=at(x2+dx*i//20,y2+dy*i//20); ev(3,47,1,3,53,c[0],3,54,c[1],0,0,0); wait(30)
ev(3,47,1,3,57,-1,0,0,0); wait(100); ev(3,47,0,3,57,-1,1,330,0,0,0,0); wait(500)
r=sh('uinput -','\n'.join(map(json.dumps,out))+'\n'); print('TWO',P,O,a,b,r.stdout[-300:],r.stderr[-500:])
P
set -- $(at DPAD); shot before-two; python3 two.py $(($1+34)) $2 200 250 120 -80; sleep 1; shot walked-and-dragged; python3 two.py $(($1-34)) $2 300 250 -120 80; sleep 1; shot walked-back-and-dragged
adb logcat -d -s QuestPad:I | grep "key " | tail -4; adb logcat -d | grep -E "FATAL|AndroidRuntime" | head -20
menu "Touch Mouse"; find_tap "(?<=text=\")Drag"; sleep 1; find_tap "(?<=text=\")Off"; sleep 1; back; touch 120 250; shot off-again
# Select and Up in the inventory, two fingers at last: Select first, then Up first
M=$(at MAP); set -- $(at DPAD); U="$1 $(($2-34))"
pad START 100; sleep 4; shot inventory; python3 two.py $M $U 0 0; sleep 3; shot over; pad START 100; sleep 8; shot goes-on
pad START 100; sleep 4; shot inventory-2; python3 two.py $U $M 0 0; sleep 3; shot over-2
adb logcat -d | grep -E "Select and Up" | cut -c1-160
