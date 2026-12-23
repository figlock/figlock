#!/usr/bin/env bash
# Embed the two Developer ID provisioning profiles in the desktop app and its AutoFill extension and sign them
# inside out with the Developer ID Application certificate and hardened runtime (ADR-0057, FIG-429). The
# extension is signed first, then the app that contains it.
#
# Usage: scripts/sign-macos-autofill.sh <FigLock.app>
#
# Environment:
#   SIGN_IDENTITY       certificate name or SHA-1 in the keychain to sign with (required)
#   HOST_PROFILE        path to the Developer ID profile for com.figlock.desktop (required)
#   EXTENSION_PROFILE   path to the Developer ID profile for com.figlock.desktop.autofill (required)
#   SIGN_KEYCHAIN       keychain holding the certificate (optional)
#   SIGN_TIMESTAMP      "none" skips the Apple timestamp, for offline local tests (default: timestamp)
set -euo pipefail

app=${1:?usage: sign-macos-autofill.sh <FigLock.app>}
: "${SIGN_IDENTITY:?}" "${HOST_PROFILE:?}" "${EXTENSION_PROFILE:?}"

here=$(cd "$(dirname "$0")/../apps/desktop/autofill" && pwd)
appex="$app/Contents/PlugIns/FigLockAutoFill.appex"
[ -d "$appex" ] || { echo "no extension at $appex" >&2; exit 1; }

keychain_args=()
[ -n "${SIGN_KEYCHAIN:-}" ] && keychain_args=(--keychain "$SIGN_KEYCHAIN")
timestamp=--timestamp
[ "${SIGN_TIMESTAMP:-}" = none ] && timestamp=--timestamp=none

cp "$EXTENSION_PROFILE" "$appex/Contents/embedded.provisionprofile"
cp "$HOST_PROFILE" "$app/Contents/embedded.provisionprofile"

codesign --force "$timestamp" --options runtime ${keychain_args[@]+"${keychain_args[@]}"} \
  --entitlements "$here/Extension.entitlements" --sign "$SIGN_IDENTITY" "$appex"
codesign --force "$timestamp" --options runtime ${keychain_args[@]+"${keychain_args[@]}"} \
  --entitlements "$here/Host.entitlements" --sign "$SIGN_IDENTITY" "$app"
codesign --verify --strict --deep --verbose=2 "$app"
