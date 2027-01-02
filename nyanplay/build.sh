#!/bin/bash
set -eu
cd "$(dirname "$0")"
bt="$BUILD_TOOLS"
sdk="$ANDROID_28"
bash compile.sh
mkdir -p build/car-helper build/car-helper-dex
javac --release 8 -encoding UTF-8 -cp "$sdk" -d build/car-helper car-helper/dev/univ/nyanplay/car/*.java
java -cp "$ANDROID_D8_JAR" com.android.tools.r8.D8 --min-api 28 --lib "$sdk" --output build/car-helper-dex build/car-helper/dev/univ/nyanplay/car/*.class
"$FRIDA_PYTHON" ../super-race-hook/prepare.py
cp ../LIVI-UNI-V-test103.apk assets/receiver.apk
mkdir -p build/dex build/helper build/helper-dex assets
javac --release 8 -cp "$sdk" -d build/helper helper/NyanWifiRegion.java
java -cp "$ANDROID_D8_JAR" com.android.tools.r8.D8 --min-api 28 --lib "$sdk" --output build/helper-dex build/helper/*.class
cp build/helper-dex/classes.dex assets/nyanregion.dex
java -cp "$ANDROID_D8_JAR" com.android.tools.r8.D8 --min-api 28 --lib "$sdk" --output build/dex build/ort/classes.jar build/classes/dev/univ/nyanplay/*.class build/classes/dev/univ/nyanui/*.class
"$bt/aapt2" compile --dir res -o build/res.zip
"$bt/aapt2" link -I "$sdk" --manifest AndroidManifest.xml -o build/base.apk build/res.zip
zip -qj build/base.apk build/dex/classes.dex
zip -q build/base.apk assets/nyanregion.dex assets/voice.txt assets/OnnxRuntime.txt assets/ThirdPartyNotices.txt
(cd build/ort && zip -q ../base.apk lib/arm64-v8a/*.so)
zip -q build/base.apk assets/frida/*
zip -q build/base.apk assets/receiver.apk
"$bt/zipalign" -f 4 build/base.apk build/aligned.apk
umask 077
java -jar "$bt/lib/apksigner.jar" sign --ks "$SIGN_STORE" --ks-pass "file:$SIGN_PASS_FILE" --out Purragan.apk build/aligned.apk
java -jar "$bt/lib/apksigner.jar" verify --verbose Purragan.apk
"$bt/aapt2" dump badging Purragan.apk |grep -E 'package:|launchable-activity|uses-permission|sdkVersion|targetSdk'
