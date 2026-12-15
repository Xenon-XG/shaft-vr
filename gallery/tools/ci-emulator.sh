#!/usr/bin/env bash
# GitHub-hosted Ubuntu runner only. Never attach to a user's device or publish screen captures.
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
export ANDROID_SERIAL=emulator-5562
export ANDROID_AVD_HOME="$RUNNER_TEMP/shaft-avd"
export ANDROID_EMULATOR_HOME="$RUNNER_TEMP/shaft-emu"
mkdir -p "$ANDROID_AVD_HOME" "$ANDROID_EMULATOR_HOME"
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
test -c /dev/kvm || { echo "KVM is unavailable on this runner"; exit 1; }
if ! test -w /dev/kvm; then
  # The ephemeral runner user alone gets temporary access to its own virtualisation device.
  sudo -n setfacl -m "u:$(id -u):rw" /dev/kvm
fi
sdkmanager 'platform-tools' 'emulator' 'system-images;android-33;default;x86_64'
echo no | avdmanager create avd -n ShaftTest -k 'system-images;android-33;default;x86_64' --force
cat >> "$ANDROID_AVD_HOME/ShaftTest.avd/config.ini" <<'AVD'
hw.lcd.width=1280
hw.lcd.height=720
hw.lcd.density=160
hw.keyboard=yes
hw.mainKeys=no
hw.initialOrientation=landscape
hw.camera.back=none
hw.camera.front=none
AVD
adb start-server
emulator -avd ShaftTest -port 5562 -no-window -no-audio -no-snapshot -no-boot-anim \
  -no-metrics -gpu swiftshader -accel on -memory 2560 -cores 2 > "$RUNNER_TEMP/emulator.log" 2>&1 &
emulator_pid=$!
trap 'adb -s "$ANDROID_SERIAL" emu kill >/dev/null 2>&1 || true' EXIT
for n in $(seq 1 130); do
  if ! kill -0 "$emulator_pid" 2>/dev/null; then tail -40 "$RUNNER_TEMP/emulator.log"; exit 1; fi
  if test "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1; then break; fi
  sleep 3
done
test "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
if ! python3 gallery/tools/smoke.py "$VR_OUTPUT/Shaft-VR-Gallery-x86_64.apk"; then
  adb logcat -d -s 'AndroidRuntime:E' | tail -40 || true
  exit 1
fi
