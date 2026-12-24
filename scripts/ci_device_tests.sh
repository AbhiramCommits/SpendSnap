#!/usr/bin/env bash
# Runs the tests that need an emulator, against a real server on this computer.
set -euo pipefail
cd "$(dirname "$0")/.."

token="$(openssl rand -hex 16)"
data="$(mktemp -d)"
api=(-Pspendsnap.apiUrl=http://10.0.2.2:8090 "-Pspendsnap.apiToken=$token")

./gradlew :server:installDist
SPENDSNAP_TOKEN="$token" SPENDSNAP_DB="$data/server.db" PORT=8090 server/build/install/server/bin/server &
server=$!
trap 'kill $server' EXIT
curl --silent --fail --retry 20 --retry-connrefused --retry-delay 1 http://localhost:8090/health

./gradlew :app:connectedDebugAndroidTest
./gradlew "${api[@]}" :e2e:connectedDebugAndroidTest
