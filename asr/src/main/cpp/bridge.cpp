// JNI bridge between app.transy.asr.Native and the TinyASR C API.
#include <jni.h>
#include <sched.h>

#include <cstdio>
#include <cstring>
#include <string>

#include "tinyasr.h"

#define JNI(type, name) extern "C" JNIEXPORT type JNICALL Java_app_transy_asr_Native_##name

namespace {

std::string text(JNIEnv *env, jstring s) {
    if (s == nullptr) return {};
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

std::string text(JNIEnv *env, jbyteArray b) {
    if (b == nullptr) return {};
    std::string out(env->GetArrayLength(b), '\0');
    env->GetByteArrayRegion(b, 0, out.size(), reinterpret_cast<jbyte *>(&out[0]));
    return out;
}

// JSON is returned as bytes: NewStringUTF expects "modified UTF-8" and mangles some characters.
jbyteArray bytes(JNIEnv *env, const char *json) {
    if (json == nullptr) return nullptr;
    const jsize n = static_cast<jsize>(std::strlen(json));
    jbyteArray out = env->NewByteArray(n);
    env->SetByteArrayRegion(out, 0, n, reinterpret_cast<const jbyte *>(json));
    return out;
}

jlong fail(JNIEnv *env, const char *reason) {
    env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), reason);
    return 0;
}

template <typename T>
T *ptr(jlong handle) {
    return reinterpret_cast<T *>(handle);
}

template <typename F>
void withSamples(JNIEnv *env, jfloatArray pcm, jint count, F use) {
    jfloat *data = env->GetFloatArrayElements(pcm, nullptr);
    const jsize size = env->GetArrayLength(pcm);
    use(data, static_cast<size_t>(count < 0 ? 0 : count < size ? count : size));
    env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);
}

}  // namespace

JNI(jlong, load)(JNIEnv *env, jobject, jstring asr, jstring vad, jstring paragraphs, jint threads) {
    char error[256] = "";
    tinyasr_models *m = tinyasr_load_file(text(env, asr).c_str(), text(env, vad).c_str(), error, sizeof error);
    if (m == nullptr) return fail(env, error);
    if (paragraphs != nullptr && !tinyasr_set_para_file(m, text(env, paragraphs).c_str(), error, sizeof error)) {
        tinyasr_free(m);
        return fail(env, error);
    }
    tinyasr_set_threads(m, threads > 1 ? threads : 1);
    return reinterpret_cast<jlong>(m);
}

JNI(void, free)(JNIEnv *, jobject, jlong model) { tinyasr_free(ptr<tinyasr_models>(model)); }

JNI(jobjectArray, languages)(JNIEnv *env, jobject, jlong model) {
    const auto *m = ptr<tinyasr_models>(model);
    const uint32_t n = tinyasr_lang_count(m);
    jobjectArray out = env->NewObjectArray(n, env->FindClass("java/lang/String"), nullptr);
    for (uint32_t i = 0; i < n; i++) {
        jstring code = env->NewStringUTF(tinyasr_lang(m, i));
        env->SetObjectArrayElement(out, i, code);
        env->DeleteLocalRef(code);
    }
    return out;
}

JNI(jlong, sessionNew)(JNIEnv *env, jobject, jlong model, jstring language, jbyteArray context) {
    char error[256] = "";
    tinyasr_session *s = tinyasr_session_new(ptr<tinyasr_models>(model), text(env, language).c_str(), nullptr, 0, 0,
                                             error, sizeof error);
    if (s == nullptr) return fail(env, error);
    if (context != nullptr) tinyasr_session_set_context(s, text(env, context).c_str(), nullptr, nullptr, 0);
    return reinterpret_cast<jlong>(s);
}

JNI(jbyteArray, sessionPush)(JNIEnv *env, jobject, jlong session, jfloatArray pcm, jint count) {
    const char *json = nullptr;
    withSamples(env, pcm, count, [&](const float *data, size_t n) {
        json = tinyasr_session_push(ptr<tinyasr_session>(session), data, n);
    });
    return bytes(env, json);
}

JNI(jbyteArray, sessionFinish)(JNIEnv *env, jobject, jlong session) {
    return bytes(env, tinyasr_session_finish(ptr<tinyasr_session>(session)));
}

JNI(void, sessionFree)(JNIEnv *, jobject, jlong session) { tinyasr_session_free(ptr<tinyasr_session>(session)); }

JNI(jlong, fileNew)(JNIEnv *env, jobject, jlong model, jstring language, jbyteArray context) {
    char error[256] = "";
    tinyasr_file *f = tinyasr_file_new(ptr<tinyasr_models>(model), text(env, language).c_str(), 0, error, sizeof error);
    if (f == nullptr) return fail(env, error);
    if (context != nullptr) tinyasr_file_set_context(f, text(env, context).c_str(), nullptr, nullptr, 0);
    return reinterpret_cast<jlong>(f);
}

JNI(void, filePush)(JNIEnv *env, jobject, jlong file, jfloatArray pcm, jint count) {
    withSamples(env, pcm, count,
                [&](const float *data, size_t n) { tinyasr_file_push(ptr<tinyasr_file>(file), data, n); });
}

JNI(void, fileFinish)(JNIEnv *, jobject, jlong file) { tinyasr_file_finish(ptr<tinyasr_file>(file)); }

JNI(jbyteArray, fileNext)(JNIEnv *env, jobject, jlong file) {
    return bytes(env, tinyasr_file_next(ptr<tinyasr_file>(file)));
}

JNI(jfloat, fileProgress)(JNIEnv *, jobject, jlong file) { return tinyasr_file_progress(ptr<tinyasr_file>(file)); }

JNI(void, fileFree)(JNIEnv *, jobject, jlong file) { tinyasr_file_free(ptr<tinyasr_file>(file)); }

// Cores within 80% of the fastest one. TinyASR's own 90% example would keep only the single
// prime core on chips such as the Dimensity 8050 (3.0 GHz + 3 x 2.6 GHz).
JNI(jint, pinFastCores)(JNIEnv *, jobject) {
    int capacity[CPU_SETSIZE];
    int count = 0, max = 0, fast = 0;
    for (; count < CPU_SETSIZE; count++) {
        char path[64];
        std::snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", count);
        std::FILE *f = std::fopen(path, "r");
        if (f == nullptr) break;
        if (std::fscanf(f, "%d", &capacity[count]) != 1) capacity[count] = 0;
        std::fclose(f);
        if (capacity[count] > max) max = capacity[count];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < count; i++) {
        if (max > 0 && capacity[i] * 10 >= max * 8) {
            CPU_SET(i, &set);
            fast++;
        }
    }
    return fast > 0 && sched_setaffinity(0, sizeof set, &set) == 0 ? fast : 0;
}
