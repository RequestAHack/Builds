#!/bin/bash
# Usage: build.sh OUT.apk   (needs ANDROID_HOME, a JDK 17+)
set -euo pipefail
out=$(realpath -m "$1"); cd "$(dirname "$0")"
bt=$(ls -d "$ANDROID_HOME"/build-tools/3[4-9]*[0-9] | sort -V | tail -1)
jar=$ANDROID_HOME/platforms/android-34/android.jar
t=$(mktemp -d); mkdir -p "$t/classes" "$t/dex"
"$bt/aapt2" compile --dir res -o "$t/res.zip"
"$bt/aapt2" link -I "$jar" --manifest AndroidManifest.xml -o "$t/app.apk" "$t/res.zip"
javac -Xlint:all,-options,-serial -Werror --release 11 -cp "$jar" -d "$t/classes" $(find src -name '*.java')
"$bt/d8" --release --min-api 26 --lib "$jar" --output "$t/dex" $(find "$t/classes" -name '*.class')
(cd "$t/dex" && zip -q "$t/app.apk" classes.dex)
"$bt/zipalign" -f 4 "$t/app.apk" "$t/aligned.apk"
"$bt/apksigner" sign --ks build-key.jks --ks-pass pass:xisoextract --out "$out" "$t/aligned.apk"
"$bt/apksigner" verify --print-certs "$out"
"$bt/aapt2" dump badging "$out" | head -5
