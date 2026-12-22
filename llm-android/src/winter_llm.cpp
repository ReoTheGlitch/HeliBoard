// SPDX-License-Identifier: GPL-3.0-only
// The local language model of the writing tools: load a GGUF model, write a reply to a prompt token by token, cancel, free.
// The prompt is formatted by the app (see LlmPrompts.kt), here it is only tokenized with its special tokens.
#include <jni.h>
#include <atomic>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "WinterLlm", __VA_ARGS__)
#else
#include <cstdio>
#define LOGW(...) do { fprintf(stderr, __VA_ARGS__); fputc('\n', stderr); } while (0)
#endif

namespace {

/** why the last reply ended, the same numbers as StopReason in LocalLlm.kt */
enum Stop { STOP_END = 0, STOP_LIMIT = 1, STOP_CANCELLED = 2, STOP_TOO_LONG = 3 };

struct Engine {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    int n_batch = 512;
    std::atomic<bool> cancelled{false};
    std::atomic<int> stop{STOP_END};
    std::mutex busy;
};

void quiet_log(ggml_log_level level, const char *text, void *) {
    if (level == GGML_LOG_LEVEL_WARN || level == GGML_LOG_LEVEL_ERROR) LOGW("%s", text);
}

bool abort_requested(void *data) {
    return static_cast<Engine *>(data)->cancelled.load();
}

void set_tokens(llama_batch_ext *batch, const llama_token *tokens, int n, llama_pos pos0) {
    llama_batch_ext_clear(batch);
    for (int i = 0; i < n; i++) {
        const int idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
        const llama_pos pos = pos0 + i;
        llama_batch_ext_set_pos(batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(batch, n - 1, true);
}

/** the length of the start of [s] that ends on a whole UTF-8 character */
size_t complete_utf8(const std::string &s) {
    size_t n = s.size();
    // look at most 3 bytes back for the start of an unfinished character
    for (size_t back = 1; back <= 3 && back <= n; back++) {
        unsigned char c = s[n - back];
        if ((c & 0xC0) == 0x80) continue; // continuation byte
        size_t len = (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : (c & 0xF8) == 0xF0 ? 4 : 1;
        return back < len ? n - back : n;
    }
    return n;
}

jbyteArray to_bytes(JNIEnv *env, const std::string &s) {
    jbyteArray array = env->NewByteArray((jsize) s.size());
    if (array != nullptr && !s.empty()) env->SetByteArrayRegion(array, 0, (jsize) s.size(), reinterpret_cast<const jbyte *>(s.data()));
    return array;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_helium314_keyboard_latin_writing_LocalLlm_nativeLoad(JNIEnv *env, jclass, jstring jpath, jint n_ctx, jint n_threads) {
    static std::once_flag once;
    std::call_once(once, [] {
        llama_log_set(quiet_log, nullptr);
        llama_backend_init();
    });
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file(path, mparams);
    env->ReleaseStringUTFChars(jpath, path);
    if (model == nullptr) return 0;

    auto *engine = new Engine();
    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = (uint32_t) n_ctx;
    cparams.n_batch = (uint32_t) engine->n_batch;
    cparams.n_ubatch = (uint32_t) engine->n_batch;
    cparams.n_threads = n_threads;
    cparams.n_threads_batch = n_threads;
    cparams.no_perf = true;
    cparams.abort_callback = abort_requested;
    cparams.abort_callback_data = engine;
    llama_context *ctx = llama_init_from_model(model, cparams);
    if (ctx == nullptr) {
        llama_model_free(model);
        delete engine;
        return 0;
    }
    engine->model = model;
    engine->ctx = ctx;
    engine->vocab = llama_model_get_vocab(model);
    return reinterpret_cast<jlong>(engine);
}

/**
 * Writes up to [max_tokens] after [jprompt]. [listener] gets the new text as UTF-8 bytes whenever whole characters are
 * done, and returns false to stop. Returns all the text as UTF-8, or null on an error; nativeStopReason says why it ended.
 * The prompt comes as real UTF-8 bytes: the UTF-8 of JNI strings writes emoji in another way, the model can't read them.
 */
JNIEXPORT jbyteArray JNICALL
Java_helium314_keyboard_latin_writing_LocalLlm_nativeGenerate(JNIEnv *env, jclass, jlong handle, jbyteArray jprompt,
        jint max_tokens, jfloat temperature, jfloat top_p, jfloat repeat_penalty, jint seed, jobject listener) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr) return nullptr;
    std::lock_guard<std::mutex> lock(engine->busy);
    engine->cancelled = false;
    engine->stop = STOP_END;

    std::string prompt((size_t) env->GetArrayLength(jprompt), '\0');
    env->GetByteArrayRegion(jprompt, 0, (jsize) prompt.size(), reinterpret_cast<jbyte *>(&prompt[0]));

    jmethodID on_text = nullptr;
    if (listener != nullptr) {
        jclass cls = env->GetObjectClass(listener);
        on_text = env->GetMethodID(cls, "onText", "([B)Z");
        env->DeleteLocalRef(cls);
        if (on_text == nullptr) return nullptr;
    }

    const int n_prompt = -llama_tokenize(engine->vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    std::vector<llama_token> tokens(n_prompt);
    if (llama_tokenize(engine->vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), n_prompt, true, true) < 0)
        return nullptr;
    const int n_ctx = (int) llama_n_ctx(engine->ctx);
    if (n_prompt + max_tokens > n_ctx) max_tokens = n_ctx - n_prompt;
    if (max_tokens <= 0) {
        LOGW("prompt of %d tokens does not fit in %d", n_prompt, n_ctx);
        engine->stop = STOP_TOO_LONG;
        return nullptr;
    }

    llama_memory_clear(llama_get_memory(engine->ctx), true);
    llama_sampler *sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_penalties(llama_vocab_n_tokens(engine->vocab), 64, repeat_penalty, 0.0f, 0.0f));
    if (temperature <= 0.0f) {
        llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(sampler, llama_sampler_init_top_p(top_p, 1));
        llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(sampler, llama_sampler_init_dist((uint32_t) seed));
    }
    llama_batch_ext *batch = llama_batch_ext_init(engine->ctx);

    std::string all, pending;
    bool ok = true;
    // the prompt, in parts of at most a batch
    int pos = 0;
    while (pos < n_prompt) {
        const int n = std::min(engine->n_batch, n_prompt - pos);
        set_tokens(batch, tokens.data() + pos, n, pos);
        if (llama_process(engine->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) { ok = false; break; }
        pos += n;
    }
    int stop = STOP_LIMIT; // unless it ends before
    for (int i = 0; ok && i < max_tokens; i++) {
        if (engine->cancelled) { stop = STOP_CANCELLED; break; }
        llama_token token = llama_sampler_sample(sampler, engine->ctx, -1);
        if (llama_vocab_is_eog(engine->vocab, token)) { stop = STOP_END; break; }
        char buf[256];
        const int len = llama_token_to_piece(engine->vocab, token, buf, sizeof(buf), 0, false);
        if (len > 0) pending.append(buf, len);
        const size_t done = complete_utf8(pending);
        if (done > 0) {
            std::string text = pending.substr(0, done);
            pending.erase(0, done);
            all += text;
            if (on_text != nullptr) {
                jbyteArray bytes = to_bytes(env, text);
                const bool go_on = env->CallBooleanMethod(listener, on_text, bytes);
                env->DeleteLocalRef(bytes);
                if (env->ExceptionCheck()) { ok = false; break; }
                if (!go_on) { stop = STOP_CANCELLED; break; }
            }
        }
        set_tokens(batch, &token, 1, pos);
        if (llama_process(engine->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) { stop = STOP_CANCELLED; break; }
        pos++;
    }
    llama_batch_ext_free(batch);
    llama_sampler_free(sampler);
    if (!ok) return nullptr;
    engine->stop = stop;
    return to_bytes(env, all);
}

/** why the last reply ended, see Stop */
JNIEXPORT jint JNICALL
Java_helium314_keyboard_latin_writing_LocalLlm_nativeStopReason(JNIEnv *, jclass, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    return engine == nullptr ? STOP_END : engine->stop.load();
}

JNIEXPORT void JNICALL
Java_helium314_keyboard_latin_writing_LocalLlm_nativeCancel(JNIEnv *, jclass, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine != nullptr) engine->cancelled = true;
}

JNIEXPORT void JNICALL
Java_helium314_keyboard_latin_writing_LocalLlm_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr) return;
    engine->cancelled = true;
    {
        // wait for a running generation to stop
        std::lock_guard<std::mutex> lock(engine->busy);
        llama_free(engine->ctx);
        llama_model_free(engine->model);
    }
    delete engine;
}

} // extern "C"
