#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, and touches items in the inventory.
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
echo items > flash; adb push flash /sdcard/Android/data/$PKG/files/flash
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity --es online "$ONLINE"; sleep 100; shot online
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
play() { walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; pad START; sleep 4; shot named; pad START; sleep 8; walk 0 34 300; sleep 5; for i in $(seq 14); do if [ $((i%3)) = 1 ]; then pad START 150; else pad A 150; fi; sleep 0.3; done; for i in $(seq 24); do pad A 100; sleep 2; done; }
play; shot talk; for i in $(seq 30); do walk 0 -34 900; sleep 1; done; shot ambush; for i in $(seq 30); do pad A 120; sleep 1.2; done; shot after; for i in $(seq 6); do pad A 120; sleep 1; walk 0 34 200; sleep 1; done; shot field
adb logcat -d | grep -E "has the items|FATAL|AndroidRuntime" | cut -c1-200 | head -5
taps() { adb logcat -d | grep -oE "questpad: item [0-9]+ to [0-9]+" | tail -1; }
is() { [ "$2" = "$3" ] && echo "CHECK ok: $1" || echo "CHECK WRONG: $1: $2, not $3"; }
item() { set -- $1 $2 $(adb logcat -d | grep -oE "questpad: canvas [0-9.]+ [0-9.]+ [0-9.]+ [0-9.]+" | tail -1 | cut -d' ' -f3-); set -- $(python3 -c "
import sys
x,y,l,t,w,h=map(float,sys.argv[1:]); print(int(l+(x+32+8)/320*w),int(t+(y+8+8)/240*h))" $1 $2 $3 $4 $5 $6); echo "touch $1 $2"; adb shell input tap $1 $2; sleep 1; }
adb shell input tap 270 300; sleep 1; is "a touch while playing does nothing" "$(taps)" ""
pad START 120; sleep 4; shot inventory; item 208 30; shot hammer; is "the hammer" "$(taps | sed 's/item [0-9]* to/item to/')" "questpad: item to 10"; item 128 30; shot cane; is "the red cane" "$(taps)" "questpad: item 10 to 6"
pad B 120; sleep 1; shot on-B; item 40 60; is "beside the items nothing" "$(taps)" "questpad: item 10 to 6"; item 151 113; is "a little beside the powder" "$(taps)" "questpad: item 6 to 64"
pad START 120; sleep 4; shot closed; adb shell input tap 270 300; sleep 1; is "nothing after it closed" "$(taps)" "questpad: item 6 to 64"
# Touch and Click: picks in the inventory without a click, still clicks in the game
menu() { pad MENU 100; sleep 2; find_tap "$1"; sleep 2; }
menu "Touch: Inv"; find_tap "(?<=text=\")Off"; sleep 1; find_tap "Touch and Click"; sleep 2; shot click-page; back; sleep 1
pad START 120; sleep 4; item 208 30; shot click-hammer; is "Touch and Click picks" "$(taps | sed 's/item [0-9]* to/item to/')" "questpad: item to 10"; item 168 70; is "and again" "$(taps)" "questpad: item 10 to 20"; shot click-goes-on
onb() { adb logcat -d | grep -cE "questpad: item $1 on B"; }
is "one touch only chooses" "$(onb '[0-9]+')" 0; item 168 70; shot twice; is "a second one puts it on B" "$(onb 20)" 1; item 168 70; item 168 70; shot four-times; is "more of them leave it there" "$(onb 20)" 1
item 208 30; item 208 30; shot hammer-twice; is "another item twice" "$(onb 10)" 1; item 168 70; is "then one touch chooses" "$(onb 20)" 1
pad START 120; sleep 4; shot closed-hammer-on-B; walk 34 0 600; sleep 1; shot click-walked
slid() { adb logcat -d | grep -oE "questpad: slid [0-9]+" | tail -1; }
pad START 120; sleep 2; is "the inventory opens at once" "$(slid)" "questpad: slid 1"; shot at-once; pad START 120; sleep 2; is "and closes at once" "$(slid)" "questpad: slid 1"; shot shut-at-once
adb logcat -c; menu "Touch: Inv"; shot instant-on; find_tap "Instant Inventory"; sleep 1; shot instant-off; back; sleep 1; pad START 120; sleep 9; shot slid-open; N=$(slid | grep -oE "[0-9]+$"); [ "${N:-0}" -gt 9 ] && echo "CHECK ok: off, it slides ($N)" || echo "CHECK WRONG: off, it slides: $N"; pad START 120; sleep 9; menu "Touch: Inv"; find_tap "Instant Inventory"; sleep 1; back; sleep 1; adb logcat -c; pad START 120; sleep 3; is "on again" "$(slid)" "questpad: slid 1"; pad START 120; sleep 3
adb shell input tap 270 120; sleep 3; shot click-in-the-game
adb logcat -d | grep -E "FATAL|AndroidRuntime: *at|JavaScript Error" | cut -c1-250 | head
