#!/bin/bash
# Installs the APK on the running emulator and uses it by its buttons.
cd "$(dirname "$0")/../.."
java -cp /tmp/t com.requestahack.xisoextract.XisoTest make /tmp/game.iso
python3 - <<'P'
import zipfile
z = zipfile.ZipFile('/tmp/mod.zip', 'w'); z.writestr('My mod/DEFAULT.XBE', b'patched'); z.writestr('My mod/Data/New/one.txt', b'one'); z.writestr('My mod/readme.txt', b'hi'); z.close()
open('/tmp/small.bin', 'wb').write(b'tiny')
P
adb push /tmp/mod.zip /sdcard/Download/mod.zip; adb push /tmp/small.bin /sdcard/Download/small.bin
adb install -r "$1" && adb push /tmp/game.iso /sdcard/Download/game.iso && python3 xbox-iso-extractor/test/phone.py
