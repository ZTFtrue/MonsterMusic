#include <jni.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <android/log.h>
#include "biquad_filter.h"
#include "fft.h"

#define TAG "MonsterAudioNative"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

// =========================================================================
// EqualizerAudioProcessor Native JNI Methods
// =========================================================================

JNIEXPORT jlong JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_initNativeEqualizer(
        JNIEnv *env, jobject thiz, jint channel_count, jint band_count, jfloat sample_rate) {
    (void)env;
    (void)thiz;
    BiquadEqualizer* eq = biquad_equalizer_create(channel_count, band_count, sample_rate);
    return (jlong)(intptr_t)eq;
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_freeNativeEqualizer(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_destroy(eq);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_resetNativeEqualizer(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_reset(eq);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_resetLimiterNative(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_reset_limiter(eq);
}

JNIEXPORT jfloat JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_getLimiterEnvelopeNative(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0) return 1.0f;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    return eq->limiter_envelope;
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_configureBandNative(
        JNIEnv *env, jobject thiz, jlong handle, jint channel, jint band,
        jint type, jfloat center_freq, jfloat sample_rate, jfloat q, jfloat gain_db) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_configure_band(eq, channel, band, type, center_freq, sample_rate, q, gain_db);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setEchoParamsNative(
        JNIEnv *env, jobject thiz, jlong handle, jfloat delay_time, jfloat decay, jboolean feedback, jfloat sample_rate) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_echo_params(eq, delay_time, decay, feedback ? 1 : 0, sample_rate);
}

JNIEXPORT jboolean JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_hasPendingGainNative(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    const BiquadEqualizer *eq = (const BiquadEqualizer *)(intptr_t)handle;
    return eq && (eq->lookahead_fill || eq->transitions_pending || eq->limiter_envelope > 1.0 ||
        fabsf(eq->preamp_current_gain - 1.0f) > 1e-5f ||
        fabsf(eq->replay_gain_current - 1.0f) > 1e-5f ||
        fabsf(eq->eq_headroom_current - 1.0f) > 1e-4f);
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_processPcmDirectNative(
        JNIEnv *env, jobject thiz, jlong handle,
        jobject input_buffer, jint input_offset, jobject output_buffer,
        jint frames_count, jint channel_count, jint encoding,
        jboolean eq_active, jboolean echo_active, jint fade_position,
        jfloatArray vis_array) {
    (void)thiz;
    if (handle == 0 || !input_buffer || !output_buffer || frames_count <= 0) {
        return 0;
    }

    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    void* in_ptr = (*env)->GetDirectBufferAddress(env, input_buffer);
    void* out_ptr = (*env)->GetDirectBufferAddress(env, output_buffer);

    if (!in_ptr || !out_ptr) {
        return 0;
    }

    // Kotlin supplies a byte position within the direct PCM buffer.
    if (input_offset < 0 || channel_count <= 0 || channel_count > 32) return 0;
    if (input_offset != 0) {
        jlong bytes = (jlong)frames_count * channel_count * (encoding == 1 ? 4 : 2);
        if (bytes + input_offset > (*env)->GetDirectBufferCapacity(env, input_buffer)) return 0;
        in_ptr = (unsigned char*)in_ptr + input_offset;
    }

    float* vis_ptr = NULL;
    int max_vis = 0;
    int actual_vis = 0;

    if (vis_array != NULL) {
        max_vis = (*env)->GetArrayLength(env, vis_array);
        vis_ptr = (*env)->GetPrimitiveArrayCritical(env, vis_array, NULL);
    }

    // Bypassed buffers advance the same startup ramp as processed buffers.
    eq->fade_in_pos = fade_position;
    int produced = biquad_equalizer_process_pcm(
        eq,
        in_ptr,
        out_ptr,
        frames_count,
        channel_count,
        encoding,
        eq_active ? 1 : 0,
        echo_active ? 1 : 0,
        vis_ptr,
        max_vis,
        &actual_vis
    );

    if (vis_ptr != NULL) {
        (*env)->ReleasePrimitiveArrayCritical(env, vis_array, vis_ptr, 0);
    }

    return produced;
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_drainCapacityNative(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    BiquadEqualizer *eq = (BiquadEqualizer *)(intptr_t)handle;
    return eq ? eq->fft_size + eq->lookahead : 0;
}

JNIEXPORT jint JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_drainNative(
        JNIEnv *env, jobject thiz, jlong handle, jobject output, jint channels,
        jint encoding, jboolean active, jboolean echo, jboolean gapless) {
    (void)thiz;
    BiquadEqualizer *eq = (BiquadEqualizer *)(intptr_t)handle;
    if (!eq || !output || channels <= 0 ||
        (*env)->GetDirectBufferCapacity(env,output) < (jlong)(eq->fft_size+eq->lookahead)*channels*(encoding ? 4 : 2))
        return 0;
    return biquad_equalizer_drain_stream(eq,(*env)->GetDirectBufferAddress(env,output),
                                  channels,encoding,active,echo,gapless);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setEqualizerTypeNative(
        JNIEnv *env, jobject thiz, jlong handle, jint type) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_type(eq, type);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setBassBoostNative(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled, jfloat strength) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_bass_boost_params(eq, enabled ? 1 : 0, strength);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setVirtualizerNative(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled, jfloat strength) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_virtualizer_params(eq, enabled ? 1 : 0, strength);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setReverbNative(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled,
        jfloat room_size, jfloat damping, jfloat mix) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_reverb_params(eq, enabled ? 1 : 0, room_size, damping, mix);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setChorusNative(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled,
        jfloat rate, jfloat depth, jfloat mix) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_chorus_params(eq, enabled ? 1 : 0, rate, depth, mix);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setFlangerNative(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled,
        jfloat rate, jfloat depth, jfloat feedback, jfloat mix) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_flanger_params(eq, enabled ? 1 : 0, rate, depth, feedback, mix);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setPolyphonyNative(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled,
        jint semitones, jfloat detune_cents, jfloat mix) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_polyphony_params(eq, enabled ? 1 : 0, semitones, detune_cents, mix);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setDelayNative(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled,
        jfloat delay_time, jfloat feedback, jfloat mix) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_delay_params(eq, enabled ? 1 : 0, delay_time, feedback, mix);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setReplayGainNative(
        JNIEnv *env, jobject thiz, jlong handle, jfloat gain_db) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_replay_gain(eq, gain_db);
}

// =========================================================================

// Native FFT JNI Methods
// =========================================================================

JNIEXPORT jlong JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_initNativeFft(
        JNIEnv *env, jobject thiz, jint size) {
    (void)env;
    (void)thiz;
    FftContext* ctx = fft_create(size);
    return (jlong)(intptr_t)ctx;
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_freeNativeFft(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    FftContext* ctx = (FftContext*)(intptr_t)handle;
    fft_destroy(ctx);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_processNativeFft(
        JNIEnv *env, jobject thiz, jlong handle,
        jfloatArray input_array, jfloatArray output_array) {
    (void)thiz;
    if (handle == 0 || !input_array || !output_array) return;

    FftContext* ctx = (FftContext*)(intptr_t)handle;
    jfloat* in_ptr = (*env)->GetPrimitiveArrayCritical(env, input_array, NULL);
    jfloat* out_ptr = (*env)->GetPrimitiveArrayCritical(env, output_array, NULL);

    if (in_ptr && out_ptr) {
        fft_process(ctx, in_ptr, out_ptr);
    }

    if (out_ptr) {
        (*env)->ReleasePrimitiveArrayCritical(env, output_array, out_ptr, 0);
    }
    if (in_ptr) {
        (*env)->ReleasePrimitiveArrayCritical(env, input_array, in_ptr, JNI_ABORT);
    }
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_processFftAndDownsampleNative(
        JNIEnv *env, jobject thiz, jlong handle,
        jfloatArray input_array, jfloatArray output_array,
        jint target_size, jfloat min_db, jboolean need_normalize,
        jboolean need_positive, jfloat ref_value, jfloat tilt_factor,
        jint sample_rate) {
    (void)thiz;
    if (handle == 0 || !input_array || !output_array) return;

    FftContext* ctx = (FftContext*)(intptr_t)handle;
    jfloat* in_ptr = (*env)->GetPrimitiveArrayCritical(env, input_array, NULL);
    jfloat* out_ptr = (*env)->GetPrimitiveArrayCritical(env, output_array, NULL);

    if (in_ptr && out_ptr) {
        fft_process_and_downsample(
            ctx, in_ptr, out_ptr,
            target_size, min_db, need_normalize ? 1 : 0, need_positive ? 1 : 0,
            ref_value, tilt_factor, sample_rate
        );
    }

    if (out_ptr) {
        (*env)->ReleasePrimitiveArrayCritical(env, output_array, out_ptr, 0);
    }
    if (in_ptr) {
        (*env)->ReleasePrimitiveArrayCritical(env, input_array, in_ptr, JNI_ABORT);
    }
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_SoundUtils_downsampleMagnitudesNative(
        JNIEnv *env, jobject thiz,
        jfloatArray magnitudes_array, jfloatArray downsampled_array,
        jint target_size, jfloat min_db, jboolean need_normalize,
        jboolean need_positive, jfloat ref_value, jfloat tilt_factor,
        jint sample_rate) {
    (void)thiz;
    if (!magnitudes_array || !downsampled_array) return;

    int total_size = (*env)->GetArrayLength(env, magnitudes_array);
    jfloat* mag_ptr = (*env)->GetPrimitiveArrayCritical(env, magnitudes_array, NULL);
    jfloat* out_ptr = (*env)->GetPrimitiveArrayCritical(env, downsampled_array, NULL);

    if (mag_ptr && out_ptr) {
        downsample_magnitudes(
            mag_ptr, total_size, out_ptr,
            target_size, min_db, need_normalize ? 1 : 0, need_positive ? 1 : 0,
            ref_value, tilt_factor, sample_rate
        );
    }

    if (out_ptr) {
        (*env)->ReleasePrimitiveArrayCritical(env, downsampled_array, out_ptr, 0);
    }
    if (mag_ptr) {
        (*env)->ReleasePrimitiveArrayCritical(env, magnitudes_array, mag_ptr, JNI_ABORT);
    }
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setPreampNative(
        JNIEnv *env, jobject thiz, jlong handle, jboolean enabled, jfloat gain_db) {
    (void)env;
    (void)thiz;
    if (handle == 0) return;
    BiquadEqualizer* eq = (BiquadEqualizer*)(intptr_t)handle;
    biquad_equalizer_set_preamp_params(eq, enabled ? 1 : 0, gain_db);
}

JNIEXPORT void JNICALL
Java_com_ztftrue_music_effects_EqualizerAudioProcessor_setPeakNative(
        JNIEnv *env, jobject self, jlong handle, jfloat db, jfloat release, jboolean force, jboolean safe) {
    BiquadEqualizer *eq = (BiquadEqualizer*)(intptr_t)handle;
    if (!eq) return;
    if (eq->safe_effects != safe || eq->force_limit != force) eq->response_dirty = 1;
    eq->safe_effects = safe;
    eq->force_limit = force;
    // Keep the existing reconstruction margin and default ceiling.
    eq->ceiling = .85 * pow(10., (fmin(-1.,fmax(-12.,db))+1.)/20.);
    eq->release_scale = 120. / fmin(600.,fmax(60.,release));
}

JNIEXPORT jfloatArray JNICALL
Java_com_ztftrue_music_effects_Studio_response(JNIEnv *env, jobject self, jfloatArray params, jint rate) {
    jsize count = (*env)->GetArrayLength(env,params);
    if (count > 40 || count % 4 || rate < 1) return NULL;
    float args[40], curve[201] = {0};
    (*env)->GetFloatArrayRegion(env,params,0,count,args);
    for (int b=0;b<count;b+=4) {
        BiquadFilter f={0};
        biquad_configure(&f,(int)args[b],args[b+1],rate,args[b+2],args[b+3]);
        for (int i=0;i<=200;i++) {
            double w=2*M_PI*20*pow(1000.,i/200.)/rate;
            double c=cos(w),s=sin(w),c2=cos(2*w),s2=sin(2*w);
            double num=hypot(f.b0+f.b1*c+f.b2*c2,f.b1*s+f.b2*s2);
            double den=hypot(1+f.a1*c+f.a2*c2,f.a1*s+f.a2*s2);
            curve[i]+=20*log10(fmax(1e-6,num)/fmax(1e-6,den));
        }
    }
    jfloatArray out=(*env)->NewFloatArray(env,201);
    if(out) (*env)->SetFloatArrayRegion(env,out,0,201,curve);
    return out;
}
