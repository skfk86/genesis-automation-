#!/usr/bin/env bash
# Runs the phone scenarios (PhoneScenariosTest) on a running emulator: installs GENESIS, its test
# APK and "واتساب تجريبي" (fixtures/whatsapp, package com.whatsapp), runs the scenarios through
# the real app, then pulls the screenshots and results into ./e2e.
# GENESIS_TEST_AI_KEY (optional): a Groq key for the scenarios that need the real AI.
# SCENARIO (optional): one test method, for example s01_sendWithColon.
set -uo pipefail
adb wait-for-device
adb shell input keyevent KEYCODE_WAKEUP || true
adb shell wm dismiss-keyguard || true
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true

adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb install -r -g fixtures/whatsapp/build/outputs/apk/debug/whatsapp-debug.apk
adb shell rm -rf /data/local/tmp/e2e
adb logcat -c || true

target="com.genesis.app.PhoneScenariosTest"
[[ -n "${SCENARIO:-}" ]] && target="$target#$SCENARIO"
args=(-e class "$target")
if [[ -n "${GENESIS_TEST_AI_KEY:-}" ]]; then
  echo "AI key: yes (scenarios that need the AI will run)"
  args+=(-e aiKey "$GENESIS_TEST_AI_KEY")
else
  echo "AI key: no (scenarios that need the AI are skipped)"
fi

adb shell am instrument -w -r "${args[@]}" com.genesis.app.test/androidx.test.runner.AndroidJUnitRunner > instrument.txt 2>&1
grep -E "INSTRUMENTATION_STATUS: test=|INSTRUMENTATION_STATUS_CODE|OK \(|FAILURES|Tests run" instrument.txt | tail -60 || true

mkdir -p e2e
adb pull /data/local/tmp/e2e/. e2e/ > /dev/null || true
adb logcat -d -s GenesisScenario:I GenesisE2E:I FakeWA:I AndroidRuntime:E TestRunner:I > e2e/logcat.txt || true
adb logcat -d > e2e/logcat-full.txt || true
cp instrument.txt e2e/instrument.txt
grep -c . e2e/logcat.txt > /dev/null || true
ls e2e | head -40

# The scenario results decide; a crash of the whole run (no "OK" and no "FAILURES") is a failure too.
if grep -q "FAILURES!!!" instrument.txt || ! grep -q "OK (" instrument.txt; then
  echo "phone scenarios: some failed"
  exit 1
fi
echo "phone scenarios: all passed"
