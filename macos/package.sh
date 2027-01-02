#!/usr/bin/env bash
# Create a native .app and ZIP. This is ad-hoc signing, not Developer ID/notarization.
set -euo pipefail

if [[ $# != 3 ]]; then
  echo "Usage: bash macos/package.sh MAJOR.MINOR.PATCH arm64|x86_64 /absolute/new-output-directory" >&2
  exit 2
fi
version="$1"
arch="$2"
out="$3"
[[ "$version" =~ ^(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})$ ]]
IFS=. read -r major minor patch <<< "$version"
(( major <= 255 && minor <= 255 && (major + minor + patch) > 0 ))
[[ "$arch" == arm64 || "$arch" == x86_64 ]]
[[ "$(uname -s)" == Darwin && "$(uname -m)" == "$arch" ]]
[[ "$out" == /* && ! -e "$out" ]]
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
mkdir -p "$out"
out="$(cd "$out" && pwd -P)"

cd "$root/macos"
swift build -c release
bin="$(swift build -c release --show-bin-path)"
exe="$bin/CrossBatMac"
[[ -x "$exe" ]]
[[ "$(lipo -archs "$exe")" == "$arch" ]]
# No generated SwiftPM resource bundles are assumed. Do not silently omit new resources.
if compgen -G "$bin/*.bundle" >/dev/null; then
  echo "SwiftPM resources need explicit bundle layout support before packaging." >&2
  exit 1
fi
otool -L "$exe"

app="$out/CrossBat.app"
resources="$app/Contents/Resources"
mkdir -p "$app/Contents/MacOS" "$resources"
install -m 0755 "$exe" "$app/Contents/MacOS/CrossBatMac"
cp "$root/LICENSE" "$resources/LICENSE"
python3 - "$root/macos/Assets/Info.plist" "$app/Contents/Info.plist" "$version" <<'PY'
import plistlib
import sys
src, dst, version = sys.argv[1:]
with open(src, "rb") as f:
    p = plistlib.load(f)
p["CFBundleShortVersionString"] = version
p["CFBundleVersion"] = version
with open(dst, "wb") as f:
    plistlib.dump(p, f, fmt=plistlib.FMT_XML)
PY
plutil -lint "$app/Contents/Info.plist"

# Construct a macOS icon from the existing, unmodified square PNG.
icon="$root/macos/Assets/CrossBat.png"
test -s "$icon"
cp "$icon" "$resources/CrossBat.png"
iconset="$out/CrossBat.iconset"
mkdir "$iconset"
for n in 16 32 128 256 512; do
  sips -z "$n" "$n" "$icon" --out "$iconset/icon_${n}x${n}.png" >/dev/null
  double=$((n * 2))
  sips -z "$double" "$double" "$icon" --out "$iconset/icon_${n}x${n}@2x.png" >/dev/null
done
iconutil -c icns "$iconset" -o "$resources/CrossBat.icns"
test -s "$resources/CrossBat.icns"

# Retain Gatekeeper policy. The ad-hoc signature provides bundle integrity
# checks but does not establish the developer's identity or notarization.
codesign --force --sign - --timestamp=none "$app"
codesign --verify --strict --verbose=2 "$app"
zip="$out/CrossBat-macOS-$arch.zip"
ditto -c -k --sequesterRsrc --keepParent "$app" "$zip"
test -s "$zip"
mkdir "$out/verify"
ditto -x -k "$zip" "$out/verify"
codesign --verify --strict --verbose=2 "$out/verify/CrossBat.app"
[[ "$(lipo -archs "$out/verify/CrossBat.app/Contents/MacOS/CrossBatMac")" == "$arch" ]]
python3 - "$zip" <<'PY'
import zipfile, sys
with zipfile.ZipFile(sys.argv[1]) as z:
    assert z.testzip() is None
PY

# Primary drag-and-drop distribution. A failed image or verification blocks publication.
mkdir "$out/dmg-source"
ditto "$app" "$out/dmg-source/CrossBat.app"
ln -s /Applications "$out/dmg-source/Applications"
dmg="$out/CrossBat-macOS-$arch.dmg"
hdiutil create -quiet -format UDZO -volname CrossBat -srcfolder "$out/dmg-source" "$dmg"
test -s "$dmg"
hdiutil verify "$dmg"
mount="$out/dmg-verify"
mkdir "$mount"
hdiutil attach -readonly -nobrowse -mountpoint "$mount" "$dmg" >/dev/null
trap 'hdiutil detach "$mount" >/dev/null' EXIT
[[ "$(readlink "$mount/Applications")" == /Applications ]]
codesign --verify --strict --verbose=2 "$mount/CrossBat.app"
[[ "$(lipo -archs "$mount/CrossBat.app/Contents/MacOS/CrossBatMac")" == "$arch" ]]
cmp "$mount/CrossBat.app/Contents/Info.plist" "$app/Contents/Info.plist"
hdiutil detach "$mount" >/dev/null
trap - EXIT
zipbytes="$(stat -f%z "$zip")"
dmgbytes="$(stat -f%z "$dmg")"
printf 'DMG bytes: %s; ZIP bytes: %s\n' "$dmgbytes" "$zipbytes"
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  printf '### macOS %s\n\nDMG: %s bytes; ZIP: %s bytes; ad-hoc signed, not notarized.\n' "$arch" "$dmgbytes" "$zipbytes" >> "$GITHUB_STEP_SUMMARY"
fi
