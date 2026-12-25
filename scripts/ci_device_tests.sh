#!/usr/bin/env bash
# Runs the tests that need an emulator or a phone on a USB cable, against a real server on this computer.
# They clear only this app's data, switch airplane mode on and off, and take a photo with the camera app.
set -euo pipefail
cd "$(dirname "$0")/.."

token="$(openssl rand -hex 16)"
data="$(mktemp -d)"
if [[ "$(adb shell getprop ro.kernel.qemu)" == 1 ]]; then
  host=10.0.2.2
else
  host=127.0.0.1 # the cable carries this port to the computer
  adb reverse tcp:8090 tcp:8090
fi
api=("-Pspendsnap.apiUrl=http://$host:8090" "-Pspendsnap.apiToken=$token")

./gradlew :server:installDist
SPENDSNAP_TOKEN="$token" SPENDSNAP_DB="$data/server.db" PORT=8090 server/build/install/server/bin/server &
server=$!
trap 'kill $server' EXIT
curl --silent --fail --retry 20 --retry-connrefused --retry-delay 1 http://localhost:8090/health

# A slow emulator shows "System UI isn't responding" over the app, which has nothing to do with the app.
[[ $host == 127.0.0.1 ]] || adb shell settings put global hide_error_dialogs 1
adb logcat -c
trap 'adb logcat -d >logcat.txt; kill $server' EXIT

./gradlew :app:connectedDebugAndroidTest
./gradlew "${api[@]}" :e2e:connectedDebugAndroidTest
