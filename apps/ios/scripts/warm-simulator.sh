#!/usr/bin/env bash
# Boot a simulator and wait until it is really ready, so the first UI test does not pay for a cold start.
# On the CI runner the first launch after a cold boot is slow enough that the accessibility server is not up when
# a test asks for it (DTServiceHubClient "failed to bless service hub", kAXErrorServerNotFound), and one test
# times out at random. Usage: warm-simulator.sh <simulator id>. Safe to run on an already booted device.
set -euo pipefail

device="${1:?usage: warm-simulator.sh <simulator id>}"

xcrun simctl boot "$device" 2>/dev/null || true
# Blocks until SpringBoard and the data migration are done, not only until the device state says Booted.
xcrun simctl bootstatus "$device" -b >/dev/null
# Prove the device answers commands and let background launchd jobs settle.
xcrun simctl spawn "$device" launchctl print system >/dev/null
sleep 10
echo "simulator $device is warm"
