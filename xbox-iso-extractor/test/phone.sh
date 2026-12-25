#!/bin/bash
# Installs the APK on the running emulator and uses it by its buttons.
cd "$(dirname "$0")/../.."
java -cp /tmp/t com.requestahack.xisoextract.XisoTest make /tmp/game.iso
adb install -r "$1" && adb push /tmp/game.iso /sdcard/Download/game.iso && python3 xbox-iso-extractor/test/phone.py
