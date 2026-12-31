#include <jni.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

typedef struct {
    tinyasr_models *models;
    tinyasr_file *file;
    tinyasr_session *live;
    float hp_x;
    float hp_y;
    float agc_gain;
    float agc_noise;
} Run;

/* Transparent DC-blocker (~12 Hz) + slow speech-leveler + soft limiter (never modifies saved WAV). */
static void normalize_speech(Run *run, float *pcm, size_t total) {
    const size_t step = 1600; /* 100 ms at 16 kHz: preserves natural syllable/phoneme envelope */
    for (size_t off = 0; off < total; off += step) {
        size_t len = total - off;
        if (len > step) len = step;
        float *frame = pcm + off;
        double sum2 = 0.0;
        for (size_t i = 0; i < len; ++i) {
            float x = frame[i];
            float y = 0.995f * (run->hp_y + x - run->hp_x);
            run->hp_x = x;
            run->hp_y = y;
            frame[i] = y;
            sum2 += (double) y * (double) y;
        }
        float rms = sqrtf((float) (sum2 / (double) len));
        if (rms > 1e-5f) {
            if (rms < run->agc_noise * 1.4f) {
                run->agc_noise = 0.95f * run->agc_noise + 0.05f * rms;
            } else if (rms < run->agc_noise * 2.5f) {
                run->agc_noise = 0.995f * run->agc_noise + 0.005f * rms;
            }
            if (run->agc_noise < 0.001f) run->agc_noise = 0.001f;
            if (run->agc_noise > 0.020f) run->agc_noise = 0.020f;
        }
        float prev_gain = run->agc_gain;
        if (rms > run->agc_noise * 1.6f && rms > 0.003f) {
            float desired = 0.095f / rms;
            if (desired < 1.0f) desired = 1.0f;
            if (desired > 4.0f) desired = 4.0f;
            float alpha = desired < prev_gain ? 0.12f : 0.04f;
            run->agc_gain = prev_gain + alpha * (desired - prev_gain);
        }
        if (prev_gain > 1.001f || run->agc_gain > 1.001f) {
            float dg = (run->agc_gain - prev_gain) / (float) len;
            for (size_t i = 0; i < len; ++i) {
                float v = frame[i] * (prev_gain + dg * (float) i);
                if (v > 0.90f) {
                    v = 0.90f + 0.10f * tanhf((v - 0.90f) / 0.10f);
                } else if (v < -0.90f) {
                    v = -0.90f - 0.10f * tanhf((-v - 0.90f) / 0.10f);
                }
                frame[i] = v;
            }
        }
    }
}

static void fail(JNIEnv *env, const char *message) {
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (cls) (*env)->ThrowNew(env, cls, message && *message ? message : "TinyASR error");
}

JNIEXPORT jlong JNICALL
Java_org_locallecture_recorder_NativeAsr_open(JNIEnv *env, jclass cls, jstring model,
                                               jstring vad, jstring language, jboolean live) {
    (void) cls;
    const char *m = (*env)->GetStringUTFChars(env, model, NULL);
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    const char *l = (*env)->GetStringUTFChars(env, language, NULL);
    if (!m || !v || !l) {
        if (m) (*env)->ReleaseStringUTFChars(env, model, m);
        if (v) (*env)->ReleaseStringUTFChars(env, vad, v);
        if (l) (*env)->ReleaseStringUTFChars(env, language, l);
        return 0;
    }
    char err[512] = {0};
    Run *run = (Run *) calloc(1, sizeof(Run));
    if (run) {
        run->agc_gain = 1.0f;
        run->agc_noise = 0.006f;
        run->models = tinyasr_load_file(m, v, err, sizeof(err));
    }
    if (run && run->models) {
        tinyasr_set_threads(run->models, 2);
        if (live) {
            run->live = tinyasr_session_new(run->models, l, NULL, 2, 1, err, sizeof(err));
        } else {
            run->file = tinyasr_file_new(run->models, l, 4, err, sizeof(err));
        }
    }
    (*env)->ReleaseStringUTFChars(env, model, m);
    (*env)->ReleaseStringUTFChars(env, vad, v);
    (*env)->ReleaseStringUTFChars(env, language, l);
    if (!run || !run->models || (!run->file && !run->live)) {
        if (run) {
            if (run->models) tinyasr_free(run->models);
            free(run);
        }
        fail(env, *err ? err : "Unable to initialize the speech model");
        return 0;
    }
    return (jlong) (intptr_t) run;
}

static jbyteArray utf8(JNIEnv *env, const char *result) {
    if (!result) return NULL;
    size_t len = strlen(result);
    jbyteArray bytes = (*env)->NewByteArray(env, (jsize) len);
    if (bytes) (*env)->SetByteArrayRegion(env, bytes, 0, (jsize) len, (const jbyte *) result);
    return bytes;
}

JNIEXPORT jbyteArray JNICALL
Java_org_locallecture_recorder_NativeAsr_push(JNIEnv *env, jclass cls, jlong handle,
                                               jbyteArray input, jint length) {
    (void) cls;
    Run *run = (Run *) (intptr_t) handle;
    if (!run || length <= 0 || length > (*env)->GetArrayLength(env, input) || (length & 1)) {
        fail(env, "Invalid audio buffer");
        return NULL;
    }
    size_t n = (size_t) length / 2;
    float *pcm = (float *) malloc(n * sizeof(float));
    jbyte *data = (*env)->GetByteArrayElements(env, input, NULL);
    if (!pcm || !data) {
        free(pcm);
        if (data) (*env)->ReleaseByteArrayElements(env, input, data, JNI_ABORT);
        fail(env, "Not enough memory to process audio");
        return NULL;
    }
    for (size_t i = 0; i < n; ++i) {
        uint16_t u = (uint8_t) data[2*i] | ((uint16_t) (uint8_t) data[2*i+1] << 8);
        pcm[i] = (float) ((int16_t) u) / 32768.0f;
    }
    (*env)->ReleaseByteArrayElements(env, input, data, JNI_ABORT);
    normalize_speech(run, pcm, n);
    jbyteArray result = NULL;
    if (run->live) result = utf8(env, tinyasr_session_push(run->live, pcm, n));
    else tinyasr_file_push(run->file, pcm, n);
    free(pcm);
    return result;
}

JNIEXPORT jbyteArray JNICALL
Java_org_locallecture_recorder_NativeAsr_next(JNIEnv *env, jclass cls, jlong handle) {
    (void) cls;
    Run *run = (Run *) (intptr_t) handle;
    if (!run || !run->file) return NULL;
    return utf8(env, tinyasr_file_next(run->file));
}

JNIEXPORT void JNICALL
Java_org_locallecture_recorder_NativeAsr_finish(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    Run *run = (Run *) (intptr_t) handle;
    if (run && run->file) tinyasr_file_finish(run->file);
}

JNIEXPORT void JNICALL
Java_org_locallecture_recorder_NativeAsr_close(JNIEnv *env, jclass cls, jlong handle) {
    (void) env; (void) cls;
    Run *run = (Run *) (intptr_t) handle;
    if (!run) return;
    if (run->live) tinyasr_session_free(run->live);
    if (run->file) tinyasr_file_free(run->file);
    if (run->models) tinyasr_free(run->models);
    free(run);
}
