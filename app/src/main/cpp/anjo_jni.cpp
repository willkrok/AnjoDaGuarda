// Ponte JNI entre o Kotlin (br.anjo.guarda.Whisper) e o whisper.cpp.
#include <jni.h>
#include <string>
#include <android/log.h>
#include "whisper.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "AnjoWhisper", __VA_ARGS__)

extern "C" JNIEXPORT jlong JNICALL
Java_br_anjo_guarda_Whisper_iniciar(JNIEnv *env, jclass, jstring caminho) {
    const char *p = env->GetStringUTFChars(caminho, nullptr);
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(p, cp);
    env->ReleaseStringUTFChars(caminho, p);
    LOG("modelo carregado: %p", ctx);
    return reinterpret_cast<jlong>(ctx);
}

// Devolve o texto em inglês. Cada trecho vem numa linha: "inicio_ms|fim_ms|texto".
extern "C" JNIEXPORT jstring JNICALL
Java_br_anjo_guarda_Whisper_transcrever(JNIEnv *env, jclass, jlong ptr, jfloatArray audio, jint threads) {
    auto *ctx = reinterpret_cast<whisper_context *>(ptr);
    if (!ctx) return env->NewStringUTF("");
    jsize n = env->GetArrayLength(audio);
    jfloat *dados = env->GetFloatArrayElements(audio, nullptr);

    whisper_full_params fp = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    fp.language = "en";
    fp.translate = false;
    fp.n_threads = threads;
    fp.no_context = true;
    fp.print_realtime = false;
    fp.print_progress = false;
    fp.print_timestamps = false;
    fp.print_special = false;
    fp.suppress_blank = true;
    fp.suppress_nst = true;

    std::string saida;
    if (whisper_full(ctx, fp, dados, n) == 0) {
        int segs = whisper_full_n_segments(ctx);
        for (int i = 0; i < segs; i++) {
            long t0 = whisper_full_get_segment_t0(ctx, i) * 10;
            long t1 = whisper_full_get_segment_t1(ctx, i) * 10;
            saida += std::to_string(t0) + "|" + std::to_string(t1) + "|" +
                     whisper_full_get_segment_text(ctx, i) + "\n";
        }
    } else {
        LOG("falha no whisper_full");
    }
    env->ReleaseFloatArrayElements(audio, dados, JNI_ABORT);
    return env->NewStringUTF(saida.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_br_anjo_guarda_Whisper_liberar(JNIEnv *, jclass, jlong ptr) {
    auto *ctx = reinterpret_cast<whisper_context *>(ptr);
    if (ctx) whisper_free(ctx);
}
