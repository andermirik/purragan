#!/usr/bin/env bash
# Local and cloud development. No deployment, device connection or release signing.
set -euo pipefail
cd "$(dirname "$0")"
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
export PYTHONDONTWRITEBYTECODE=1

native_tests() {
    bash tests/prepare-native.sh
    (cd LIVI-main/native && cargo test --locked --lib -p iap2-mfi -p livi-core --features iap2-mfi/files "$@")
}

java_tests() {
    ANDROID_28=$(python3 tests/android_jar.py 28)
    ANDROID_36=$(python3 tests/android_jar.py 36)
    export ANDROID_28 ANDROID_36
    bash compile-receiver.sh "$ANDROID_36"
    bash nyanplay/compile.sh
    bash nyanplay/tests/run.sh
    for test in tests/test_*.py; do python3 "$test"; done
}

ui_tests() {
    node ui-demo/build.cjs
    node ui-demo/smoke.cjs
}

hook_tests() (
    cd super-race-hook
    for test in test-*.cjs; do node "$test"; done
    python3 tests/test-launch.py
    python3 tests/test-media-launch.py
    python3 tests/test-audio.py
)

case "${1:-test}" in
    setup)
        native_tests --no-run
        python3 tests/android_jar.py 28
        python3 tests/android_jar.py 36
        mkdir -p nyanplay/assets
        python3 voice/prepare.py
        npm --prefix ui-demo ci --ignore-scripts --no-audit --no-fund
        if [[ -z "${CHROME:-}" ]]; then ui-demo/node_modules/.bin/playwright install chromium; fi
        ;;
    native) shift; native_tests "$@" ;;
    java) java_tests ;;
    ui) ui_tests ;;
    hooks) hook_tests ;;
    test) native_tests; java_tests; hook_tests; ui_tests ;;
    apk)
        unset SIGN_STORE SIGN_PASS_FILE
        export PURRAGAN_SIGN_DIR="$PWD/toolchain/dev-signing"
        bash build.sh
        ;;
    *) echo "Usage: $0 [setup|test|native|java|hooks|ui|apk]" >&2; exit 2 ;;
esac
