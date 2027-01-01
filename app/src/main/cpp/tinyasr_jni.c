/*
 * JNI bridge between com.example.core.speech.TinyAsrNativeBridge and the real
 * upstream tinyasr v10 C API (https://github.com/dkaraush/tinyasr, Apache-2.0).
 *
 * Supports ALL TinyASR model generations (TZF1–TZF7), both Zipformer and Zapformer
 * architectures (including Bangla `bn.tzf`, `gu-bn-pa-si-or-as.tzf`, `ar.tzf`,
 * `hi-mr-ur.tzf`, `en-ru-uk.tzf`, etc.), Silero VAD v5 and v6, streaming file
 * decoding via `tinyasr_load_file`, and optional `tinylid` language detection.
 *
 * All calls for one models object must come from the same thread while a
 * session or file of it is running; TinyAsrSpeechEngine serializes them.
 */

#define _GNU_SOURCE
#include <android/log.h>
#include <jni.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "tinyasr.h"
#include "tinylid.h"

static _Thread_local char g_last_error[512] = {0};

static void set_error(const char *msg) {
    if (msg == NULL) {
        g_last_error[0] = '\0';
        return;
    }
    snprintf(g_last_error, sizeof g_last_error, "%s", msg);
}

/* Pins the calling thread to the big cores; returns their count (0: unknown). */
static int pin_to_big_cores(void) {
#ifdef __linux__
    static int cap[CPU_SETSIZE];
    int n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++) {
        if (max > 0 && cap[i] * 10 >= max * 9) {
            CPU_SET(i, &set);
            big++;
        }
    }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
#else
    return 0;
#endif
}

static uint8_t *read_file(const char *path, size_t *len) {
    *len = 0;
    if (path == NULL) return NULL;
    FILE *f = fopen(path, "rb");
    if (f == NULL) return NULL;
    if (fseek(f, 0, SEEK_END) != 0) {
        fclose(f);
        return NULL;
    }
    long n = ftell(f);
    if (n <= 0) {
        fclose(f);
        return NULL;
    }
    if (fseek(f, 0, SEEK_SET) != 0) {
        fclose(f);
        return NULL;
    }
    uint8_t *b = (uint8_t *)malloc((size_t)n);
    if (b == NULL) {
        fclose(f);
        return NULL;
    }
    size_t got = fread(b, 1, (size_t)n, f);
    fclose(f);
    if (got != (size_t)n) {
        free(b);
        return NULL;
    }
    *len = got;
    return b;
}

static char *dup_utf(JNIEnv *env, jstring s) {
    if (s == NULL) return NULL;
    const char *c = (*env)->GetStringUTFChars(env, s, NULL);
    if (c == NULL) return NULL;
    char *d = strdup(c);
    (*env)->ReleaseStringUTFChars(env, s, c);
    return d;
}

static const char *resolve_single_lang(const tinyasr_models *m, const char *requested) {
    if (requested != NULL && requested[0] != '\0') {
        return requested;
    }
    if (m != NULL && tinyasr_lang_count(m) > 0) {
        return tinyasr_lang(m, 0);
    }
    return NULL;
}

JNIEXPORT jint JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeVersion(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)tinyasr_version();
}

JNIEXPORT jstring JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeGetLastError(JNIEnv *env, jclass clazz) {
    (void)clazz;
    if (g_last_error[0] == '\0') return NULL;
    return (*env)->NewStringUTF(env, g_last_error);
}

/*
 * Loads any .tzf pack (TZF1–TZF7, Zipformer or Zapformer) and silero_vad.onnx (v5 or v6)
 * directly from disk using tinyasr_load_file so the raw file buffer is not duplicated in RAM.
 */
JNIEXPORT jlong JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeLoadPaths(
    JNIEnv *env, jclass clazz, jstring modelPath, jstring vadPath, jint threads) {
    (void)clazz;
    set_error(NULL);
    char *mp = dup_utf(env, modelPath);
    char *vp = dup_utf(env, vadPath);
    tinyasr_models *m = NULL;

    if (mp == NULL || mp[0] == '\0') {
        set_error("Model path is empty.");
    } else if (vp == NULL || vp[0] == '\0') {
        set_error("Silero VAD path is empty. Both .tzf and silero_vad.onnx are required.");
    } else {
        char err[512] = {0};
        m = tinyasr_load_file(mp, vp, err, sizeof err);
        if (m == NULL) {
            if (err[0] != '\0') {
                set_error(err);
                __android_log_print(ANDROID_LOG_ERROR, "tinyasr", "tinyasr_load_file: %s", err);
            } else {
                set_error("tinyasr_load_file failed without an error message.");
            }
        }
    }

    free(mp);
    free(vp);

    if (m != NULL) {
        int big = pin_to_big_cores();
        int t = threads;
        if (t <= 0) t = big > 0 ? big : 2;
        if (t > 4) t = 4;
        tinyasr_set_threads(m, (uint32_t)t);
    }
    return (jlong)(intptr_t)m;
}

JNIEXPORT void JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeFree(JNIEnv *env, jclass clazz, jlong m) {
    (void)env;
    (void)clazz;
    tinyasr_free((tinyasr_models *)(intptr_t)m);
}

JNIEXPORT jint JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeChunkMs(JNIEnv *env, jclass clazz, jlong m) {
    (void)env;
    (void)clazz;
    return (jint)tinyasr_chunk_ms((const tinyasr_models *)(intptr_t)m);
}

JNIEXPORT jint JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeLangCount(JNIEnv *env, jclass clazz, jlong m) {
    (void)env;
    (void)clazz;
    return (jint)tinyasr_lang_count((const tinyasr_models *)(intptr_t)m);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeLang(JNIEnv *env, jclass clazz, jlong m, jint i) {
    (void)clazz;
    const char *c = tinyasr_lang((const tinyasr_models *)(intptr_t)m, (uint32_t)i);
    return c == NULL ? NULL : (*env)->NewStringUTF(env, c);
}

JNIEXPORT jint JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativePinFast(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return pin_to_big_cores();
}

JNIEXPORT void JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeSetThreads(JNIEnv *env, jclass clazz, jlong m, jint n) {
    (void)env;
    (void)clazz;
    tinyasr_set_threads((tinyasr_models *)(intptr_t)m, (uint32_t)(n < 1 ? 1 : n));
}

JNIEXPORT jboolean JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeSetParaFile(
    JNIEnv *env, jclass clazz, jlong m, jstring paraPath) {
    (void)clazz;
    set_error(NULL);
    if (m == 0) return JNI_FALSE;
    char *pp = dup_utf(env, paraPath);
    char err[256] = {0};
    int ok = tinyasr_set_para_file((tinyasr_models *)(intptr_t)m, pp, err, sizeof err);
    free(pp);
    if (!ok && err[0] != '\0') set_error(err);
    return ok ? JNI_TRUE : JNI_FALSE;
}

/* ---- streaming session (v10: single language per session) --------------- */

JNIEXPORT jlong JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeSessionNew(
    JNIEnv *env, jclass clazz, jlong m, jstring lang, jint beam, jboolean lowCpu) {
    (void)clazz;
    set_error(NULL);
    if (m == 0) return 0;
    const tinyasr_models *models = (const tinyasr_models *)(intptr_t)m;
    char *l = dup_utf(env, lang);
    const char *useLang = resolve_single_lang(models, l);
    char err[512] = {0};
    tinyasr_session *session = tinyasr_session_new(
        models, useLang, NULL, (uint32_t)beam, lowCpu ? 1 : 0, err, sizeof err);
    if (session == NULL && err[0] != '\0') {
        set_error(err);
        __android_log_print(ANDROID_LOG_ERROR, "tinyasr", "tinyasr_session_new: %s", err);
    }
    free(l);
    return (jlong)(intptr_t)session;
}

JNIEXPORT jstring JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeSessionPush(
    JNIEnv *env, jclass clazz, jlong s, jfloatArray pcm, jint n) {
    (void)clazz;
    if (s == 0 || pcm == NULL || n <= 0) return NULL;
    jfloat *p = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (p == NULL) return NULL;
    const char *r = tinyasr_session_push((tinyasr_session *)(intptr_t)s, p, (size_t)n);
    jstring out = r == NULL ? NULL : (*env)->NewStringUTF(env, r);
    (*env)->ReleaseFloatArrayElements(env, pcm, p, JNI_ABORT);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeSessionFinish(JNIEnv *env, jclass clazz, jlong s) {
    (void)clazz;
    if (s == 0) return NULL;
    const char *r = tinyasr_session_finish((tinyasr_session *)(intptr_t)s);
    return r == NULL ? NULL : (*env)->NewStringUTF(env, r);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeSessionLang(JNIEnv *env, jclass clazz, jlong s) {
    (void)clazz;
    if (s == 0) return NULL;
    const char *r = tinyasr_session_lang((const tinyasr_session *)(intptr_t)s);
    return r == NULL ? NULL : (*env)->NewStringUTF(env, r);
}

JNIEXPORT void JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeSessionFree(JNIEnv *env, jclass clazz, jlong s) {
    (void)env;
    (void)clazz;
    tinyasr_session_free((tinyasr_session *)(intptr_t)s);
}

/* ---- whole file / utterance (v10: push chunks -> finish -> drain next) -- */

JNIEXPORT jlong JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeFileNew(
    JNIEnv *env, jclass clazz, jlong m, jstring lang, jint beam) {
    (void)clazz;
    set_error(NULL);
    if (m == 0) return 0;
    const tinyasr_models *models = (const tinyasr_models *)(intptr_t)m;
    char *l = dup_utf(env, lang);
    const char *useLang = resolve_single_lang(models, l);
    char err[512] = {0};
    tinyasr_file *f = tinyasr_file_new(models, useLang, (uint32_t)beam, err, sizeof err);
    if (f == NULL && err[0] != '\0') {
        set_error(err);
        __android_log_print(ANDROID_LOG_ERROR, "tinyasr", "tinyasr_file_new: %s", err);
    }
    free(l);
    return (jlong)(intptr_t)f;
}

JNIEXPORT void JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeFilePush(
    JNIEnv *env, jclass clazz, jlong f, jfloatArray pcm, jint n) {
    (void)clazz;
    if (f == 0 || pcm == NULL || n <= 0) return;
    jfloat *p = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (p == NULL) return;
    tinyasr_file_push((tinyasr_file *)(intptr_t)f, p, (size_t)n);
    (*env)->ReleaseFloatArrayElements(env, pcm, p, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeFileFinish(JNIEnv *env, jclass clazz, jlong f) {
    (void)env;
    (void)clazz;
    if (f == 0) return;
    tinyasr_file_finish((tinyasr_file *)(intptr_t)f);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeFileNext(JNIEnv *env, jclass clazz, jlong f) {
    (void)clazz;
    if (f == 0) return NULL;
    const char *r = tinyasr_file_next((tinyasr_file *)(intptr_t)f);
    return r == NULL ? NULL : (*env)->NewStringUTF(env, r);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeFileLang(JNIEnv *env, jclass clazz, jlong f) {
    (void)clazz;
    if (f == 0) return NULL;
    const char *r = tinyasr_file_lang((const tinyasr_file *)(intptr_t)f);
    return r == NULL ? NULL : (*env)->NewStringUTF(env, r);
}

JNIEXPORT jfloat JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeFileProgress(JNIEnv *env, jclass clazz, jlong f) {
    (void)env;
    (void)clazz;
    return (jfloat)tinyasr_file_progress((const tinyasr_file *)(intptr_t)f);
}

JNIEXPORT void JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeFileFree(JNIEnv *env, jclass clazz, jlong f) {
    (void)env;
    (void)clazz;
    tinyasr_file_free((tinyasr_file *)(intptr_t)f);
}

/* ---- optional tinylid language identification --------------------------- */

JNIEXPORT jlong JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeLidLoad(
    JNIEnv *env, jclass clazz, jstring lidPath, jstring vadPath) {
    (void)clazz;
    set_error(NULL);
    char *lp = dup_utf(env, lidPath);
    char *vp = dup_utf(env, vadPath);
    size_t ln = 0, vn = 0;
    uint8_t *lb = read_file(lp, &ln);
    uint8_t *vb = vp != NULL ? read_file(vp, &vn) : NULL;
    free(lp);
    free(vp);

    TinylidModel *lid = NULL;
    if (lb != NULL) {
        lid = tinylid_load(lb, ln);
        if (lid != NULL && vb != NULL) {
            tinylid_set_vad(lid, vb, vn);
        }
        if (lid != NULL) {
            int big = pin_to_big_cores();
            int t = big > 0 ? big : 2;
            if (t > 4) t = 4;
            tinylid_set_threads(lid, (uint32_t)t);
        }
    }
    free(lb);
    free(vb);
    return (jlong)(intptr_t)lid;
}

JNIEXPORT jstring JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeLidDetect(
    JNIEnv *env, jclass clazz, jlong lid, jfloatArray pcm, jint n, jstring candidates) {
    (void)clazz;
    if (lid == 0 || pcm == NULL || n <= 0) return NULL;
    jfloat *p = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (p == NULL) return NULL;
    char *cand = dup_utf(env, candidates);
    char langOut[64] = {0};
    float prob = 0.0f;
    int32_t res = tinylid_detect(
        (const TinylidModel *)(intptr_t)lid, p, (size_t)n, cand, langOut, sizeof langOut, &prob);
    free(cand);
    (*env)->ReleaseFloatArrayElements(env, pcm, p, JNI_ABORT);
    if (res == 1 && langOut[0] != '\0') {
        return (*env)->NewStringUTF(env, langOut);
    }
    return NULL;
}

JNIEXPORT void JNICALL
Java_com_example_core_speech_TinyAsrNativeBridge_nativeLidFree(JNIEnv *env, jclass clazz, jlong lid) {
    (void)env;
    (void)clazz;
    tinylid_free((TinylidModel *)(intptr_t)lid);
}
