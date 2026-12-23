#!/usr/bin/env bash
# Build the macOS AutoFill extension (ADR-0057, FIG-429) unsigned and put it at
# apps/desktop/src-tauri/autofill/FigLockAutoFill.appex, where `tauri.bundle.conf.json` bundles it into
# FigLock.app/Contents/PlugIns. scripts/sign-macos-app.sh signs it later with its provisioning profile.
#
# Usage: scripts/build-macos-autofill.sh [target]
#   target: universal-apple-darwin for both architectures; anything else builds for this machine only.
# Needs xcodegen and Xcode. The extension takes its version from the Cargo workspace, like the app.
set -euo pipefail

cd "$(dirname "$0")/.."
root=$(pwd)
target=${1:-}
version=$(awk -F'"' '/^\[workspace.package\]/ {p=1} p && /^version = / {print $2; exit}' Cargo.toml)
[ -n "$version" ] || { echo "could not read the workspace version from Cargo.toml" >&2; exit 1; }

archs=$(uname -m)
if [ "$target" = universal-apple-darwin ]; then
  archs="arm64 x86_64"
  export FIGLOCK_MAC_UNIVERSAL=1
  rustup target add aarch64-apple-darwin x86_64-apple-darwin
fi
apps/ios/scripts/build-xcframework.sh

cd apps/desktop/autofill
xcodegen generate --quiet
derived="$root/target/autofill-derived"
rm -rf "$derived"
xcodebuild -project FigLockAutoFill.xcodeproj -scheme Extension -configuration Release \
  -derivedDataPath "$derived" ARCHS="$archs" ONLY_ACTIVE_ARCH=NO CODE_SIGNING_ALLOWED=NO \
  MARKETING_VERSION="$version" CURRENT_PROJECT_VERSION="$version" build

dest="$root/apps/desktop/src-tauri/autofill"
rm -rf "$dest" && mkdir -p "$dest"
ditto "$derived/Build/Products/Release/FigLockAutoFill.appex" "$dest/FigLockAutoFill.appex"
echo "built $dest/FigLockAutoFill.appex ($(lipo -archs "$dest/FigLockAutoFill.appex/Contents/MacOS/FigLockAutoFill"))"
