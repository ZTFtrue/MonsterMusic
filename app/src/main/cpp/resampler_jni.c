#include <jni.h>
#include <stdint.h>
#include "resampler.h"

JNIEXPORT jboolean JNICALL
Java_com_ztftrue_music_play_RateConverter_nativeIsNeonAvailable(JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return resampler_is_neon_available() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_ztftrue_music_play_RateConverter_nativeCreate(
        JNIEnv *env, jobject thiz, jint from_rate, jint to_rate, jint channels, jint mix_mode) {
    (void)env;
    (void)thiz;
    Resampler* r = resampler_create(from_rate, to_rate, channels, mix_mode);
    return (jlong)(intptr_t)r;
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_play_RateConverter_nativeDestroy(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle != 0) {
        resampler_destroy((Resampler*)(intptr_t)handle);
    }
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_play_RateConverter_nativeReset(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle != 0) {
        resampler_reset((Resampler*)(intptr_t)handle);
    }
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_play_RateConverter_nativeSetSimdEnabled(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled) {
    (void)env;
    (void)thiz;
    if (handle != 0) {
        resampler_set_simd_enabled((Resampler*)(intptr_t)handle, enabled ? 1 : 0);
    }
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_RateConverter_nativeMaxOutputFrames(
        JNIEnv *env, jobject thiz, jlong handle, jint in_frames, jboolean flush) {
    (void)env;
    (void)thiz;
    if (handle == 0) return 0;
    return resampler_max_output_frames((const Resampler*)(intptr_t)handle, in_frames, flush ? 1 : 0);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_RateConverter_nativeProcessDirect(
        JNIEnv *env, jobject thiz, jlong handle,
        jobject in_buf, jint in_byte_offset, jint in_frames,
        jboolean is_float, jobject out_buf, jint out_capacity_frames, jboolean flush) {
    (void)thiz;
    if (handle == 0 || !out_buf) return 0;
    Resampler* r = (Resampler*)(intptr_t)handle;

    const void* in_ptr = NULL;
    if (in_buf != NULL && in_frames > 0) {
        uint8_t* base = (uint8_t*)(*env)->GetDirectBufferAddress(env, in_buf);
        if (base) {
            in_ptr = base + in_byte_offset;
        }
    }

    float* out_ptr = (float*)(*env)->GetDirectBufferAddress(env, out_buf);
    if (!out_ptr) return 0;

    return resampler_process(r, in_ptr, in_frames, is_float ? 1 : 0, out_ptr, out_capacity_frames, flush ? 1 : 0);
}
