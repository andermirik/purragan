#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
export PATH="/opt/homebrew/opt/openjdk/bin:$PATH"
cp=build/classes:build/ort/classes.jar:../../carplay-test/build/android-9/android.jar
mkdir -p build/tests
javac -cp "$cp" -d build/tests tests/*.java
for test in AdbProbeSmoke AdbExecutionSmoke ShellLoginSmoke NetworkUiSmoke StartupSmoke MicSmoke DspSmoke IsgPolicyTest SoundEqTest MicGainTest ProEqTest SonyDspTest SprintTest SprintStabilityTest SprintIntegrityTest SprintTelemetryTest ReleaseNotesTest ReleaseDownloadTest StockPreferenceTest VoiceAsrTest VoiceFilesTest VoiceControlTest; do
    java -ea -cp "build/tests:$cp" "dev.univ.nyanplay.$test"
done
for test in tests/test_*.py; do python3 "$test"; done
