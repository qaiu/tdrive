#!/usr/bin/env bash
set -euo pipefail
mkdir -p out
python3 scripts/engines.py android universal android/src/main/assets/engines
cd android
bash tests/run.sh
if [[ -z "${ANDROID_KEYSTORE_BASE64:-}" ]]; then
  echo "::warning::No release keystore. Building a temporary debug APK."
  gradle --no-daemon assembleDebug
  cp build/outputs/apk/debug/*.apk ../out/TDrive-android-debug.apk
else
  : "${ANDROID_STORE_PASSWORD:?missing store password}" "${ANDROID_KEY_PASSWORD:?missing key password}" "${ANDROID_KEY_ALIAS:?missing alias}"
  gradle --no-daemon assembleRelease
  tmp=$(mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  printf '%s' "$ANDROID_KEYSTORE_BASE64" | base64 --decode >"$tmp/app.jks"
  tools="$ANDROID_HOME/build-tools/35.0.0"
  "$tools/zipalign" -f 4 build/outputs/apk/release/*-unsigned.apk "$tmp/aligned.apk"
  "$tools/apksigner" sign --ks "$tmp/app.jks" --ks-key-alias "$ANDROID_KEY_ALIAS" \
    --ks-pass env:ANDROID_STORE_PASSWORD --key-pass env:ANDROID_KEY_PASSWORD --v4-signing-enabled false \
    --out ../out/TDrive-android.apk "$tmp/aligned.apk"
  "$tools/apksigner" verify ../out/TDrive-android.apk
fi
