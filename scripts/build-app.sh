#!/bin/bash
# Builds 7-Zip.app and 7-Zip-<version>-arm64.dmg (run on macOS, Apple Silicon target).
# Usage: scripts/build-app.sh <path-to-7zz> <app-version> <7zip-version>
set -euo pipefail
cd "$(dirname "$0")/.."

SZ="$1"; VERSION="${2:-1.0.0}"; SZVERSION="${3:-}"
OUT=build
APP="$OUT/7-Zip.app"
rm -rf "$OUT"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"

SDK="$(xcrun --sdk macosx --show-sdk-path)"
xcrun swiftc -O -parse-as-library -sdk "$SDK" -target arm64-apple-macos13.0 \
  -o "$APP/Contents/MacOS/7-Zip" Sources/*.swift

cp "$SZ" "$APP/Contents/MacOS/7zz"
chmod 755 "$APP/Contents/MacOS/7zz"
cp -R Resources/*.lproj "$APP/Contents/Resources/"
if [ -n "${LICENSE_FILE:-}" ]; then cp "$LICENSE_FILE" "$APP/Contents/Resources/7-Zip-License.txt"; fi

sed -e "s/__VERSION__/$VERSION/" -e "s/__BUILD__/${GITHUB_RUN_NUMBER:-1}/" -e "s/__SZVERSION__/$SZVERSION/" \
  Info.plist > "$APP/Contents/Info.plist"
plutil -lint "$APP/Contents/Info.plist"

# Icon
ICONSET="$OUT/AppIcon.iconset"
mkdir -p "$ICONSET"
for s in 16 32 128 256 512; do
  sips -z $s $s Resources/AppIcon.png --out "$ICONSET/icon_${s}x${s}.png" >/dev/null
  d=$((s * 2))
  sips -z $d $d Resources/AppIcon.png --out "$ICONSET/icon_${s}x${s}@2x.png" >/dev/null
done
iconutil -c icns "$ICONSET" -o "$APP/Contents/Resources/AppIcon.icns"
rm -rf "$ICONSET"

# Ad-hoc signature (no Apple Developer ID)
codesign --force --options runtime --sign - "$APP/Contents/MacOS/7zz"
codesign --force --options runtime --sign - "$APP"
codesign --verify --verbose "$APP"

# DMG: app + shortcut to /Applications
STAGE="$OUT/dmg"
mkdir -p "$STAGE"
cp -R "$APP" "$STAGE/"
ln -s /Applications "$STAGE/Applications"
DMG="$OUT/7-Zip-$VERSION-arm64.dmg"
hdiutil create -volname "7-Zip" -srcfolder "$STAGE" -ov -format UDZO "$DMG"
rm -rf "$STAGE"
shasum -a 256 "$DMG" | tee "$DMG.sha256"
echo "Built $DMG"
