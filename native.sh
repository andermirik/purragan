#!/bin/bash
set -eu
cd "$(dirname "$0")"
bash identity.sh
export ANDROID_NDK="$ANDROID_NDK_HOME"
export ANDROID_JAR="$ANDROID_HOME/platforms/android-36/android.jar"
export LIVI_VERSION=11.0.0-univ-test LIVI_BUILD_SHA=local-android9 LIVI_BUILD_DATE=$(date +%Y-%m-%d)
export PKG_CONFIG_ALLOW_CROSS=1
export PKG_CONFIG_PATH_aarch64_linux_android="$PWD/LIVI-main/assets/gstreamer/android-arm64/lib/pkgconfig"
export PKG_CONFIG_LIBDIR_aarch64_linux_android="$PKG_CONFIG_PATH_aarch64_linux_android"
out="$PWD/toolchain/native-output"
mkdir -p "$out"
cd LIVI-main/native
cargo ndk -t arm64-v8a -P 28 -o "$out" build --release --locked -p livi-android -j "${JOBS:-6}"
