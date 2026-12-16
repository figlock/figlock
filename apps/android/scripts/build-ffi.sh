#!/usr/bin/env bash
# Cross-compile figlock-ffi for the Android ABIs with cargo-ndk and generate the Kotlin bindings from the built
# library (ADR-0055 decision 10). Nothing it writes is committed. Gradle runs it before every build
# (the `buildFfi` task); `just android-ffi` runs the same thing.
#
#   build-ffi.sh <jniLibs-out> <kotlin-out> [debug|release]
#
# Needs: cargo-ndk, the Rust targets aarch64-linux-android and x86_64-linux-android, and the Android NDK
# (ANDROID_NDK_HOME, or the newest one under ANDROID_HOME/ndk).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
jni_out="${1:?usage: build-ffi.sh <jniLibs-out> <kotlin-out> [debug|release]}"
kotlin_out="${2:?usage: build-ffi.sh <jniLibs-out> <kotlin-out> [debug|release]}"
profile="${3:-release}"
abis=(arm64-v8a x86_64)
# Keep in step with minSdk in app/build.gradle.kts.
min_sdk=33

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  ANDROID_NDK_HOME="$(ls -d "$sdk"/ndk/*/ 2>/dev/null | sort -V | tail -1 || true)"
  ANDROID_NDK_HOME="${ANDROID_NDK_HOME%/}"
fi
[ -d "${ANDROID_NDK_HOME:-}" ] || { echo "Android NDK not found: set ANDROID_NDK_HOME or install ndk;28.x" >&2; exit 1; }
export ANDROID_NDK_HOME
command -v cargo-ndk > /dev/null || { echo "cargo-ndk not found: cargo install cargo-ndk --locked" >&2; exit 1; }

cd "$root"
flags=()
[ "$profile" = release ] && flags+=(--release)

# 16 KB pages (Play requires it on current API levels). NDK r28 and newer already link this way; saying so
# keeps an older NDK from silently producing a 4 KB library. Checked below.
# Per target, so build scripts that run on the host keep their own linker flags.
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
export CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"

rm -rf "$jni_out" "$kotlin_out"
mkdir -p "$jni_out" "$kotlin_out"
targets=()
for abi in "${abis[@]}"; do targets+=(-t "$abi"); done
cargo ndk "${targets[@]}" -P "$min_sdk" -o "$jni_out" build -p figlock-ffi ${flags[@]+"${flags[@]}"}

readelf="$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-readelf | head -1)"
for abi in "${abis[@]}"; do
  lib="$jni_out/$abi/libfiglock_ffi.so"
  [ -f "$lib" ] || { echo "missing $lib" >&2; exit 1; }
  # Every LOAD segment must be aligned to at least 0x4000 (16 KB).
  while read -r align; do
    [ "$((align))" -ge 16384 ] || { echo "$lib is not 16 KB page aligned" >&2; exit 1; }
  done < <("$readelf" -lW "$lib" | awk '$1 == "LOAD" { print $NF }')
done

# The Kotlin comes from the metadata in the built library, so it always matches the core it was built with.
cargo run -q -p figlock-ffi --features bindgen --bin uniffi-bindgen -- \
  generate --library "$jni_out/${abis[0]}/libfiglock_ffi.so" --language kotlin --out-dir "$kotlin_out" \
  --no-format
echo "built figlock-ffi for ${abis[*]} into $jni_out, Kotlin bindings in $kotlin_out"
