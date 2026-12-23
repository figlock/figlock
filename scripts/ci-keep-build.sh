#!/usr/bin/env bash
# Keep a build folder between CI runs on the self-hosted Mac (FIG-438, FIG-439).
#
# The checkout cleans the workspace, which threw every build away. This replaces <path> with a link to
# $HOME/ci-keep/<name>; each runner has its own home, so two runners never share (or wait on) one build. The kept
# folder starts over when it outgrows <max-gb>, so the disk cannot fill up run by run.
#
# Usage: scripts/ci-keep-build.sh <path-in-the-checkout> <name> <max-gb> [subfolder to empty each run ...]
#   e.g. scripts/ci-keep-build.sh apps/ios/build ios-build 12 Logs
set -euo pipefail

path=${1:?usage: ci-keep-build.sh <path> <name> <max-gb> [subfolders to empty]}
name=${2:?usage: ci-keep-build.sh <path> <name> <max-gb> [subfolders to empty]}
max_gb=${3:?usage: ci-keep-build.sh <path> <name> <max-gb> [subfolders to empty]}
shift 3

keep="$HOME/ci-keep/$name"
mkdir -p "$keep"
if [ "$(du -sk "$keep" | cut -f1)" -gt $((max_gb * 1024 * 1024)) ]; then
  echo "the kept $name build passed $max_gb GB, starting over"
  rm -rf "$keep" && mkdir -p "$keep"
fi
# Folders that hold one run's output only (logs, result bundles), so a failure's artifact shows this run alone.
for sub in "$@"; do
  rm -rf "${keep:?}/$sub"
done

mkdir -p "$(dirname "$path")"
rm -rf "$path"
ln -s "$keep" "$path"
echo "$path -> $keep ($(du -sh "$keep" | cut -f1))"
