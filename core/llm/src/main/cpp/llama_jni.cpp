// JNI bridge between the agent and llama.cpp. Runs entirely on-device; makes no network calls.
//
// One LlamaSession owns a model, a context and a reusable batch. Calls into a session must be
// serialized by the caller (LlamaCppEngine holds a mutex); only nativeCancel may be called
// concurrently, and it only flips an atomic flag.

#include <jni.h>
#include <android_or_host_log.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstring>
#include <string>
#include <vector>

#include "llama.h"

namespace {

struct LlamaSession {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    llama_batch_ext *batch = nullptr;
    int32_t n_batch = 512;
    std::atomic<bool> cancel{false};
    // Tokens currently held in the KV cache for sequence 0, in position order. The next call
    // reuses the longest common prefix (system prompt, history) instead of re-reading it.
    std::vector<llama_token> cached;
    // Stats of the last generation: prompt tokens, generated tokens, prompt ms, generation ms,
    // prompt tokens reused from the cache.
    int64_t stats[5] = {0, 0, 0, 0, 0};
};

constexpr int kStatCount = 5;

// Drops everything from the KV cache.
void resetCache(LlamaSession *s) {
    llama_memory_clear(llama_get_memory(s->ctx), true);
    s->cached.clear();
}

// Keeps the longest prefix of the cache that matches [tokens] and removes the rest.
// Always leaves at least one prompt token to process, because the last prompt token must be
// decoded again to get logits for sampling. Returns the number of tokens kept.
int32_t reuseCachePrefix(LlamaSession *s, const std::vector<llama_token> &tokens) {
    size_t common = 0;
    const size_t limit = std::min(s->cached.size(), tokens.size() - 1);
    while (common < limit && s->cached[common] == tokens[common]) common++;
    if (common == 0) {
        resetCache(s);
        return 0;
    }
    if (!llama_memory_seq_rm(llama_get_memory(s->ctx), 0, static_cast<llama_pos>(common), -1)) {
        // Some memory types cannot drop a partial sequence; start from scratch.
        resetCache(s);
        return 0;
    }
    s->cached.resize(common);
    return static_cast<int32_t>(common);
}

void throwJava(JNIEnv *env, const char *cls, const std::string &msg) {
    jclass c = env->FindClass(cls);
    if (c != nullptr) env->ThrowNew(c, msg.c_str());
}

std::string toStd(JNIEnv *env, jstring s) {
    if (s == nullptr) return {};
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

// Java's NewStringUTF needs "modified UTF-8"; model output is arbitrary UTF-8 and may be cut
// mid-sequence. Build the string from UTF-8 bytes via java.lang.String(byte[], "UTF-8").
jstring toJava(JNIEnv *env, const std::string &s) {
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(s.size()));
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte *>(s.data()));
    jclass strCls = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(strCls, "<init>", "([BLjava/lang/String;)V");
    jstring enc = env->NewStringUTF("UTF-8");
    auto result = static_cast<jstring>(env->NewObject(strCls, ctor, bytes, enc));
    env->DeleteLocalRef(bytes);
    env->DeleteLocalRef(enc);
    env->DeleteLocalRef(strCls);
    return result;
}

// Falls back to ChatML when the model's template is missing or not supported natively.
std::string applyTemplate(const llama_model *model, const std::vector<llama_chat_message> &msgs) {
    const char *tmpl = llama_model_chat_template(model, nullptr);
    std::vector<char> buf(4096);
    int32_t n = -1;
    if (tmpl != nullptr) {
        n = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
        if (n > static_cast<int32_t>(buf.size())) {
            buf.resize(n);
            n = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
        }
    }
    if (n >= 0) return std::string(buf.data(), n);

    std::string out;
    for (const auto &m : msgs) {
        out += "<|im_start|>";
        out += m.role;
        out += "\n";
        out += m.content;
        out += "<|im_end|>\n";
    }
    out += "<|im_start|>assistant\n";
    return out;
}

int64_t nowMs() {
    using namespace std::chrono;
    return duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count();
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_dev_personalai_agent_core_llm_LlamaNative_nativeInit(JNIEnv *, jobject) {
    llama_log_set([](enum ggml_log_level level, const char *text, void *) {
        if (level >= GGML_LOG_LEVEL_WARN) AGENT_LOG_WARN("%s", text);
    }, nullptr);
    llama_backend_init();
}

JNIEXPORT jlong JNICALL
Java_dev_personalai_agent_core_llm_LlamaNative_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint nCtx, jint nThreads) {
    const std::string path = toStd(env, jpath);

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;  // CPU inference. GPU offload (Vulkan/OpenCL) is not enabled; see docs/PERFORMANCE.md.
    mp.load_mode = LLAMA_LOAD_MODE_MMAP;  // Pages weights in on demand instead of copying the file to RAM.

    llama_model *model = llama_model_load_from_file(path.c_str(), mp);
    if (model == nullptr) {
        throwJava(env, "java/lang/IllegalStateException", "The model file could not be loaded.");
        return 0;
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(nCtx);
    cp.n_batch = 512;
    cp.n_ubatch = 512;
    cp.n_threads = nThreads;
    cp.n_threads_batch = nThreads;

    llama_context *ctx = llama_init_from_model(model, cp);
    if (ctx == nullptr) {
        llama_model_free(model);
        throwJava(env, "java/lang/IllegalStateException", "Not enough memory to create the model context.");
        return 0;
    }

    auto *s = new LlamaSession();
    s->model = model;
    s->ctx = ctx;
    s->vocab = llama_model_get_vocab(model);
    s->batch = llama_batch_ext_init(ctx);
    s->n_batch = static_cast<int32_t>(cp.n_batch);
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT void JNICALL
Java_dev_personalai_agent_core_llm_LlamaNative_nativeFree(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<LlamaSession *>(handle);
    if (s == nullptr) return;
    if (s->batch) llama_batch_ext_free(s->batch);
    if (s->ctx) llama_free(s->ctx);
    if (s->model) llama_model_free(s->model);
    delete s;
}

JNIEXPORT void JNICALL
Java_dev_personalai_agent_core_llm_LlamaNative_nativeCancel(JNIEnv *, jobject, jlong handle) {
    auto *s = reinterpret_cast<LlamaSession *>(handle);
    if (s != nullptr) s->cancel.store(true);
}

JNIEXPORT jlongArray JNICALL
Java_dev_personalai_agent_core_llm_LlamaNative_nativeLastStats(JNIEnv *env, jobject, jlong handle) {
    auto *s = reinterpret_cast<LlamaSession *>(handle);
    jlongArray arr = env->NewLongArray(kStatCount);
    if (s != nullptr) env->SetLongArrayRegion(arr, 0, kStatCount, reinterpret_cast<const jlong *>(s->stats));
    return arr;
}

/**
 * Generates a reply to a chat. The prompt carries the full conversation, so calls are
 * independent; the KV cache only saves work when consecutive prompts share a prefix
 * (the system prompt and earlier turns usually do). Output is the same with or without reuse.
 *
 * Returns the generated text, or null if cancelled. Throws IllegalStateException on failure.
 */
JNIEXPORT jstring JNICALL
Java_dev_personalai_agent_core_llm_LlamaNative_nativeGenerate(
        JNIEnv *env, jobject, jlong handle, jobjectArray jroles, jobjectArray jcontents,
        jstring jgrammar, jint maxTokens, jfloat temperature, jfloat topP, jint seed) {
    auto *s = reinterpret_cast<LlamaSession *>(handle);
    if (s == nullptr) {
        throwJava(env, "java/lang/IllegalStateException", "No model is loaded.");
        return nullptr;
    }
    s->cancel.store(false);
    std::memset(s->stats, 0, sizeof(s->stats));

    // ---- Build the prompt with the model's chat template ----
    const jsize n = env->GetArrayLength(jroles);
    std::vector<std::string> roles(n), contents(n);
    for (jsize i = 0; i < n; i++) {
        auto r = static_cast<jstring>(env->GetObjectArrayElement(jroles, i));
        auto c = static_cast<jstring>(env->GetObjectArrayElement(jcontents, i));
        roles[i] = toStd(env, r);
        contents[i] = toStd(env, c);
        env->DeleteLocalRef(r);
        env->DeleteLocalRef(c);
    }
    std::vector<llama_chat_message> msgs(n);
    for (jsize i = 0; i < n; i++) msgs[i] = {roles[i].c_str(), contents[i].c_str()};
    const std::string prompt = applyTemplate(s->model, msgs);

    // ---- Tokenize ----
    const int32_t needed = -llama_tokenize(s->vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), nullptr, 0, true, true);
    std::vector<llama_token> tokens(needed > 0 ? needed : 0);
    if (needed <= 0 ||
        llama_tokenize(s->vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()), tokens.data(),
                       static_cast<int32_t>(tokens.size()), true, true) < 0) {
        throwJava(env, "java/lang/IllegalStateException", "The prompt could not be tokenized.");
        return nullptr;
    }
    const int32_t n_ctx = static_cast<int32_t>(llama_n_ctx(s->ctx));
    if (static_cast<int32_t>(tokens.size()) + 8 >= n_ctx) {
        throwJava(env, "java/lang/IllegalStateException",
                  "The request and screen are too long for the model's context (" + std::to_string(tokens.size()) +
                  " of " + std::to_string(n_ctx) + " tokens).");
        return nullptr;
    }

    // ---- Sampler: grammar first so only valid continuations survive ----
    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    const std::string grammar = toStd(env, jgrammar);
    if (!grammar.empty()) {
        llama_sampler *g = llama_sampler_init_grammar(s->vocab, grammar.c_str(), "root");
        if (g == nullptr) {
            llama_sampler_free(smpl);
            throwJava(env, "java/lang/IllegalArgumentException", "Invalid output grammar.");
            return nullptr;
        }
        llama_sampler_chain_add(smpl, g);
    }
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(topP, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(static_cast<uint32_t>(seed)));

    // ---- Prompt processing in n_batch chunks, after the reused prefix ----
    const int64_t t0 = nowMs();
    const int32_t reused = reuseCachePrefix(s, tokens);
    int32_t pos = reused;
    for (size_t off = reused; off < tokens.size(); off += s->n_batch) {
        if (s->cancel.load()) { resetCache(s); llama_sampler_free(smpl); return nullptr; }
        const int32_t chunk = static_cast<int32_t>(std::min<size_t>(s->n_batch, tokens.size() - off));
        llama_batch_ext_clear(s->batch);
        for (int32_t i = 0; i < chunk; i++) {
            const int32_t idx = llama_batch_ext_add_token(s->batch, 0, tokens[off + i]);
            const llama_pos p = pos + i;
            llama_batch_ext_set_pos(s->batch, idx, &p);
        }
        const bool last = off + chunk >= tokens.size();
        if (last) llama_batch_ext_set_output_logits(s->batch, chunk - 1, true);
        if (llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch) != 0) {
            resetCache(s);
            llama_sampler_free(smpl);
            throwJava(env, "java/lang/IllegalStateException", "The model failed while reading the prompt.");
            return nullptr;
        }
        s->cached.insert(s->cached.end(), tokens.begin() + static_cast<long>(off), tokens.begin() + static_cast<long>(off + chunk));
        pos += chunk;
    }
    const int64_t t1 = nowMs();

    // ---- Generation ----
    std::string out;
    int32_t generated = 0;
    bool cancelled = false;
    while (generated < maxTokens) {
        if (s->cancel.load()) { cancelled = true; break; }
        if (pos + 1 >= n_ctx) break;

        const llama_token tok = llama_sampler_sample(smpl, s->ctx, -1);
        if (llama_vocab_is_eog(s->vocab, tok)) break;

        char piece[256];
        const int32_t len = llama_token_to_piece(s->vocab, tok, piece, sizeof(piece), 0, false);
        if (len > 0) out.append(piece, len);
        generated++;

        llama_batch_ext_clear(s->batch);
        const int32_t idx = llama_batch_ext_add_token(s->batch, 0, tok);
        const llama_pos p = pos;
        llama_batch_ext_set_pos(s->batch, idx, &p);
        llama_batch_ext_set_output_logits(s->batch, idx, true);
        if (llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch) != 0) {
            resetCache(s);
            llama_sampler_free(smpl);
            throwJava(env, "java/lang/IllegalStateException", "The model failed while generating.");
            return nullptr;
        }
        s->cached.push_back(tok);
        pos++;
    }
    const int64_t t2 = nowMs();
    llama_sampler_free(smpl);

    s->stats[0] = static_cast<int64_t>(tokens.size());
    s->stats[1] = generated;
    s->stats[2] = t1 - t0;
    s->stats[3] = t2 - t1;
    s->stats[4] = reused;

    if (cancelled) {
        resetCache(s);
        return nullptr;
    }
    return toJava(env, out);
}

}  // extern "C"
