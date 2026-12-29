#include <jni.h>
#include <stdint.h>
#include "aaudio_output.h"

JNIEXPORT jlong JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeCreate(
        JNIEnv *env, jobject thiz, jint sample_rate, jint channels, jboolean low_latency, jint ring_frames) {
    (void)env;
    (void)thiz;
    return (jlong)(intptr_t)aaudio_output_create(sample_rate, channels, low_latency ? 1 : 0, ring_frames);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeDestroy(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle != 0) aaudio_output_destroy((AAudioOutputStream*)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeStart(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    return aaudio_output_start((AAudioOutputStream*)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativePause(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    return aaudio_output_pause((AAudioOutputStream*)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeFlush(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    return aaudio_output_flush((AAudioOutputStream*)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeWriteDirectFloat(
        JNIEnv *env, jobject thiz, jlong handle, jobject buf, jint byte_offset, jint frames) {
    (void)thiz;
    if (handle == 0 || !buf || frames <= 0) return 0;
    uint8_t* base = (uint8_t*)(*env)->GetDirectBufferAddress(env, buf);
    if (!base) return 0;
    return aaudio_output_write_float((AAudioOutputStream*)(intptr_t)handle, (const float*)(base + byte_offset), frames);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeGetSampleRate(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    return aaudio_output_get_sample_rate((const AAudioOutputStream*)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeGetBufferSizeFrames(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    return aaudio_output_get_buffer_size_frames((const AAudioOutputStream*)(intptr_t)handle);
}

JNIEXPORT jlong JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeGetXrunCount(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    return (jlong)aaudio_output_get_xrun_count((const AAudioOutputStream*)(intptr_t)handle);
}

JNIEXPORT jdouble JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeGetLatencyMs(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    return (jdouble)aaudio_output_get_latency_ms((const AAudioOutputStream*)(intptr_t)handle);
}

JNIEXPORT jboolean JNICALL
Java_com_ztftrue_music_play_NativeAudioBackend_nativeHasError(JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    return aaudio_output_has_error((const AAudioOutputStream*)(intptr_t)handle) ? JNI_TRUE : JNI_FALSE;
}
