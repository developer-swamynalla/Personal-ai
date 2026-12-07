#!/usr/bin/env bash
# Downloads the small offline Vosk English (India) model used for the "Hey Mitra" wake word
# and places it in app/src/main/assets/vosk-model. Run once before a local build.
# The app itself never downloads anything; this happens on the build machine only.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="vosk-model-small-en-in-0.4"
URL="https://alphacephei.com/vosk/models/${NAME}.zip"
DEST="$ROOT/app/src/main/assets/vosk-model"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
curl -fsSL --retry 3 -o "$TMP/model.zip" "$URL"
unzip -q "$TMP/model.zip" -d "$TMP"
rm -rf "$DEST"
mkdir -p "$(dirname "$DEST")"
mv "$TMP/$NAME" "$DEST"
# StorageService.sync() copies the model again only when this id changes.
echo "$NAME" > "$DEST/uuid"
echo "Wake-word model ready in $DEST ($(du -sh "$DEST" | cut -f1))"
