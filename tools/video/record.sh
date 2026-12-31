#!/bin/bash
# record.sh APP OUT SEED FROM MOVES SECONDS : one game on a fresh iPhone simulator → OUT.mov (picture) and OUT.f32 (sound)
set -e
APP="$1"; OUT="$2"; B=com.piotrgebski.StackAndBlast
U=$(xcrun simctl create SBVIDEO com.apple.CoreSimulator.SimDeviceType.iPhone-17-Pro-Max com.apple.CoreSimulator.SimRuntime.iOS-26-5)
trap 'xcrun simctl shutdown $U; xcrun simctl delete $U' EXIT
xcrun simctl boot $U; xcrun simctl bootstatus $U >/dev/null; sleep "${SETTLE:-90}"
xcrun simctl status_bar $U override --time 9:41 --batteryState charged --batteryLevel 100 --wifiBars 3 --cellularBars 4 --operatorName ""
xcrun simctl install $U "$APP"
# The first start is slow and would stutter on the recording
SIMCTL_CHILD_SCREENSHOT_SCENARIO=menu xcrun simctl launch $U $B >/dev/null; sleep 12
rm -f "$OUT.mov"; xcrun simctl io $U recordVideo --codec h264 "$OUT.mov" & R=$!
sleep 3
# Fixed hashing: the robot must choose exactly the moves the search found
SIMCTL_CHILD_SWIFT_DETERMINISTIC_HASHING=1 SIMCTL_CHILD_SCREENSHOT_SCENARIO=demo SIMCTL_CHILD_DEMO_SEED=$3 SIMCTL_CHILD_DEMO_FROM=$4 SIMCTL_CHILD_DEMO_MOVES=$5 \
  xcrun simctl launch --terminate-running-process $U $B -AppleLanguages "(en)" -AppleLocale en_US >/dev/null
sleep "$6"; kill -INT $R; wait $R || true
cp "$(xcrun simctl get_app_container $U $B data)/Documents/demo.f32" "$OUT.f32"
ls -la "$OUT".*
