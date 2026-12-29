// JNI bridge between com.asis.reev.stt.TinyAsr and the tinyasr C API (GPL-3.0-or-later).
// Built by tools/build_tinyasr.sh. All calls for one model come from a single worker thread.
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <string.h>
#include "tinyasr.h"

#define FN(name) JNICALL Java_com_asis_reev_stt_TinyAsr_##name

static void fail(JNIEnv *env, const char *msg) {
    jclass c = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (c != NULL) (*env)->ThrowNew(env, c, msg[0] ? msg : "TinyASR failed");
}

// The JSON goes back as bytes: NewStringUTF expects modified UTF-8, which breaks on 4-byte characters.
static jbyteArray bytes(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    jsize n = (jsize)strlen(s);
    jbyteArray a = (*env)->NewByteArray(env, n);
    if (a != NULL) (*env)->SetByteArrayRegion(env, a, 0, n, (const jbyte *)s);
    return a;
}

// Pins the calling thread (and the helper threads it starts) to the fastest cores. Returns how many, 0 if unknown.
static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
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
    for (int i = 0; i < n; i++) if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    if (big > 0 && sched_setaffinity(0, sizeof set, &set) != 0) return 0;
    return big;
}

JNIEXPORT jlong FN(load)(JNIEnv *env, jobject self, jstring model, jstring vad) {
    (void)self;
    char err[512] = "";
    const char *m = (*env)->GetStringUTFChars(env, model, NULL);
    if (m == NULL) return 0;
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    if (v == NULL) { (*env)->ReleaseStringUTFChars(env, model, m); return 0; }
    tinyasr_models *h = tinyasr_load_file(m, v, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, model, m);
    (*env)->ReleaseStringUTFChars(env, vad, v);
    if (h == NULL) { fail(env, err); return 0; }
    int big = pin_to_big_cores();
    tinyasr_set_threads(h, big < 1 ? 1 : big > 4 ? 4 : (uint32_t)big);
    return (jlong)(intptr_t)h;
}

JNIEXPORT void FN(free)(JNIEnv *env, jobject self, jlong h) {
    (void)env; (void)self;
    tinyasr_free((tinyasr_models *)(intptr_t)h);
}

JNIEXPORT jlong FN(open)(JNIEnv *env, jobject self, jlong h, jstring lang) {
    (void)self;
    char err[512] = "";
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    if (l == NULL) return 0;
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *)(intptr_t)h, l, NULL, 0, 0, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    if (s == NULL) fail(env, err);
    return (jlong)(intptr_t)s;
}

JNIEXPORT jbyteArray FN(push)(JNIEnv *env, jobject self, jlong s, jfloatArray pcm) {
    (void)self;
    jsize n = (*env)->GetArrayLength(env, pcm);
    // Not a critical section: decoding here can take long enough to hold up the garbage collector.
    jfloat *p = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (p == NULL) return NULL;
    const char *json = tinyasr_session_push((tinyasr_session *)(intptr_t)s, p, (size_t)n);
    (*env)->ReleaseFloatArrayElements(env, pcm, p, JNI_ABORT);
    return bytes(env, json);
}

JNIEXPORT jbyteArray FN(finish)(JNIEnv *env, jobject self, jlong s) {
    (void)self;
    return bytes(env, tinyasr_session_finish((tinyasr_session *)(intptr_t)s));
}

JNIEXPORT void FN(close)(JNIEnv *env, jobject self, jlong s) {
    (void)env; (void)self;
    tinyasr_session_free((tinyasr_session *)(intptr_t)s);
}
