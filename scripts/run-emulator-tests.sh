#!/usr/bin/env bash
# Installs the fixture chat app, then runs instrumentation tests.
# TEST_FILTER optionally selects tests, for example "class=com.genesis.app.EngineOnDeviceTest".
# LOG_NAME names the logcat dump.
set -euo pipefail
adb wait-for-device
adb shell input keyevent KEYCODE_WAKEUP || true
adb shell wm dismiss-keyguard || true
adb install -r fixtures/chat/build/outputs/apk/debug/chat-debug.apk
adb logcat -c || true
status=0
args=()
if [[ -n "${TEST_FILTER:-}" ]]; then
  key="${TEST_FILTER%%=*}"
  value="${TEST_FILTER#*=}"
  args+=("-Pandroid.testInstrumentationRunnerArguments.${key}=${value}")
fi
./gradlew :app:connectedDebugAndroidTest -Pgenesis.requireAndroid=true "${args[@]}" || status=$?
adb logcat -d -s GenesisE2E:I TestRunner:I AndroidRuntime:E > "${LOG_NAME:-e2e-logcat.txt}" || true
# Pictures of the new screens, taken by the tests.
mkdir -p screenshots
adb shell 'ls /sdcard/Download/genesis-*.png' 2>/dev/null | tr -d '\r' | while read -r f; do adb pull "$f" screenshots/ < /dev/null || true; done || true
# Print the run reports (results, steps, timings; never message text) into the job log.
grep -E "GenesisE2E" "${LOG_NAME:-e2e-logcat.txt}" | sed 's/^.*GenesisE2E: //' | cut -c1-3000 || true
exit $status
