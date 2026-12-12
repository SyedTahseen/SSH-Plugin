#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"

[ -f app/libs/sdk.jar ] || {
  echo "app/libs/sdk.jar is missing. Put the Xed-Editor plugin SDK jar there (see README.md, step 1)." >&2
  exit 1
}

./gradlew --no-daemon :app:assembleRelease

APK="app/build/outputs/apk/release/app-release.apk"
OUT="build/package"
rm -rf "$OUT" && mkdir -p "$OUT"
cp "$APK" "$OUT/ssh-manager.apk"
cp manifest.json "$OUT/manifest.json"
[ -f icon.png ] && cp icon.png "$OUT/icon.png"

(cd "$OUT" && rm -f ../ssh-manager.xed && zip -q -r ../ssh-manager.xed .)
echo "Done: build/ssh-manager.xed"
