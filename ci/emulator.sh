#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
sdkmanager --list > /tmp/packages
image=$(awk '$1 ~ /^system-images;android-37([.][0-9]+)?;google_apis;x86_64$/ {print $1;exit}' /tmp/packages)
if [[ -z "$image" ]]; then
  image=$(awk '$1 ~ /^system-images;android-37([.][0-9]+)?;[^;]+;x86_64$/ {print $1;exit}' /tmp/packages)
fi
echo "Selected $image"
test -n "$image"
sdkmanager "platform-tools" "emulator" "$image"
adb version
echo no | avdmanager create avd -f -n testDesk -k "$image" -d pixel_5
sudo chown "$USER" /dev/kvm
"$ANDROID_HOME/emulator/emulator" -avd testDesk -no-window -no-snapshot -no-boot-anim -no-audio -gpu swiftshader -camera-back none -camera-front none -cores 2 -memory 2304 > /tmp/device.log 2>&1 &
pid=$!
trap 'kill "$pid" || true' EXIT
timeout 200 adb wait-for-device || { tail -100 /tmp/device.log; exit 1; }
timeout 200 bash -c 'until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'
sleep 5
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell wm size 1080x2400
adb shell wm density 420
adb install -r -t "$1"
mkdir -p checks
python3 ci/check.py || { adb logcat -d -b crash | tail -80; exit 1; }
