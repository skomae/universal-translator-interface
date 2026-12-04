# Builds libbergamot_translator.so for Android from the browsermt/bergamot-translator
# source tree (which vendors marian-dev, ssplit-cpp, sentencepiece, ruy, simd_utils).
#
# Configured by build-android.sh, not by Gradle: a Gradle build must never
# recompile Marian. Usage (see build-android.sh for the full driver):
#
#   cmake -S android/native -B <out> -G Ninja \
#     -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake \
#     -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
#     -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release \
#     -DBERGAMOT_SOURCE_DIR=<checked-out bergamot-translator> \
#     -DGIT_SUBMODULE=OFF
#   ninja -C <out> bergamot_translator
#
cmake_minimum_required(VERSION 3.22)
project(libbergamot_translator C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT BERGAMOT_SOURCE_DIR)
  message(FATAL_ERROR "BERGAMOT_SOURCE_DIR must point at a browsermt/bergamot-translator checkout")
endif()

# ---------------------------------------------------------------------------
# Marian / bergamot build switches for a CPU-only, static, MKL-free Android
# build. Set as CACHE FORCE so they take effect before the subdirectories run
# and override the upstream defaults (MKL is x86-only; CUDA is off; we only
# want the libraries, not the CLI/training executables).
# ---------------------------------------------------------------------------
set(COMPILE_CUDA OFF CACHE BOOL "" FORCE)
set(USE_MKL OFF CACHE BOOL "" FORCE)
set(USE_FBGEMM OFF CACHE BOOL "" FORCE)
set(USE_NCCL OFF CACHE BOOL "" FORCE)
set(USE_MPI OFF CACHE BOOL "" FORCE)
set(USE_STATIC_LIBS ON CACHE BOOL "" FORCE)
set(COMPILE_LIBRARY_ONLY ON CACHE BOOL "" FORCE)
set(COMPILE_TESTS OFF CACHE BOOL "" FORCE)
set(COMPILE_UNIT_TESTS OFF CACHE BOOL "" FORCE)
set(COMPILE_EXAMPLES OFF CACHE BOOL "" FORCE)
set(COMPILE_SERVER OFF CACHE BOOL "" FORCE)
set(USE_SENTENCEPIECE ON CACHE BOOL "" FORCE)
set(USE_WASM_COMPATIBLE_SOURCE OFF CACHE BOOL "" FORCE)
set(USE_ONNX_SGEMM OFF CACHE BOOL "" FORCE)
set(COMPILE_WITHOUT_EXCEPTIONS OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_SHARED OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "" FORCE)
set(USE_TCMALLOC OFF CACHE BOOL "" FORCE)
set(SSPLIT_USE_INTERNAL_PCRE2 ON CACHE BOOL "" FORCE)
set(SSPLIT_COMPILE_LIBRARY_ONLY ON CACHE BOOL "" FORCE)
# Marian derives -march=${BUILD_ARCH} and, for BUILD_ARCH=native, runs an SSE
# intrinsic probe that leaks -msse2 (invalid for aarch64) into every target.
# Pin the ARMv8-A baseline instead (build-android.sh overrides per ABI).
set(BUILD_ARCH armv8-a CACHE STRING "Marian CPU target" FORCE)
# bergamot's root CMakeLists runs `git submodule update --init --recursive` if
# this is ON; submodules are prepared by build-android.sh, so disable it.
set(GIT_SUBMODULE OFF CACHE BOOL "" FORCE)

# EXCLUDE_FROM_ALL: only what the shared lib links gets built -- not the CLI
# app, not the tests.
add_subdirectory(${BERGAMOT_SOURCE_DIR} bergamot EXCLUDE_FROM_ALL)

# pathie-cpp calls iconv, which bionic only provides from API 28; we target
# android-26. Assume UTF-8 filesystems (true on Android) and let the weak iconv
# references resolve to our iconv_shim.c at link time.
target_compile_definitions(pathie-cpp PRIVATE
  PATHIE_ASSUME_UTF8_ON_UNIX
  __ANDROID_UNAVAILABLE_SYMBOLS_ARE_WEAK__)

add_library(bergamot_translator SHARED bergamot_translator.cpp iconv_shim.c)

# bergamot-translator (static) transitively links marian + ssplit and, via
# bergamot's 3rd_party/CMakeLists.txt, propagates marian's include dirs,
# compile definitions (ARM/FMA/SSE etc.) and compile options
# (-flax-vector-conversions) to everything that links it.
target_link_libraries(bergamot_translator PRIVATE bergamot-translator)

# Static libc++ (ANDROID_STL=c++_static) so the .so depends only on Android
# system libs; drop unused sections to keep the artifact lean.
target_link_options(bergamot_translator PRIVATE
  -Wl,--gc-sections
  -Wl,--exclude-libs,ALL
  -Wl,-z,max-page-size=16384)
