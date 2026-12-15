#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include "midi_synth.h"

JNIEXPORT jlong JNICALL
Java_com_ztftrue_music_play_MidiNative_nativeCreate(
        JNIEnv *env, jobject thiz, jbyteArray midi_bytes, jstring sf2_path) {
    (void)thiz;
    if (!midi_bytes) return 0;

    jsize len = (*env)->GetArrayLength(env, midi_bytes);
    if (len <= 0) return 0;

    jbyte *bytes = (*env)->GetByteArrayElements(env, midi_bytes, NULL);
    if (!bytes) return 0;

    const char *c_sf2 = NULL;
    if (sf2_path != NULL) {
        c_sf2 = (*env)->GetStringUTFChars(env, sf2_path, NULL);
    }

    MidiSynthContext *ctx = midi_synth_create((const uint8_t *)bytes, (size_t)len, c_sf2);

    if (sf2_path != NULL && c_sf2 != NULL) {
        (*env)->ReleaseStringUTFChars(env, sf2_path, c_sf2);
    }
    (*env)->ReleaseByteArrayElements(env, midi_bytes, bytes, JNI_ABORT);

    return (jlong)(intptr_t)ctx;
}

JNIEXPORT jlong JNICALL
Java_com_ztftrue_music_play_MidiNative_nativeGetTotalFrames(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0) return 0;
    return (jlong)midi_synth_get_total_frames((const MidiSynthContext *)(intptr_t)handle);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_play_MidiNative_nativeSeek(
        JNIEnv *env, jobject thiz, jlong handle, jlong target_frame) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    midi_synth_seek((MidiSynthContext *)(intptr_t)handle, (int64_t)target_frame);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_play_MidiNative_nativeRender(
        JNIEnv *env, jobject thiz, jlong handle, jbyteArray out_buffer, jint num_frames) {
    (void)thiz;
    if (handle == 0 || !out_buffer || num_frames <= 0) return 0;

    jsize buf_len = (*env)->GetArrayLength(env, out_buffer);
    int max_frames = buf_len / 4; // 2 channels * 2 bytes
    if (num_frames > max_frames) num_frames = max_frames;
    if (num_frames <= 0) return 0;

    jbyte *buf = (*env)->GetByteArrayElements(env, out_buffer, NULL);
    if (!buf) return 0;

    int rendered = midi_synth_render(
            (MidiSynthContext *)(intptr_t)handle,
            (int16_t *)buf,
            num_frames
    );

    (*env)->ReleaseByteArrayElements(env, out_buffer, buf, 0);
    return rendered * 4; // return bytes written
}

JNIEXPORT jboolean JNICALL
Java_com_ztftrue_music_play_MidiNative_nativeReloadSf2(
        JNIEnv *env, jobject thiz, jlong handle, jstring sf2_path) {
    (void)thiz;
    if (handle == 0) return JNI_FALSE;
    const char *c_sf2 = NULL;
    if (sf2_path != NULL) {
        c_sf2 = (*env)->GetStringUTFChars(env, sf2_path, NULL);
    }
    int ok = midi_synth_reload_sf2((MidiSynthContext *)(intptr_t)handle, c_sf2);
    if (sf2_path != NULL && c_sf2 != NULL) {
        (*env)->ReleaseStringUTFChars(env, sf2_path, c_sf2);
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_play_MidiNative_nativeDestroy(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    midi_synth_destroy((MidiSynthContext *)(intptr_t)handle);
}
