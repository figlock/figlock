#!/usr/bin/env bash
# Put the Gradle distribution named in gradle-wrapper.properties where the wrapper looks for it, downloaded with
# curl, so the wrapper never has to download it itself (FIG-435, FIG-438).
#
# The distribution redirects to GitHub, whose download host resolves to several addresses. One of them does not
# answer from some networks. curl moves on to the next address; the wrapper's Java download keeps connecting to the
# first one, so its retries all time out. The wrapper still checks the pinned distributionSha256Sum when it unpacks.
#
# Usage: apps/android/scripts/fetch-gradle.sh   (GRADLE_USER_HOME defaults to ~/.gradle, as for Gradle)
set -euo pipefail

props="$(dirname "$0")/../gradle/wrapper/gradle-wrapper.properties"
url=$(sed -n 's/^distributionUrl=//p' "$props" | sed 's/\\:/:/g')
sum=$(sed -n 's/^distributionSha256Sum=//p' "$props")
[ -n "$url" ] && [ -n "$sum" ] || { echo "distributionUrl or distributionSha256Sum missing in $props" >&2; exit 1; }

# The wrapper's folder for a distribution: the URL's MD5 in base 36 (org.gradle.wrapper.PathAssembler).
hash=$(python3 -c '
import hashlib, sys
n = int(hashlib.md5(sys.argv[1].encode()).hexdigest(), 16)
digits = "0123456789abcdefghijklmnopqrstuvwxyz"
out = ""
while n:
    n, r = divmod(n, 36)
    out = digits[r] + out
print(out)
' "$url")
zip_name=$(basename "$url")
dir="${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/${zip_name%.zip}/$hash"

if [ -f "$dir/$zip_name.ok" ]; then
  echo "Gradle ${zip_name%.zip} is already unpacked in $dir"
  exit 0
fi

mkdir -p "$dir"
if [ -f "$dir/$zip_name" ] && [ "$(shasum -a 256 "$dir/$zip_name" | cut -d' ' -f1)" = "$sum" ]; then
  echo "Gradle $zip_name is already downloaded in $dir"
  exit 0
fi
tmp="$dir/$zip_name.curl"
curl -fsSL --retry 3 --connect-timeout 20 -o "$tmp" "$url"
got=$(shasum -a 256 "$tmp" | cut -d' ' -f1)
if [ "$got" != "$sum" ]; then
  rm -f "$tmp"
  echo "checksum mismatch for $url: got $got, expected $sum" >&2
  exit 1
fi
rm -f "$dir/$zip_name.part"
mv "$tmp" "$dir/$zip_name"
echo "fetched $zip_name into $dir; the wrapper unpacks it on its first run"
