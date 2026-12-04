#!/usr/bin/env bash
#
# Builds libbergamot_translator.so (Mozilla Bergamot + Marian NMT) for Android,
# statically linked behind the JNI wrapper in bergamot_translator.cpp, and drops
# it into android/app/src/main/jniLibs/<abi>/.
#
# Reproducible from this directory + the pinned bergamot-translator commit
# (submodules are fetched by this script). The build output is committed under
# jniLibs/, but the fetched source and intermediate objects live in a cache dir
# outside the repo.
#
# Usage:  android/native/build-android.sh [abi ...]      (default: arm64-v8a)
#
# Requires: Android SDK + NDK (see README.md), git, and a working network
# connection for the initial source fetch.
#
set -euo pipefail

# browsermt/bergamot-translator commit this was built from (archived upstream).
BERGAMOT_COMMIT="9271618ebbdc5d21ac4dc4df9e72beb7ce644774"
MIN_SDK=26
if [ "$#" -gt 0 ]; then ABIS=("$@"); else ABIS=("arm64-v8a"); fi

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$HERE/../.." && pwd)"
CACHE="${BERGAMOT_BUILD_CACHE:-$HOME/.cache/bergamot-android}"
WORK="$CACHE/work"
SRC="$WORK/src"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
NDK_VERSION="${BERGAMOT_NDK_VERSION:-30.0.16248370}"
NDK="$SDK/ndk/$NDK_VERSION"
# SDK-bundled CMake 3.22 avoids CMake>=4's minimum-version rejection of the
# older vendored projects (sentencepiece/ruy/cpuinfo declare cmake_minimum_required < 3.5).
CMAKE="${BERGAMOT_CMAKE:-$SDK/cmake/3.22.1/bin/cmake}"
NINJA="${BERGAMOT_NINJA:-$SDK/cmake/3.22.1/bin/ninja}"
STRIP="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-strip"

[ -x "$CMAKE" ] || { echo "Missing $CMAKE" >&2; exit 1; }
[ -x "$NINJA" ] || { echo "Missing $NINJA" >&2; exit 1; }
[ -d "$NDK" ] || { echo "Missing NDK $NDK" >&2; exit 1; }

# ---------------------------------------------------------------------------
# Fetch bergamot-translator at the pinned commit + the submodules a CPU-only
# ARM build needs. Skipped submodules are marked `update none` so Marian's
# unconditional `git submodule update --init --recursive --no-fetch` (run from
# its own CMakeLists during configure) leaves them alone.
# ---------------------------------------------------------------------------
mkdir -p "$WORK"
if [ ! -d "$SRC/.git" ]; then
  git clone --depth 1 https://github.com/browsermt/bergamot-translator.git "$SRC"
fi
if [ "$(git -C "$SRC" rev-parse HEAD 2>/dev/null)" != "$BERGAMOT_COMMIT" ]; then
  git -C "$SRC" fetch --depth 1 origin "$BERGAMOT_COMMIT"
  git -C "$SRC" checkout --quiet "$BERGAMOT_COMMIT"
fi

git -C "$SRC" config submodule.3rd_party/pybind11.update none
git -C "$SRC" config submodule.bergamot-translator-tests.update none
git -C "$SRC" submodule update --init --depth 1 -- 3rd_party/marian-dev 3rd_party/ssplit-cpp

for unused in examples regression-tests src/3rd_party/fbgemm src/3rd_party/nccl \
              src/3rd_party/onnxjs src/3rd_party/simple-websocket-server; do
  git -C "$SRC/3rd_party/marian-dev" config "submodule.$unused.update" none
done
git -C "$SRC/3rd_party/marian-dev" submodule update --init --depth 1 -- \
  src/3rd_party/sentencepiece src/3rd_party/intgemm src/3rd_party/ruy src/3rd_party/simd_utils
git -C "$SRC/3rd_party/marian-dev/src/3rd_party/ruy" config submodule.third_party/googletest.update none
git -C "$SRC/3rd_party/marian-dev/src/3rd_party/ruy" submodule update --init --depth 1 -- third_party/cpuinfo

# NDK's clang rejects a constexpr cast of -1 into sentencepiece's ScriptType
# enum (older compilers only warned). It's trainer code a phone never runs, but
# Marian links the trainer library, so it must compile.
SENTENCEPIECE="$SRC/3rd_party/marian-dev/src/3rd_party/sentencepiece"
if ! git -C "$SENTENCEPIECE" apply --reverse --check "$HERE/patches/sentencepiece-constexpr-enum.patch" 2>/dev/null; then
  git -C "$SENTENCEPIECE" apply "$HERE/patches/sentencepiece-constexpr-enum.patch"
fi

for ABI in "${ABIS[@]}"; do
  OUT="$WORK/out-$ABI"
  case "$ABI" in
    arm64-v8a)    BUILD_ARCH=armv8-a ;;
    armeabi-v7a)  BUILD_ARCH=armv7-a ;;
    x86_64)       BUILD_ARCH=x86-64 ;;
    *) echo "No Marian target for $ABI" >&2; exit 1 ;;
  esac

  "$CMAKE" -S "$HERE" -B "$OUT" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$NINJA" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM="android-$MIN_SDK" \
    -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release \
    -DBERGAMOT_SOURCE_DIR="$SRC" \
    -DBUILD_ARCH="$BUILD_ARCH"

  "$NINJA" -C "$OUT" -j "${BERGAMOT_JOBS:-8}" bergamot_translator

  DEST="$REPO_ROOT/android/app/src/main/jniLibs/$ABI"
  mkdir -p "$DEST"
  "$STRIP" --strip-unneeded -o "$DEST/libbergamot_translator.so" "$OUT/libbergamot_translator.so"
  echo "-> $DEST/libbergamot_translator.so ($(du -h "$DEST/libbergamot_translator.so" | cut -f1))"
done
