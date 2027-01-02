#!/bin/bash
set -eu
cd "$(dirname "$0")"
bt="$BUILD_TOOLS"
sdk="$ANDROID_28"
mkdir -p assets
python3 ../voice/prepare.py
mkdir -p build/car-helper build/car-helper-dex
javac --release 8 -encoding UTF-8 -cp "$sdk" -d build/car-helper car-helper/dev/univ/nyanplay/car/*.java
java -cp "$ANDROID_D8_JAR" com.android.tools.r8.D8 --min-api 28 --lib "$sdk" --output build/car-helper-dex build/car-helper/dev/univ/nyanplay/car/*.class
"$FRIDA_PYTHON" ../super-race-hook/prepare.py
cp ../LIVI-UNI-V-test101.apk assets/receiver.apk
mkdir -p build/classes build/dex build/api
# D8 uses a glob. Drop removed EQ screens and obsolete VoiceFiles inner classes.
rm -f build/classes/dev/univ/nyanplay/{EqualizerActivity,BluetoothEqActivity,VoiceFiles}*.class
mkdir -p build/helper build/helper-dex assets
javac --release 8 -cp "$sdk" -d build/helper helper/NyanWifiRegion.java
java -cp "$ANDROID_D8_JAR" com.android.tools.r8.D8 --min-api 28 --lib "$sdk" --output build/helper-dex build/helper/*.class
cp build/helper-dex/classes.dex assets/nyanregion.dex
javac --release 8 -cp "$sdk" -d build/api compile-only/ConnectivityManager.java compile-only/car/*.java
javac --release 8 -encoding UTF-8 -cp "build/api:build/ort/classes.jar:$sdk" -d build/classes Voice*.java ReceiverInstaller.java ReceiverProvider.java UpdateActivity.java ReleaseDownload.java ReleaseNotes.java CarClock.java ClockPolicy.java DeviceShell.java SuperRaceService.java Glass.java CarMenu.java SuperPurr.java Sprint.java SprintReadout.java SprintSpeed.java SprintTelemetry.java TelemetryFeed.java SprintPanel.java HorizonScene.java HorizonHud.java HorizonHeader.java LaunchSession.java LaunchControl.java LaunchControlBridge.java MainActivity.java PhoneWindowActivity.java PhoneWindowService.java PhoneKey.java StockSourceBinder.java StockPreference.java ../shared/StockSource.java PlaySettings.java DockPreview.java SeatProfiles.java SeatPanel.java CabinBalance.java CabinPanel.java StockEqEditor.java SoundEq.java EqCurve.java EqPage.java SpectrumTap.java SpectrumPanel.java SpectrumPlot.java BluetoothEqEditor.java BluetoothEqService.java BtSession.java ProEq.java SonyDsp.java ProfileDsp.java AudioHistory.java AudioCheck.java ProBinding.java MusicProcessor.java GainSlider.java MicGain.java MicGainMemory.java IsgMemory.java IsgPolicy.java CarServiceAdapter.java CarBrokerService.java MicControls.java MicSession.java MicInput.java MicMeter.java HfpMic.java HfpGainService.java HfpDsp.java DspProfile.java NetworkUi.java WifiHal.java WifiHalRunner.java WifiTrial.java WifiChecks.java Startup.java AdbProbe.java AdbStartup.java AdbReport.java ShellLogin.java ShellPassword.java LocalWifiService.java InternetSession.java TetherRequest.java BootReceiver.java ../shared/NyanDialog.java ../shared/NyanHome.java ../shared/PhoneTime.java ../shared/OpeningResult.java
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
