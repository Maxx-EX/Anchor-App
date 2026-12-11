// 离线朗读：把 espeak-ng 挂到 JNI 上，吐出 16 位单声道 PCM，交给 Kotlin 用 AudioTrack 播
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "espeak-ng/speak_lib.h"
#include "master.h"

static short *g_pcm = NULL;
static int g_len = 0;
static int g_cap = 0;
static int g_rate = 22050;
static volatile int g_busy = 0;

static int on_wav(short *wav, int n, espeak_EVENT *ev) {
    (void) ev;
    if (!wav || n <= 0) return 0;
    if (g_len + n > g_cap) {
        int cap = (g_len + n) * 2 + 4096;
        short *p = (short *) realloc(g_pcm, (size_t) cap * sizeof(short));
        if (!p) return 1;
        g_pcm = p;
        g_cap = cap;
    }
    memcpy(g_pcm + g_len, wav, (size_t) n * sizeof(short));
    g_len += n;
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_OfflineTts_nInit(JNIEnv *env, jobject thiz, jstring dir) {
    (void) thiz;
    const char *p = (*env)->GetStringUTFChars(env, dir, NULL);
    if (!p) return -1;
    int rate = espeak_Initialize(AUDIO_OUTPUT_SYNCHRONOUS, 400, p, 0);
    (*env)->ReleaseStringUTFChars(env, dir, p);
    if (rate <= 0) return -1;
    g_rate = rate;
    espeak_SetSynthCallback(on_wav);
    return rate;
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_OfflineTts_nVoice(JNIEnv *env, jobject thiz, jstring name) {
    (void) thiz;
    const char *p = (*env)->GetStringUTFChars(env, name, NULL);
    if (!p) return -1;
    int r = espeak_SetVoiceByName(p);
    (*env)->ReleaseStringUTFChars(env, name, p);
    return r;
}

JNIEXPORT void JNICALL
Java_com_maxx_anchor_OfflineTts_nTune(JNIEnv *env, jobject thiz, jint rate, jint pitch) {
    (void) env;
    (void) thiz;
    espeak_SetParameter(espeakRATE, rate, 0);
    espeak_SetParameter(espeakPITCH, pitch, 0);
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_OfflineTts_nRate(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    return g_rate;
}

JNIEXPORT jbyteArray JNICALL
Java_com_maxx_anchor_OfflineTts_nSynth(JNIEnv *env, jobject thiz, jstring text) {
    (void) thiz;
    if (g_busy) return NULL;
    g_busy = 1;
    g_len = 0;
    const char *p = (*env)->GetStringUTFChars(env, text, NULL);
    jbyteArray out = NULL;
    if (p) {
        unsigned int id = 0;
        espeak_Synth(p, strlen(p) + 1, 0, POS_CHARACTER, 0,
                     espeakCHARS_UTF8, &id, NULL);
        espeak_Synchronize();
        (*env)->ReleaseStringUTFChars(env, text, p);
        if (g_len > 0) master_pcm(g_pcm, &g_len, g_rate);
        if (g_len > 0) {
            out = (*env)->NewByteArray(env, g_len * 2);
            if (out) (*env)->SetByteArrayRegion(env, out, 0, g_len * 2, (const jbyte *) g_pcm);
        }
    }
    g_busy = 0;
    return out;
}

JNIEXPORT void JNICALL
Java_com_maxx_anchor_OfflineTts_nShutdown(JNIEnv *env, jobject thiz) {
    (void) env;
    (void) thiz;
    espeak_Terminate();
    free(g_pcm);
    g_pcm = NULL;
    g_len = 0;
    g_cap = 0;
}