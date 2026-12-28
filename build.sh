#!/bin/bash
set -eu
cd "$(dirname "$0")"
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_28="${ANDROID_28:-$ANDROID_HOME/platforms/android-28/android.jar}"
export ANDROID_D8_JAR="${ANDROID_D8_JAR:-$BUILD_TOOLS/lib/d8.jar}"
export FRIDA_PYTHON="${FRIDA_PYTHON:-$PWD/toolchain/frida-host/bin/python}"
if [[ -z "${SIGN_STORE:-}" && -z "${SIGN_PASS_FILE:-}" ]]; then
    dir="${PURRAGAN_SIGN_DIR:-$HOME/.local/share/purragan/dev}"
    export SIGN_STORE="$dir/dev.p12" SIGN_PASS_FILE="$dir/pass"
    if [[ ! -e "$SIGN_STORE" && ! -e "$SIGN_PASS_FILE" ]]; then
        (
            umask 077
            mkdir -p "$dir"
            openssl rand -hex 24 > "$SIGN_PASS_FILE"
            keytool -genkeypair -alias dev -storetype PKCS12 -keystore "$SIGN_STORE" \
                -storepass:file "$SIGN_PASS_FILE" -keyalg RSA -keysize 3072 \
                -validity 10000 -dname CN=PurraganDev
        )
    fi
    echo "Development signature. Do not publish this APK."
fi
test -s "$SIGN_STORE" && test -s "$SIGN_PASS_FILE" || exit 1
rm -rf toolchain/java-classes toolchain/dex toolchain/apk nyanplay/build nyanplay/assets/frida
mkdir -p toolchain/java-classes toolchain/dex
find shared nyanplay/Glass.java LIVI-main/android/app/src/main/java LIVI-main/assets/gstreamer/android-arm64/java \
    LIVI-main/native/vendor/i-slint-backend-android-activity/java -name '*.java' >toolchain/sources.txt
javac --release 17 -encoding UTF-8 -cp "$ANDROID_HOME/platforms/android-36/android.jar" \
    -d toolchain/java-classes @toolchain/sources.txt
bash native.sh
python3 package_apk.py
bash nyanplay/build.sh
java -jar "$BUILD_TOOLS/lib/apksigner.jar" verify --print-certs nyanplay/Purragan.apk
