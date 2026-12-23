#!/usr/bin/env bash
# Cross-compile figlock-ffi for iPhone (device and simulator) and Apple silicon Macs, generate the Swift bindings from the built
# library, and package the static libraries as Shared/Frameworks/FigLockFFI.xcframework. Nothing generated is
# committed (see apps/ios/.gitignore). Run from anywhere: `just ios-xcframework`.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
shared="$root/apps/ios/Shared"
profile="${PROFILE:-release}"
out="$root/target/ios-xcframework"
targets=(aarch64-apple-ios aarch64-apple-ios-sim aarch64-apple-darwin)
# The release build of the Mac app is universal, so its AutoFill extension needs an Intel slice as well. Off by
# default: the iPhone work and its CI do not need it.
[ "${FIGLOCK_MAC_UNIVERSAL:-}" = 1 ] && targets+=(x86_64-apple-darwin)
# Keep the deployment target in step with project.yml.
export IPHONEOS_DEPLOYMENT_TARGET="${IPHONEOS_DEPLOYMENT_TARGET:-18.0}"
# The Mac AutoFill extension (ADR-0057) uses the same package; keep this in step with apps/desktop/autofill/project.yml.
export MACOSX_DEPLOYMENT_TARGET="${MACOSX_DEPLOYMENT_TARGET:-14.0}"

cd "$root"
flags=()
[ "$profile" = release ] && flags+=(--release)

for t in "${targets[@]}"; do
  cargo build -p figlock-ffi "${flags[@]}" --target "$t"
done

# The bindings come from the metadata in a library of the host, the same way the other platforms do it.
cargo build -p figlock-ffi --features bindgen
host_lib="$root/target/debug/libfiglock_ffi.dylib"
rm -rf "$out" && mkdir -p "$out/bindings" "$out/headers"
cargo run -q -p figlock-ffi --features bindgen --bin uniffi-bindgen -- \
  generate --library "$host_lib" --language swift --out-dir "$out/bindings"

# Swift source into the package; the C header and module map into the xcframework.
mkdir -p "$shared/Sources/FigLockFFI" "$shared/Frameworks"
cp "$out/bindings/figlock_ffi.swift" "$shared/Sources/FigLockFFI/figlock_ffi.swift"
cp "$out/bindings/figlock_ffiFFI.h" "$out/headers/"
cp "$out/bindings/figlock_ffiFFI.modulemap" "$out/headers/module.modulemap"

rm -rf "$shared/Frameworks/FigLockFFI.xcframework"
args=()
for t in "${targets[@]}"; do
  case "$t" in
    x86_64-apple-darwin) continue ;; # joined with the Apple silicon one below
    aarch64-apple-darwin)
      lib="$root/target/$t/$profile/libfiglock_ffi.a"
      if [ "${FIGLOCK_MAC_UNIVERSAL:-}" = 1 ]; then
        mkdir -p "$out/macos"
        lipo -create -output "$out/macos/libfiglock_ffi.a" "$lib" \
          "$root/target/x86_64-apple-darwin/$profile/libfiglock_ffi.a"
        lib="$out/macos/libfiglock_ffi.a"
      fi
      args+=(-library "$lib" -headers "$out/headers")
      ;;
    *) args+=(-library "$root/target/$t/$profile/libfiglock_ffi.a" -headers "$out/headers") ;;
  esac
done
xcodebuild -create-xcframework "${args[@]}" -output "$shared/Frameworks/FigLockFFI.xcframework"
echo "built $shared/Frameworks/FigLockFFI.xcframework"
