#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>
#include <vector>
#include "llama.h"

#define LOG_TAG "LAUNO-llama"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_mutex;
llama_model * g_model = nullptr;
llama_context * g_context = nullptr;
llama_sampler * g_sampler = nullptr;
std::string g_model_path;

void release_model() {
    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    if (g_context) { llama_free(g_context); g_context = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_model_path.clear();
}

bool load_model(const std::string & path, std::string & error) {
    if (g_model && g_context && g_model_path == path) return true;
    release_model();
    llama_model_params model_params = llama_model_default_params();
    g_model = llama_model_load_from_file(path.c_str(), model_params);
    if (!g_model) { error = "llama.cpp n'a pas pu charger le fichier GGUF."; return false; }

    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = 2048;
    context_params.n_batch = 512;
    context_params.n_ubatch = 128;
    const unsigned int cores = std::max(2u, std::thread::hardware_concurrency());
    context_params.n_threads = static_cast<int32_t>(std::min(4u, cores));
    context_params.n_threads_batch = context_params.n_threads;
    g_context = llama_init_from_model(g_model, context_params);
    if (!g_context) {
        error = "Le modèle est chargé, mais la mémoire disponible ne permet pas de créer le contexte IA.";
        release_model();
        return false;
    }
    auto sampler_params = llama_sampler_chain_default_params();
    g_sampler = llama_sampler_chain_init(sampler_params);
    llama_sampler_chain_add(g_sampler, llama_sampler_init_top_k(32));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_top_p(0.88f, 1));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_temp(0.55f));
    llama_sampler_chain_add(g_sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    g_model_path = path;
    return true;
}

bool tokenize(const llama_vocab * vocab, const std::string & text, std::vector<llama_token> & tokens) {
    int32_t count = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), nullptr, 0, true, true);
    if (count >= 0) return false;
    tokens.resize(static_cast<size_t>(-count));
    count = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    if (count < 0) return false;
    tokens.resize(static_cast<size_t>(count));
    return !tokens.empty();
}

std::string token_piece(const llama_vocab * vocab, llama_token token) {
    std::vector<char> buffer(512);
    int32_t size = llama_token_to_piece(vocab, token, buffer.data(), static_cast<int32_t>(buffer.size()), 0, true);
    if (size < 0) {
        buffer.resize(static_cast<size_t>(-size));
        size = llama_token_to_piece(vocab, token, buffer.data(), static_cast<int32_t>(buffer.size()), 0, true);
    }
    if (size <= 0) return {};
    return std::string(buffer.data(), static_cast<size_t>(size));
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_darko44_launo_ai_LaunoLlamaRuntime_nativeGenerate(
        JNIEnv * env, jobject, jstring model_path, jstring user_text) {
    if (!model_path || !user_text) return env->NewStringUTF("Erreur : chemin du modèle ou message absent.");
    const char * path_chars = env->GetStringUTFChars(model_path, nullptr);
    const char * text_chars = env->GetStringUTFChars(user_text, nullptr);
    const std::string path(path_chars ? path_chars : "");
    const std::string user(text_chars ? text_chars : "");
    if (path_chars) env->ReleaseStringUTFChars(model_path, path_chars);
    if (text_chars) env->ReleaseStringUTFChars(user_text, text_chars);

    std::lock_guard<std::mutex> lock(g_mutex);
    std::string error;
    if (!load_model(path, error)) return env->NewStringUTF(error.c_str());

    const std::string prompt =
        "<|im_start|>system\nTu es LAUNO, une assistante vocale personnelle utile, chaleureuse et concise. Réponds en français naturel, directement et sans longue introduction. Donne des réponses pratiques et honnêtes. N'invente jamais une action, une recherche ou un accès au téléphone. Le message utilisateur contient l'historique récent : utilise-le pour comprendre les questions de suivi et réponds au dernier message de Toi sans répéter tout l'historique. Pour les échanges courants, reste en mode sans réflexion et donne uniquement la réponse finale. /no_think\n<|im_end|>\n"
        "<|im_start|>user\n" + user + "\n<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> prompt_tokens;
    if (!tokenize(vocab, prompt, prompt_tokens)) return env->NewStringUTF("Erreur lors de la tokenisation du message.");
    if (prompt_tokens.size() + 160 >= llama_n_ctx(g_context)) {
        return env->NewStringUTF("Le message est trop long pour le contexte local configuré.");
    }

    llama_memory_clear(llama_get_memory(g_context), true);
    llama_sampler_reset(g_sampler);
    auto batch = llama_batch_get_one(prompt_tokens.data(), static_cast<int32_t>(prompt_tokens.size()));
    if (llama_decode(g_context, batch) != 0) return env->NewStringUTF("Échec du traitement du prompt par llama.cpp.");

    std::string answer;
    for (int i = 0; i < 128; ++i) {
        const llama_token token = llama_sampler_sample(g_sampler, g_context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        answer += token_piece(vocab, token);
        auto next = llama_batch_get_one(const_cast<llama_token *>(&token), 1);
        if (llama_decode(g_context, next) != 0) break;
    }
    if (answer.empty()) answer = "Le modèle n'a généré aucun texte.";
    return env->NewStringUTF(answer.c_str());
}
