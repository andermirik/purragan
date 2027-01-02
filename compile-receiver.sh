#!/bin/bash
set -eu
cd "$(dirname "$0")"
mkdir -p toolchain/java-classes
find shared nyanplay/Glass.java LIVI-main/android/app/src/main/java LIVI-main/assets/gstreamer/android-arm64/java \
    LIVI-main/native/vendor/i-slint-backend-android-activity/java -name '*.java' >toolchain/sources.txt
javac --release 17 -encoding UTF-8 -cp "${1:?Pass the Android 36 platform jar}" \
    -d toolchain/java-classes @toolchain/sources.txt
