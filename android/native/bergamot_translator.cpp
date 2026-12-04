// JNI bridge to Mozilla Bergamot (Marian NMT) for offline zh<->en translation.
//
// Binds the instance method
//   nativeTranslate(String modelConfigYamlPath, String inputText): String
// of the Kotlin class com.voicepad.app.BergamotTranslator (see
// android/app/src/main/java/com/voicepad/app/BergamotTranslator.kt). The
// mangled symbol is
//   Java_com_voicepad_app_BergamotTranslator_nativeTranslate
//
// Correctness note (the bug this wrapper exists to fix): Bergamot's `Logger`
// (src/translator/logging.h) registers Marian's spdlog loggers -- including one
// named "General" -- in its constructor and drops them in its destructor.
// Every Service / AsyncService owns one Logger. The previous wrapper built a
// fresh AsyncService on every native call, so two OVERLAPPING translations
// (rapid speech -> concurrent turns) created two live services and the second
// constructor threw `logger with name 'General' already exists`. A sequential
// probe never sees it. This wrapper therefore creates the AsyncService exactly
// once, process-wide, and serializes all translation under the same mutex.

#include <jni.h>

#include <exception>
#include <map>
#include <memory>
#include <mutex>
#include <string>

#include "common/logging.h"
#include "translator/parser.h"
#include "translator/response.h"
#include "translator/response_options.h"
#include "translator/service.h"
#include "translator/translation_model.h"

using marian::bergamot::AsyncService;
using marian::bergamot::Response;
using marian::bergamot::ResponseOptions;
using marian::bergamot::TranslationModel;

namespace {

// Guards g_service and g_models. All translation is serialized through it.
std::mutex g_mutex;

// Created once, process-wide. Never torn down and re-created, because a second
// live AsyncService would trip the spdlog "General already exists" error.
std::unique_ptr<AsyncService> g_service;

// One TranslationModel per config-YAML path (per language direction), created
// lazily on first use. Loading is expensive, so cache by path.
std::map<std::string, std::shared_ptr<TranslationModel>> g_models;

// The translated text is returned to JNI via this thread-local so the pointer
// handed back (c_str()) is valid after translateImpl returns. Never a stack
// local, which would dangle.
thread_local std::string g_result;

// Runs a single translation. Returns a pointer valid until the next call on
// this thread.
const char* translateImpl(const std::string& configPath, std::string text) {
  std::lock_guard<std::mutex> lock(g_mutex);

  if (!g_service) {
    // Marian aborts the process on an internal error by default. In this
    // embedder that would take the whole app down, so switch it to throwing a
    // MarianRuntimeException (a std::runtime_error) instead, which the JNI
    // wrapper catches and rethrows as a Java RuntimeException.
    marian::setThrowExceptionOnAbort(true);

    AsyncService::Config config;
    config.numWorkers = 1;  // single worker thread; requests serialize anyway
    config.cacheSize = 0;
    config.logger.level = "off";  // keep the registered loggers silent
    g_service.reset(new AsyncService(config));
  }

  auto& model = g_models[configPath];
  if (!model) {
    model = g_service->createCompatibleModel(
        marian::bergamot::parseOptionsFromFilePath(configPath));
  }

  // Resolve the async callback through a promise/future so the call blocks
  // until the worker thread delivers the Response.
  std::promise<Response> promise;
  auto future = promise.get_future();
  g_service->translate(
      model, std::move(text),
      [&promise](Response&& response) { promise.set_value(std::move(response)); },
      ResponseOptions());
  Response response = future.get();

  g_result = response.target.text;
  return g_result.c_str();
}

void throwJava(JNIEnv* env, const char* message) {
  jclass type = env->FindClass("java/lang/RuntimeException");
  if (type != nullptr) {
    env->ThrowNew(type, message);
  }
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_voicepad_app_BergamotTranslator_nativeTranslate(
    JNIEnv* env, jobject /*thiz*/, jstring modelConfigYamlPath,
    jstring inputText) {
  try {
    const char* pathChars = env->GetStringUTFChars(modelConfigYamlPath, nullptr);
    if (pathChars == nullptr) {
      return nullptr;  // OOM: a pending Java exception is already set.
    }
    const char* textChars = env->GetStringUTFChars(inputText, nullptr);
    if (textChars == nullptr) {
      env->ReleaseStringUTFChars(modelConfigYamlPath, pathChars);
      return nullptr;
    }

    const std::string path(pathChars);
    const std::string text(textChars);

    env->ReleaseStringUTFChars(inputText, textChars);
    env->ReleaseStringUTFChars(modelConfigYamlPath, pathChars);

    const char* result = translateImpl(path, text);
    return env->NewStringUTF(result);
  } catch (const std::exception& e) {
    // The Kotlin side already wraps this call in try/catch and degrades
    // gracefully; surface a clean RuntimeException so it can.
    throwJava(env, e.what());
    return nullptr;
  } catch (...) {
    throwJava(env, "Bergamot translation failed with a non-standard exception");
    return nullptr;
  }
}
