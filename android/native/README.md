# Bergamot (Marian) native library — Android arm64-v8a

`libbergamot_translator.so` is the offline zh↔en translation engine behind
`com.voicepad.app.BergamotTranslator`. It is built from the (archived) upstream
`browsermt/bergamot-translator` source, statically linking Marian, sentencepiece,
ruy and ssplit-cpp behind a small JNI wrapper.

## Why the wrapper is shaped this way (the concurrency bug)

Bergamot's `Logger` (`src/translator/logging.h`) registers Marian's spdlog
loggers — including one named `General` — in its constructor and drops them in
its destructor. Every `Service`/`AsyncService` owns one. The old pre-built `.so`
constructed a new `AsyncService` on every native call, so two overlapping
translations (rapid speech → concurrent turns) created two live services and the
second constructor threw `logger with name 'General' already exists`. A
sequential probe never sees it.

`bergamot_translator.cpp` therefore:

- creates the `AsyncService` **once**, process-wide, guarded by a `std::mutex`
  (`if (!g_service) g_service.reset(new AsyncService(c))`, `c.numWorkers = 1`),
  and serializes all translation under that same mutex;
- caches one `TranslationModel` per config-YAML path in a static `std::map`
  (`createCompatibleModel(parseOptionsFromFilePath(path))`, lazily);
- returns the result via a `thread_local std::string` (its `c_str()`), never a
  stack local;
- resolves the async translate callback with `std::promise`/`std::future`, then
  copies `response.target.text` into the thread-local string;
- catches `std::exception` in the JNI function and rethrows as
  `java/lang/RuntimeException` so the Kotlin side (which already wraps the call
  in `try/catch`) degrades gracefully.

The JNI entry point is
`Java_com_voicepad_app_BergamotTranslator_nativeTranslate(JNIEnv*, jobject, jstring, jstring)`.

## Files

- `bergamot_translator.cpp` — the JNI wrapper (the only source we wrote).
- `iconv_shim.c` — identity UTF-8 stand-ins for `iconv_*` (bionic only has
  iconv from API 28; we target 26; pathie-cpp still references the symbols).
- `CMakeLists.txt` — pins all Marian/bergamot build switches and links the `.so`.
- `patches/sentencepiece-constexpr-enum.patch` — fixes an NDK clang rejection of
  a `constexpr` enum cast in sentencepiece trainer code.
- `build-android.sh` — the reproducible build driver.

## Building (arm64-v8a)

Prereqs (all auto-detected, overridable via env vars):

- Android SDK, `NDK 30.0.16248370` (any recent NDK should work), with the
  SDK-bundled **CMake 3.22.1** + ninja (CMake ≥ 4 rejects the old vendored
  projects' `cmake_minimum_required`).
- `git`, network access for the one-time source fetch.

```sh
cd android/native
./build-android.sh            # -> android/app/src/main/jniLibs/arm64-v8a/libbergamot_translator.so
```

The fetched source and object files go to `~/.cache/bergamot-android/`
(override with `BERGAMOT_BUILD_CACHE`). The resulting `.so` is stripped
(`llvm-strip --strip-unneeded`) and committed under `jniLibs/`.

### Pinned versions

| Component          | Commit                                    |
|--------------------|-------------------------------------------|
| bergamot-translator| `9271618ebbdc5d21ac4dc4df9e72beb7ce644774` |
| marian-dev         | `2781d735d4a10dca876d61be587afdab2726293c` |
| ssplit-cpp         | `a311f9865ade34db1e8e080e6cc146f55dafb067` |
| sentencepiece      | `ae41b7740d7006596bb9257e83340b2620db9d00` |
| intgemm            | `f7401513da71758dacce52fed1c7855549abee59` |
| ruy                | `2d950b3bfa7ebfbe7a97ecb44b1cc4da5ac1d6f0` |
| simd_utils         | `d0793d86aea9036a5bc77b9ca7791dff024168ca` |

(The nested pins are read from the parents' gitlinks by `submodule update`;
listed here for reference.)

### Key CMake flags

```
-DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static
-DCMAKE_BUILD_TYPE=Release -DBUILD_ARCH=armv8-a
-DCOMPILE_CUDA=OFF -DUSE_MKL=OFF -DUSE_STATIC_LIBS=ON -DCOMPILE_LIBRARY_ONLY=ON
-DUSE_SENTENCEPIECE=ON -DSSPLIT_USE_INTERNAL_PCRE2=ON -DGIT_SUBMODULE=OFF
```

Marian uses **ruy** (with its `cpuinfo` submodule) and the `simd_utils` NEON
shims for gemm on ARM; `intgemm` is the x86 path and is fetched but unused for
arm64. MKL is x86-only and is disabled.

## Verifying the artifact

```sh
NDK=$HOME/Library/Android/sdk/ndk/30.0.16248370/toolchains/llvm/prebuilt/darwin-x86_64/bin
$NDK/llvm-nm -D android/app/src/main/jniLibs/arm64-v8a/libbergamot_translator.so \
  | grep Java_com_voicepad_app_BergamotTranslator_nativeTranslate
$NDK/llvm-readelf -d android/app/src/main/jniLibs/arm64-v8a/libbergamot_translator.so \
  | grep NEEDED
```

The `NEEDED` list must contain only Android system libs
(`libandroid`, `libdl`, `liblog`, `libm`, `libc`) — libc++ is statically linked
(`ANDROID_STL=c++_static`), so no `libc++_shared.so` is required.
