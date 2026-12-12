// SPDX-License-Identifier: GPL-3.0-only
// JNI bridge to whisper.cpp for helium314.keyboard.latin.voice.WhisperNative.
// The text comes back exactly as whisper writes it, as UTF-8 bytes (NewStringUTF can't take emoji).
#include <jni.h>
#include <atomic>
#include <string>
#include "whisper.h"

namespace {
struct Engine {
    whisper_context *ctx;
    std::atomic<bool> abort{false};
};

void quiet(enum ggml_log_level, const char *, void *) {}

bool aborted(void *data) {
    return static_cast<Engine *>(data)->abort.load();
}
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_helium314_keyboard_latin_voice_WhisperNative_nativeInit(JNIEnv *env, jclass, jstring path) {
    whisper_log_set(quiet, nullptr);
    const char *p = env->GetStringUTFChars(path, nullptr);
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(p, params);
    env->ReleaseStringUTFChars(path, p);
    if (ctx == nullptr) return 0;
    auto *engine = new Engine();
    engine->ctx = ctx;
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT jbyteArray JNICALL
Java_helium314_keyboard_latin_voice_WhisperNative_nativeTranscribe(JNIEnv *env, jclass, jlong handle, jfloatArray samples,
                                                                  jstring language, jstring prompt, jint threads) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr) return nullptr;
    engine->abort = false;
    const char *lang = env->GetStringUTFChars(language, nullptr);
    const char *initial = env->GetStringUTFChars(prompt, nullptr);
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads;
    params.translate = false;
    params.no_context = true;
    params.no_timestamps = true;
    params.single_segment = false;
    params.print_special = false;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.language = lang;
    params.detect_language = false;
    params.initial_prompt = initial[0] == 0 ? nullptr : initial;
    params.suppress_blank = true;
    params.suppress_nst = true; // [music] and similar, not words
    params.abort_callback = aborted;
    params.abort_callback_user_data = engine;

    jsize n = env->GetArrayLength(samples);
    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    int result = whisper_full(engine->ctx, params, data, n);
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    env->ReleaseStringUTFChars(language, lang);
    env->ReleaseStringUTFChars(prompt, initial);
    if (result != 0 || engine->abort) return nullptr;

    std::string text;
    int segments = whisper_full_n_segments(engine->ctx);
    for (int i = 0; i < segments; i++) text += whisper_full_get_segment_text(engine->ctx, i);
    jbyteArray out = env->NewByteArray(static_cast<jsize>(text.size()));
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte *>(text.data()));
    return out;
}

JNIEXPORT void JNICALL
Java_helium314_keyboard_latin_voice_WhisperNative_nativeAbort(JNIEnv *, jclass, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine != nullptr) engine->abort = true;
}

JNIEXPORT void JNICALL
Java_helium314_keyboard_latin_voice_WhisperNative_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr) return;
    whisper_free(engine->ctx);
    delete engine;
}

}
