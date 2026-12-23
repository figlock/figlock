#!/usr/bin/env bash
# Run the UI tests on one simulator, then retry once, without building, only what needs it (FIG-438):
# - tests that failed are run again on their own;
# - if the run broke off (the test runner was killed or crashed), every test that has not passed yet runs again.
#
# xcodebuild's own -retry-tests-on-failure re-ran the whole suite (17-21 minutes) after a single flaky failure.
# Each retry is reported as a warning, so a flaky test or a broken-off run stays visible instead of passing quietly.
#
# Usage: apps/ios/scripts/ui-test.sh <simulator-udid> [extra xcodebuild arguments for the first run, e.g. -only-testing:...]
set -euo pipefail

id=${1:?usage: ui-test.sh <simulator-udid> [xcodebuild arguments]}
shift
cd "$(dirname "$0")/.."

first=build/Logs/Test/ui-tests.xcresult
retry=build/Logs/Test/ui-tests-retry.xcresult
rm -rf "$first" "$retry"
mkdir -p build/Logs/Test

# Simulator clones that run the tests side by side. One by default: two, next to the Android emulator on the 16 GB
# CI Mac, made the run slower (32 min instead of 22) and overloaded the machine (FIG-439).
workers=${FIGLOCK_UI_TEST_WORKERS:-1}

run() {
  local action=$1 bundle=$2
  shift 2
  xcodebuild "$action" -project FigLock.xcodeproj -scheme FigLock -destination "platform=iOS Simulator,id=$id" \
    -derivedDataPath build -resultBundlePath "$bundle" \
    -parallel-testing-enabled "$([ "$workers" -gt 1 ] && echo YES || echo NO)" -parallel-testing-worker-count "$workers" \
    "$@"
}

# Sorts the test cases of a result bundle into lines "pass <id>", "fail <id>" and "system <name>". An <id> is
# FigLockUITests/<Class>/<method>, as -only-testing and -skip-testing take it. "system" is a failure that is not a
# test, such as the test runner being killed before it connected, after which the remaining tests never ran.
test_results() {
  xcrun xcresulttool get test-results tests --path "$1" | python3 -c '
import json, re, sys

def walk(node):
    if node.get("nodeType") == "Test Case":
        result = node.get("result")
        ident = node.get("nodeIdentifier", "").removesuffix("()")
        if re.fullmatch(r"[A-Za-z0-9_]+/test[A-Za-z0-9_]*", ident):
            if result == "Passed":
                print("pass FigLockUITests/" + ident)
            elif result == "Failed":
                print("fail FigLockUITests/" + ident)
        elif result == "Failed":
            print("system " + node.get("name", ident))
        return
    for child in node.get("children", []):
        walk(child)

for node in json.load(sys.stdin).get("testNodes", []):
    walk(node)
'
}

if run test "$first" "$@"; then
  exit 0
fi

if [ ! -f "$first/Info.plist" ]; then
  echo "::error::the UI test run ended without a result bundle (a build error?), so there is nothing to retry"
  exit 1
fi
results=$(test_results "$first")
args=()
if grep -q '^system ' <<< "$results"; then
  # The run broke off: retry every test that has not passed yet, still once.
  grep '^system ' <<< "$results" | cut -d' ' -f2- | while IFS= read -r what; do
    echo "::warning::the UI test run broke off ($what), retrying every test that has not passed"
  done
  # Keep the first run's own arguments (such as -only-testing) so the retry stays inside the same selection.
  args+=("$@")
  while IFS= read -r test; do
    [ -n "$test" ] && args+=("-skip-testing:$test")
  done <<< "$(grep '^pass ' <<< "$results" | cut -d' ' -f2- || true)"
else
  # Only the failed tests, which are inside the first run's selection already.
  failed=$(grep '^fail ' <<< "$results" | cut -d' ' -f2- | sort -u || true)
  if [ -z "$failed" ]; then
    echo "::error::the UI test run failed but no test case failed (a build error?), not retrying"
    exit 1
  fi
  while IFS= read -r test; do
    echo "::warning::retrying the flaky UI test $test"
    args+=("-only-testing:$test")
  done <<< "$failed"
fi

run test-without-building "$retry" ${args[@]+"${args[@]}"}
