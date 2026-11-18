#!/usr/bin/env bash
# Builds assistapp and signs it with the AOSP platform test key, the same key as
# the helper: only then does it hold the helper's signature permission.
# Needs the key that modehelper/build-modehelper.sh downloads into modehelper/platkey.
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$(cd .. && pwd)"

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/34.0.0"
KEY="$ROOT/modehelper/platkey"
[ -s "$KEY/platform.pk8" ] && [ -s "$KEY/platform.x509.pem" ] \
  || { echo "No platform key: run modehelper/build-modehelper.sh first"; exit 1; }

"$ROOT/gradlew" -p "$ROOT" :assistapp:assembleRelease
UNSIGNED="$(ls "$ROOT"/assistapp/build/outputs/apk/release/*.apk | head -1)"

rm -f aligned.apk assistapp.apk
"$BT/zipalign" -f 4 "$UNSIGNED" aligned.apk
"$BT/apksigner" sign --key "$KEY/platform.pk8" --cert "$KEY/platform.x509.pem" \
  --out assistapp.apk aligned.apk
rm -f aligned.apk
echo "OK -> $(pwd)/assistapp.apk"