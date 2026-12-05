#include <android/asset_manager_jni.h>
#include <jni.h>

#include <algorithm>
#include <memory>
#include <string>
#include <vector>

#include "whisper.h"

extern "C" JNIEXPORT jlong JNICALL
Java_dev_voiceday_speech_WhisperNative_open(
        JNIEnv *env, jobject, jobject assets, jstring model_path) {
    AAssetManager *manager = AAssetManager_fromJava(env, assets);
    if (!manager) return 0;
    const char *path = env->GetStringUTFChars(model_path, nullptr);
    if (!path) return 0;
    std::unique_ptr<AAsset, decltype(&AAsset_close)> model(
            AAssetManager_open(manager, path, AASSET_MODE_STREAMING), AAsset_close);
    env->ReleaseStringUTFChars(model_path, path);
    if (!model) return 0;

    whisper_model_loader loader{
        model.get(),
        [](void *asset, void *output, size_t size) -> size_t {
            return std::max(0, AAsset_read(static_cast<AAsset *>(asset), output, size));
        },
        [](void *asset) {
            return AAsset_getRemainingLength64(static_cast<AAsset *>(asset)) == 0;
        },
        [](void *) {},
    };
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    return reinterpret_cast<jlong>(whisper_init_with_params(&loader, params));
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_voiceday_speech_WhisperNative_transcribe(
        JNIEnv *env, jobject, jlong handle, jfloatArray samples, jint count, jint threads,
        jboolean final_pass) {
    auto *context = reinterpret_cast<whisper_context *>(handle);
    if (!context || count <= 0 || count > env->GetArrayLength(samples)) return nullptr;

    // Give an unfinished preview a short pause so Whisper can end the partial phrase.
    const int padding = final_pass ? 0 : WHISPER_SAMPLE_RATE / 5;
    std::vector<float> audio(std::max(static_cast<int>(count) + padding, WHISPER_SAMPLE_RATE));
    env->GetFloatArrayRegion(samples, 0, count, audio.data());
    if (env->ExceptionCheck()) return nullptr;

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads;
    params.language = "en";
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.no_context = true;
    params.suppress_nst = true;
    // Let Whisper use timestamp tokens to find phrase endings. The final pass gets the full context.
    if (!final_pass) {
        params.temperature_inc = 0.0f;
        params.greedy.best_of = 1;
        const int samples = static_cast<int>(audio.size());
        params.max_tokens = 12 + count * 8 / WHISPER_SAMPLE_RATE;
        // One encoder position covers 320 samples. Leave space for the last feature frames.
        params.audio_ctx = std::clamp((samples + 319) / 320 + 32, 384, whisper_model_n_audio_ctx(context));
    }

    if (whisper_full(context, params, audio.data(), static_cast<int>(audio.size())) != 0) {
        return nullptr;
    }
    std::string transcript;
    for (int i = 0; i < whisper_full_n_segments(context); ++i) {
        transcript += whisper_full_get_segment_text(context, i);
    }
    auto output = env->NewByteArray(static_cast<jsize>(transcript.size()));
    if (output && !transcript.empty()) {
        env->SetByteArrayRegion(output, 0, static_cast<jsize>(transcript.size()),
                                reinterpret_cast<const jbyte *>(transcript.data()));
    }
    return output;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voiceday_speech_WhisperNative_close(JNIEnv *, jobject, jlong handle) {
    whisper_free(reinterpret_cast<whisper_context *>(handle));
}
