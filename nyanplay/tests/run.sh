#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
export ANDROID_28="${ANDROID_28:-${ANDROID_HOME:?Set ANDROID_HOME or ANDROID_28}/platforms/android-28/android.jar}"
cp=build/classes:build/ort/classes.jar:"$ANDROID_28"
mkdir -p build/tests
javac -cp "$cp" -d build/tests tests/*.java
for test in AdbProbeSmoke AdbExecutionSmoke ShellLoginSmoke NetworkUiSmoke StartupSmoke MicSmoke DspSmoke IsgPolicyTest SoundEqTest MicGainTest ProEqTest SonyDspTest SprintTest SprintStabilityTest SprintIntegrityTest SprintTelemetryTest ReleaseNotesTest ReleaseDownloadTest StockPreferenceTest VoiceAsrTest VoiceFilesTest VoiceControlTest; do
    java -ea -cp "build/tests:$cp" "dev.univ.nyanplay.$test"
done
for test in tests/test_*.py; do python3 "$test"; done
