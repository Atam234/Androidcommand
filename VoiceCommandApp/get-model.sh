#!/bin/sh
# Downloads the offline English AI speech model into the app's assets.
set -e
cd "$(dirname "$0")"
DEST=app/src/main/assets/model-en-us
NAME=vosk-model-small-en-us-0.15
[ -f "$DEST/uuid" ] && exit 0
TMP=$(mktemp -d)
curl -fsSL -o "$TMP/model.zip" "https://alphacephei.com/vosk/models/$NAME.zip"
unzip -q "$TMP/model.zip" -d "$TMP"
rm -rf "$DEST"
mkdir -p "$(dirname "$DEST")"
mv "$TMP/$NAME" "$DEST"
echo "$NAME" > "$DEST/uuid"
rm -rf "$TMP"
echo "Model ready in $DEST"
