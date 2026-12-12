#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

if [ -f "gradle/wrapper/gradle-wrapper.jar" ]; then
    chmod +x gradlew
    ./gradlew assembleDebug --no-daemon
elif command -v gradle >/dev/null 2>&1; then
    gradle assembleDebug --no-daemon
else
    echo "Error: Neither gradle-wrapper.jar nor 'gradle' CLI was found."
    echo "Install Gradle 8.7+ or run 'gradle wrapper' first."
    exit 1
fi

echo "APK built at: app/build/outputs/apk/debug/app-debug.apk"
