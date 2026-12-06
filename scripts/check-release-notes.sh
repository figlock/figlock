#!/usr/bin/env bash
# Release gate for the user-facing notes (FIG-348).
#
# Usage: scripts/check-release-notes.sh <version> [--plain <out-file>]
#
# Fails unless release-notes/<version>.md exists and has at least one bullet under "## New" or "## Fixed", and
# no more than 6 bullets, so the "FigLock is now <version>" card stays short. With --plain, also writes the
# notes as plain text for the update manifest ("New" and "Fixed" lines, then "- " bullets).
set -euo pipefail

version=${1:?usage: check-release-notes.sh <version> [--plain <out-file>]}
here=$(cd "$(dirname "$0")/.." && pwd)
dir=${FIGLOCK_RELEASE_NOTES_DIR:-"$here/release-notes"}
file="$dir/$version.md"
[ "${2:-}" = "--plain" ] && plain=${3:?--plain needs an output file} || plain=

[ -f "$file" ] || {
  echo "check-release-notes: $file is missing. Write the notes for $version (see release-notes/README.md)." >&2
  exit 1
}

python3 - "$file" "$plain" << 'PY'
import re, sys

path, plain = sys.argv[1:3]
out, bullets, section = [], 0, None
for raw in open(path, encoding="utf-8").read().splitlines():
    line = raw.rstrip()
    m = re.match(r"^## (New|Fixed)\s*$", line)
    if m:
        section = m.group(1)
        out.append(("\n" if out else "") + section)
        continue
    if line.startswith("- ") and section:
        bullets += 1
        if "—" in line:
            sys.exit(f"check-release-notes: {path} uses an em dash, use a plain dash")
        out.append(line)
if bullets == 0:
    sys.exit(f"check-release-notes: {path} has no bullets under '## New' or '## Fixed'")
if bullets > 6:
    sys.exit(f"check-release-notes: {path} has {bullets} bullets, keep it to 6 or fewer")
if plain:
    open(plain, "w", encoding="utf-8").write("\n".join(out) + "\n")
PY
