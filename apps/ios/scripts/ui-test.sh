#!/usr/bin/env bash
# Run the UI tests on one simulator, then retry only the tests that failed, once (FIG-438).
#
# xcodebuild's own -retry-tests-on-failure re-ran the whole suite (17-21 minutes) after a single flaky failure
# or a test-runner restart. Here a retry runs just the failed tests again, without building, and each one is
# reported as a warning so a flaky test stays visible instead of passing quietly.
#
# Usage: apps/ios/scripts/ui-test.sh <simulator-udid> [extra xcodebuild arguments for the first run, e.g. -only-testing:...]
set -euo pipefail

id=${1:?usage: ui-test.sh <simulator-udid> [xcodebuild arguments]}
shift
cd "$(dirname "$0")/.."

first=build/ui-tests.xcresult
retry=build/ui-tests-retry.xcresult
rm -rf "$first" "$retry"

run() {
  local action=$1 bundle=$2
  shift 2
  xcodebuild "$action" -project FigLock.xcodeproj -scheme FigLock -destination "platform=iOS Simulator,id=$id" \
    -derivedDataPath build -resultBundlePath "$bundle" "$@"
}

# Prints one -only-testing identifier (FigLockUITests/<Class>/<method>) per failed test case in a result bundle.
failed_tests() {
  xcrun xcresulttool get test-results tests --path "$1" | python3 -c '
import json, sys

def walk(node, parents):
    if node.get("nodeType") == "Test Case":
        if node.get("result") == "Failed":
            ident = node.get("nodeIdentifier", "").removesuffix("()")
            if "/" not in ident:
                ident = parents[-1] + "/" + ident
            print("FigLockUITests/" + ident)
        return
    for child in node.get("children", []):
        walk(child, parents + [node.get("name", "")])

for node in json.load(sys.stdin).get("testNodes", []):
    walk(node, [])
'
}

if run test "$first" "$@"; then
  exit 0
fi

if [ ! -f "$first/Info.plist" ]; then
  echo "::error::the UI test run ended without a result bundle (a build error?), so there is nothing to retry"
  exit 1
fi
failed=$(failed_tests "$first" | sort -u)
if [ -z "$failed" ]; then
  echo "::error::the UI test run failed but no test case failed (a build error or a crash before the tests), not retrying"
  exit 1
fi

args=()
while IFS= read -r test; do
  echo "::warning::retrying the flaky UI test $test"
  args+=("-only-testing:$test")
done <<< "$failed"

run test-without-building "$retry" "${args[@]}"
