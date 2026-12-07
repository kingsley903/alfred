#!/usr/bin/env bash
# Builds Alfred and installs it on the connected phone.
set -e
cd "$(dirname "$0")"
ADB="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"

"$ADB" get-state >/dev/null || { echo "No phone found. Plug in via USB and allow USB debugging."; exit 1; }

./gradlew assembleDebug --console=plain -q
"$ADB" install -r app/build/outputs/apk/debug/app-debug.apk

"$ADB" shell am start -n com.hackquant.steward/.MainActivity
echo "Done. On the phone: grant notification access and add your AI API key in Settings -> AI & privacy."
