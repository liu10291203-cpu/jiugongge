#include "neural.h"
#include <jni.h>
#include <memory>

// Access serialized by NeuralRank. No Java buffers or candidate strings retained.
static std::unique_ptr<NeuralModel> model;

extern "C" JNIEXPORT jboolean JNICALL
Java_app_jiugong_ime_NeuralRank_load(JNIEnv* env, jclass, jbyteArray data) {
    model.reset();
    if (!data) return JNI_FALSE;
    jsize size = env->GetArrayLength(data);
    jbyte* bytes = env->GetByteArrayElements(data, nullptr);
    if (!bytes) return JNI_FALSE;
    try {
        model = std::make_unique<NeuralModel>(bytes, size);
    } catch (...) {
        // Invalid file or allocation failure leaves ranking disabled.
    }
    env->ReleaseByteArrayElements(data, bytes, JNI_ABORT);
    return model != nullptr;
}

extern "C" JNIEXPORT jint JNICALL
Java_app_jiugong_ime_NeuralRank_best(JNIEnv* env, jclass, jobjectArray choices, jstring before) {
    if (!model || !choices) return -1;
    jsize count = env->GetArrayLength(choices);
    if (count < 1 || count > 9) return -1;
    try {
        std::vector<std::u16string> words;
        words.reserve(count);
        for (jsize i = 0; i < count; ++i) {
            auto word = static_cast<jstring>(env->GetObjectArrayElement(choices, i));
            if (!word) return -1;
            jsize size = env->GetStringLength(word);
            if (size < 1 || size > 64) return -1;
            jchar buffer[64];
            env->GetStringRegion(word, 0, size, buffer);
            env->DeleteLocalRef(word);
            if (env->ExceptionCheck()) return -1;
            words.emplace_back(buffer, buffer+size);
        }
        jsize n = before ? env->GetStringLength(before) : 0;
        if (!n) return model->best(words);
        jchar prefix[12];
        jsize take = std::min<jsize>(12,n);
        env->GetStringRegion(before,n-take,take,prefix);
        return model->best(words,nullptr,std::u16string(prefix,prefix+take));
    } catch (...) {
        return -1;
    }
}


extern "C" JNIEXPORT void JNICALL
Java_app_jiugong_ime_NeuralRank_clearPrefix(JNIEnv*, jclass) {
    if (model) model->clear();
}
