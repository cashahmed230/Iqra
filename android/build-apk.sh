#!/bin/bash
# يبني APK: ./build-apk.sh assembleDebug  أو  assembleRelease
set -e
cd "$(dirname "$0")"
if [ -x ./gradlew ]; then ./gradlew "$@"; else gradle "$@"; fi
