#!/bin/bash
# Uses the app on the running emulator: adds a quest, starts it, presses the pad, searches for a cheat.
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
adb shell wm size 540x1170; adb shell wm density 210; adb install -r "$1"; adb shell setprop log.tag.QuestPadTest DEBUG; adb logcat -G 16M; adb logcat -c
adb shell am start -W -n $PKG/.MainActivity; sleep 4
adb push test.qst /sdcard/Android/data/$PKG/files/quests/Islands_of_Zelda.qst
adb shell am force-stop $PKG; adb shell am start -W -n $PKG/.MainActivity; sleep 4; shot list
find_tap "Islands of Zelda"; sleep 40; shot started
walk 34 0 300; sleep 1; pad A 300; sleep 1; pad A 300; sleep 1; shot named; pad START; sleep 3; shot picked; pad START; sleep 6; walk 0 34 400; sleep 6; shot begin; adb shell input tap 270 200; sleep 2; adb shell input tap 60 20; sleep 2; shot tapped
walk 34 0 500; sleep 1; shot walked
pad CHEATS; sleep 3; cheats; find_tap "Start or Continue"; sleep 1; for i in 1 2; do find_tap "▶"; done; sleep 1; shot search
find_tap "Start or Restart"; sleep 8; shot searching; cheats
find_tap "Not Equal to Before"; sleep 5; echo "PAUSED: changed while the menu was open"; cheats 2
find_tap "Start or Restart"; sleep 8
for i in 1 2 3; do
  back; walk 34 0 500; pad CHEATS; sleep 2; find_tap "Greater Than Before"; sleep 4; cheats
  back; walk -34 0 300; pad CHEATS; sleep 2; find_tap "Less Than Before"; sleep 4; cheats
  back; sleep 1; pad CHEATS; sleep 2; find_tap '(?<=text=")Equal to Before(?=")'; sleep 4; cheats
done
shot found
matches() { adb logcat -d -s QuestPadTest:D | grep matches | tail -1; }
back; pad CHEATS; sleep 2; matches | tee now.txt
python3 - <<'P'
import re
m=[(int(a,16),int(v)) for a,v in re.findall(r'([0-9A-F]+)=(-?\d+)',open('now.txt').read())]
m=[(a,v) for a,v in m if 300000<v<2560000 and v%10000==0 and not 0x1b90000<a<0x1baa000]
print('FREEZE',[(hex(a),v) for a,v in m])
with open('q.cht','w') as f:
    f.write(f'cheats = "{len(m)}"\n')
    for i,(a,v) in enumerate(m):
        for k,x in dict(desc=f't{i}',enable='true',big_endian='false',handler=1,memory_search_size=5,cheat_type=1,value=v,address=a,address_bit_position=255,repeat_count=1,repeat_add_to_value=0,repeat_add_to_address=1).items(): f.write(f'cheat{i}_{k} = "{x}"\n')
P
adb root; sleep 4; adb wait-for-device; D=/data/data/$PKG/files/cheats; O=$(adb shell stat -c %u /data/data/$PKG/files | tr -d '\r'); adb shell mkdir -p $D
adb push q.cht $D/Islands_of_Zelda.qst.cht; adb shell chown -R $O:$O $D; adb shell restorecon -R $D
adb shell input keyevent BACK; sleep 1; find_tap "Reload Game"; sleep 2; adb shell input swipe 270 900 270 100 200; sleep 1; shot enabled
back; shot frozen1; walk 34 0 900; shot frozen2; walk -34 0 900; shot frozen3
walk 0 34 400; shot frozen-down
pad CHEATS; sleep 2; echo AFTER WALKING; matches; shot after; for i in 1 2 3 4; do adb shell input swipe 200 300 200 1000 200; done; sleep 1; find_tap "Delete All"; sleep 1; find_tap "OK"; sleep 1; back; walk -34 0 500; shot freed
echo LOGS; adb logcat -d | grep -E " (QuestPad|Isolated Web Content|GeckoConsole|AndroidRuntime|Gecko) *:" | cut -c1-230 | grep -vE "Tried to read an invalid|Reading|optimizer" | (head -90; echo ...; tail -90)
