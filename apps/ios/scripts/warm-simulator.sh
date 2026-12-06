#!/usr/bin/env bash
# Boot a simulator and wait until it is really ready, so the first test does not pay for a cold start.
# On the CI runner a cold simulator is flaky: the service hub fails to connect ("failed to bless service hub"),
# the accessibility server is missing (kAXErrorServerNotFound), or the device drops out right after it booted
# ("Process spawn via launchd failed because device is not booted"). A test then times out at random.
# This boots the device, proves it answers commands, and when it does not, shuts it down and tries again.
# Usage: warm-simulator.sh <simulator id>. Safe to run on an already booted device.
set -euo pipefail

device="${1:?usage: warm-simulator.sh <simulator id>}"
attempts=3

ready() {
  xcrun simctl boot "$device" 2>/dev/null || true
  # Blocks until SpringBoard and the data migration are done, not only until the state says Booted.
  xcrun simctl bootstatus "$device" -b >/dev/null 2>&1 || return 1
  # Prove the device answers commands; a device that dropped out after booting fails here.
  xcrun simctl spawn "$device" launchctl print system >/dev/null 2>&1 || return 1
}

for attempt in $(seq 1 "$attempts"); do
  if ready; then
    sleep 10 # let background launchd jobs settle
    # Check again: the drop-out can come a few seconds after boot.
    if xcrun simctl spawn "$device" launchctl print system >/dev/null 2>&1; then
      echo "simulator $device is warm (attempt $attempt)"
      exit 0
    fi
  fi
  echo "simulator $device was not ready (attempt $attempt of $attempts), restarting it" >&2
  xcrun simctl shutdown "$device" 2>/dev/null || true
  sleep 5
done

echo "simulator $device did not become ready after $attempts attempts" >&2
exit 1
