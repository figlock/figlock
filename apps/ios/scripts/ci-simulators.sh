#!/usr/bin/env bash
# Give this CI runner its own iPhone and iPad simulators, and print them as SIMULATOR_ID and SIMULATOR_ID_IPAD lines
# for $GITHUB_ENV (FIG-447).
#
# The self-hosted Mac runs two runners side by side, and simulators belong to the user, not to a runner's home: both
# runners found the same "iPhone 17", so when two iOS jobs overlapped, one job's tests killed the other's ("Test
# crashed with signal kill before establishing connection"). Each runner now tests on simulators named after it,
# made the first time from the device simulator-id.sh would pick (same model, same iOS), and reused after that.
# A runner's simulator that no longer works (an Xcode update removed its iOS) is deleted and made again.
#
# Usage: apps/ios/scripts/ci-simulators.sh >> "$GITHUB_ENV". Needs RUNNER_NAME (set by GitHub Actions).
set -euo pipefail

runner="${RUNNER_NAME:?RUNNER_NAME is not set: this is for a CI runner}"
here="$(cd "$(dirname "$0")" && pwd)"

# The runner's own simulator for one family, made from the one simulator-id.sh picks when it is missing.
own() {
  local family=$1 name base
  name="FigLock CI ${runner##*-} $([ "$family" = ipad ] && echo iPad || echo iPhone)"
  base="$(SIMULATOR_ID='' SIMULATOR_ID_IPAD='' "$here/simulator-id.sh" "$family")"
  xcrun simctl list devices -j | python3 -c '
import json, sys

name, base = sys.argv[1], sys.argv[2]
devices = [(runtime, d) for runtime, ds in json.load(sys.stdin)["devices"].items() for d in ds]
mine = [(runtime, d) for runtime, d in devices if d["name"] == name]
template = next((runtime, d) for runtime, d in devices if d["udid"] == base)
working = [d for runtime, d in mine if d.get("isAvailable") and runtime == template[0]]
for runtime, d in mine:
    if d not in working[:1]:
        print("delete", d["udid"])
if working:
    print("use", working[0]["udid"])
else:
    print("create", template[1]["deviceTypeIdentifier"], template[0])
' "$name" "$base" | while read -r action a b; do
    case "$action" in
      delete) xcrun simctl delete "$a" >&2 ;;
      use) echo "$a" ;;
      create) xcrun simctl create "$name" "$a" "$b" ;;
    esac
  done
}

iphone="$(own iphone)"
ipad="$(own ipad)"
echo "SIMULATOR_ID=$iphone"
echo "SIMULATOR_ID_IPAD=$ipad"
