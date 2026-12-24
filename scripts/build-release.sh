#!/usr/bin/env bash
# Build the signed release APK and print its SHA-256.
# Requirements: JDK 17+ (JDK 21 recommended), Android SDK with platform 36,
# and keystore.properties in the project root (see keystore.properties.example).
set -euo pipefail
cd "$(dirname "$0")/.."

: "${JAVA_HOME:=/home/user/toolchains/jdk21}"
: "${ANDROID_HOME:=/home/user/Android/Sdk}"
export JAVA_HOME ANDROID_HOME

if [ ! -f keystore.properties ]; then
  echo "keystore.properties is missing — copy keystore.properties.example and point it to your release keystore." >&2
  exit 1
fi

./gradlew :app:assembleRelease --console=plain

APK="app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$APK" ]; then
  echo "Release APK not found at $APK" >&2
  exit 1
fi

echo
ls -lh "$APK"
sha256sum "$APK" | tee "$APK.sha256"
