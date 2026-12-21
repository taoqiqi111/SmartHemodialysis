#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
# The ephemeral Android runner has no use for its preloaded .NET SDK.
if [[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]; then
  sudo rm -rf /usr/share/dotnet
fi
sdkmanager --list > /tmp/packages
image=$(awk '$1 ~ /^system-images;android-37([.][0-9]+)?;google_apis;x86_64$/ {print $1;exit}' /tmp/packages)
if [[ -z "$image" ]]; then
  image=$(awk '$1 ~ /^system-images;android-37([.][0-9]+)?;[^;]+;x86_64$/ {print $1;exit}' /tmp/packages)
fi
echo "Selected $image"
test -n "$image"
sdkmanager "$image"
adb version
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd -f -n testDesk -k "$image" -d pixel_5 -p "$ANDROID_AVD_HOME/testDesk.avd"
if [[ ! -f "$ANDROID_AVD_HOME/testDesk.ini" ]]; then
  printf 'avd.ini.encoding=UTF-8\npath=%s/testDesk.avd\ntarget=android-37\n' "$ANDROID_AVD_HOME" > "$ANDROID_AVD_HOME/testDesk.ini"
fi
ls -la "$ANDROID_AVD_HOME/testDesk.avd"
sed -i "/^disk.dataPartition.size/d" "$ANDROID_AVD_HOME/testDesk.avd/config.ini"
echo "disk.dataPartition.size=2048M" >> "$ANDROID_AVD_HOME/testDesk.avd/config.ini"
emulator -list-avds
sudo chown "$USER" /dev/kvm
"$ANDROID_HOME/emulator/emulator" -avd testDesk -partition-size 2048 -no-window -no-snapshot -no-boot-anim -no-audio -gpu swiftshader -camera-back none -camera-front none -cores 2 -memory 3072 > /tmp/device.log 2>&1 &
pid=$!
trap 'kill "$pid" || true' EXIT
sleep 6
kill -0 "$pid" || { cat /tmp/device.log; exit 1; }
timeout 120 adb wait-for-device || { tail -100 /tmp/device.log; exit 1; }
timeout 200 bash -c 'until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'
sleep 25
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell wm size 720x1600
adb shell wm density 280
sleep 10
adb install -r -t "$1"
mkdir -p checks
python3 ci/check.py || { adb logcat -d -b crash | tail -80; exit 1; }
