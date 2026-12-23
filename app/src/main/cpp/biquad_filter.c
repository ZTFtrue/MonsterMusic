#include "biquad_filter.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif



// =========================================================================
// Single Biquad Filter Implementation
// =========================================================================

void biquad_reset(BiquadFilter* filter) {
    if (!filter) return;
    filter->x1 = 0.0f;
    filter->x2 = 0.0f;
    filter->y1 = 0.0f;
    filter->y2 = 0.0f;
}

void biquad_configure(BiquadFilter* filter, int type, float center_freq, float sample_rate, float Q, float gainDB) {
    if (!filter || sample_rate <= 0.0f) return;
    if (Q <= 0.0f) {
        Q = 1e-9f;
    }

    // Peak filter with ~0 dB gain is transparent identity
    if (type == BIQUAD_PEAK && fabsf(gainDB) < 0.01f) {
        filter->b0 = 1.0f;
        filter->b1 = 0.0f;
        filter->b2 = 0.0f;
        filter->a1 = 0.0f;
        filter->a2 = 0.0f;
        return;
    }

    // Nyquist guard: frequencies above 0.45 * sample_rate cannot be safely
    // realized by IIR biquad filters without pole divergence or severe cramping.
    // For peaking filters above the track's audible Nyquist band, treat as pass-through.
    float max_safe_freq = sample_rate * 0.45f;
    if (center_freq > max_safe_freq) {
        if (type == BIQUAD_PEAK || type == BIQUAD_NOTCH || type == BIQUAD_BANDPASS) {
            filter->b0 = 1.0f;
            filter->b1 = 0.0f;
            filter->b2 = 0.0f;
            filter->a1 = 0.0f;
            filter->a2 = 0.0f;
            return;
        } else {
            center_freq = max_safe_freq;
        }
    }
    if (center_freq < 10.0f) {
        center_freq = 10.0f;
    }

    float gain_abs = powf(10.0f, gainDB / 40.0f);
    double omega = 2.0 * M_PI * (double)center_freq / (double)sample_rate;
    float sn = (float)sin(omega);
    float cs = (float)cos(omega);
    float alpha = sn / (2.0f * Q);
    float beta = sqrtf(gain_abs + gain_abs);

    float a0 = 1.0f, a1 = 0.0f, a2 = 0.0f;
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;

    switch (type) {
        case BIQUAD_GAIN:
            b0 = gain_abs;
            a0 = 1.0f;
            a1 = a2 = b1 = b2 = 0.0f;
            break;
        case BIQUAD_BANDPASS:
            b0 = alpha;
            b1 = 0.0f;
            b2 = -alpha;
            a0 = 1.0f + alpha;
            a1 = -2.0f * cs;
            a2 = 1.0f - alpha;
            break;
        case BIQUAD_LOWPASS:
            b0 = (1.0f - cs) / 2.0f;
            b1 = 1.0f - cs;
            b2 = (1.0f - cs) / 2.0f;
            a0 = 1.0f + alpha;
            a1 = -2.0f * cs;
            a2 = 1.0f - alpha;
            break;
        case BIQUAD_HIGHPASS:
            b0 = b2 = (1.0f + cs) / 2.0f;
            b1 = -(1.0f + cs);
            a0 = 1.0f + alpha;
            a1 = -2.0f * cs;
            a2 = 1.0f - alpha;
            break;
        case BIQUAD_NOTCH:
            b0 = 1.0f;
            b1 = -2.0f * cs;
            b2 = 1.0f;
            a0 = 1.0f + alpha;
            a1 = -2.0f * cs;
            a2 = 1.0f - alpha;
            break;
        case BIQUAD_PEAK:
            b0 = 1.0f + (alpha * gain_abs);
            b1 = -2.0f * cs;
            b2 = 1.0f - (alpha * gain_abs);
            a0 = 1.0f + (alpha / gain_abs);
            a1 = -2.0f * cs;
            a2 = 1.0f - (alpha / gain_abs);
            break;
        case BIQUAD_LOWSHELF:
            b0 = gain_abs * ((gain_abs + 1.0f) - (gain_abs - 1.0f) * cs + beta * sn);
            b1 = 2.0f * gain_abs * ((gain_abs - 1.0f) - (gain_abs + 1.0f) * cs);
            b2 = gain_abs * ((gain_abs + 1.0f) - (gain_abs - 1.0f) * cs - beta * sn);
            a0 = (gain_abs + 1.0f) + (gain_abs - 1.0f) * cs + beta * sn;
            a1 = -2.0f * ((gain_abs - 1.0f) + (gain_abs + 1.0f) * cs);
            a2 = (gain_abs + 1.0f) + (gain_abs - 1.0f) * cs - beta * sn;
            break;
        case BIQUAD_HIGHSHELF:
            b0 = gain_abs * ((gain_abs + 1.0f) + (gain_abs - 1.0f) * cs + beta * sn);
            b1 = -2.0f * gain_abs * ((gain_abs - 1.0f) + (gain_abs + 1.0f) * cs);
            b2 = gain_abs * ((gain_abs + 1.0f) + (gain_abs - 1.0f) * cs - beta * sn);
            a0 = (gain_abs + 1.0f) - (gain_abs - 1.0f) * cs + beta * sn;
            a1 = 2.0f * ((gain_abs - 1.0f) - (gain_abs + 1.0f) * cs);
            a2 = (gain_abs + 1.0f) - (gain_abs - 1.0f) * cs - beta * sn;
            break;
        default:
            b0 = 1.0f;
            b1 = b2 = a1 = a2 = 0.0f;
            a0 = 1.0f;
            break;
    }

    if (fabsf(a0) < 1e-9f) {
        filter->b0 = 1.0f;
        filter->b1 = filter->b2 = filter->a1 = filter->a2 = 0.0f;
        return;
    }

    // prescale filter constants
    filter->b0 = b0 / a0;
    filter->b1 = b1 / a0;
    filter->b2 = b2 / a0;
    filter->a1 = a1 / a0;
    filter->a2 = a2 / a0;
}

float biquad_filter_sample(BiquadFilter* filter, float x) {
    float y = filter->b0 * x + filter->b1 * filter->x1 + filter->b2 * filter->x2
              - filter->a1 * filter->y1 - filter->a2 * filter->y2;
    if (isnan(y) || isinf(y)) {
        y = 0.0f;
        filter->x1 = filter->x2 = filter->y1 = filter->y2 = 0.0f;
    } else if (fabsf(y) < 1e-15f) {
        y = 0.0f;
    }
    filter->x2 = filter->x1;
    filter->x1 = x;
    filter->y2 = filter->y1;
    filter->y1 = y;
    return y;
}

// =========================================================================
// Echo Delay Implementation
// =========================================================================

static void echo_delay_init(EchoDelay* echo, float sample_rate) {
    echo->buffer = NULL;
    echo->size = 0;
    echo->position = 0;
    echo->decay = 0.0f;
    echo->feedback = 0;
    echo->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
}

static void echo_delay_free(EchoDelay* echo) {
    if (echo->buffer) {
        free(echo->buffer);
        echo->buffer = NULL;
    }
    echo->size = 0;
    echo->position = 0;
}

static void echo_delay_set_params(EchoDelay* echo, float delay_time, float decay, int feedback, float sample_rate) {
    if (sample_rate > 0.0f) {
        echo->sample_rate = sample_rate;
    }
    echo->decay = decay < 0.0f ? 0.0f : (decay > 1.0f ? 1.0f : decay);
    echo->feedback = feedback;

    if (delay_time > 0.0f) {
        int new_size = (int)(echo->sample_rate * delay_time);
        if (new_size > 0 && new_size != echo->size) {
            float* new_buf = (float*) calloc(new_size, sizeof(float));
            if (new_buf) {
                if (echo->buffer && echo->size > 0) {
                    int copy_len = echo->size < new_size ? echo->size : new_size;
                    for (int i = 0; i < copy_len; i++) {
                        int src_idx = (echo->position + i) % echo->size;
                        new_buf[i] = echo->buffer[src_idx];
                    }
                    free(echo->buffer);
                }
                echo->buffer = new_buf;
                echo->size = new_size;
                echo->position = 0;
            }
        }
    }
}

static void echo_delay_reset(EchoDelay* echo) {
    if (echo->buffer && echo->size > 0) {
        memset(echo->buffer, 0, echo->size * sizeof(float));
    }
    echo->position = 0;
}

static void echo_delay_process(EchoDelay* echo, float* samples, int count) {
    if (!echo || !echo->buffer || echo->size <= 0) return;
    int buffer_len = echo->size;
    int cursor = echo->position;
    float decay = echo->decay;
    int feedback = echo->feedback;

    // When feedback is enabled, cap decay to 0.85 to strictly prevent infinite runaway
    if (feedback && decay > 0.85f) decay = 0.85f;

    for (int i = 0; i < count; i++) {
        float in = samples[i];
        if (isnan(in) || isinf(in)) in = 0.0f;
        float delay_sample = undenormalise(echo->buffer[cursor]);
        float out = in + (delay_sample * decay);
        samples[i] = soft_clip(out);
        echo->buffer[cursor] = undenormalise(soft_clip(feedback ? out : in));
        cursor++;
        if (cursor >= buffer_len) {
            cursor = 0;
        }
    }
    echo->position = cursor;
}

// =========================================================================
// Biquad Equalizer & PCM Pipeline Implementation
// =========================================================================

static void biquad_equalizer_update_fft_gains(BiquadEqualizer* eq) {
    if (!eq || !eq->fft_eq_gains) return;
    int half_size = eq->fft_size / 2;
    float sample_rate = eq->sample_rate > 0.0f ? eq->sample_rate : 44100.0f;
    float freq_step = sample_rate / (float)eq->fft_size;
    int band_count = eq->band_count;

    if (band_count <= 0) {
        for (int k = 0; k <= half_size; k++) eq->fft_eq_gains[k] = 1.0f;
        return;
    }

    for (int k = 0; k <= half_size; k++) {
        float f = (float)k * freq_step;
        float gain_db = 0.0f;

        if (f <= eq->band_center_freqs[0]) {
            gain_db = eq->band_gains_db[0];
        } else if (f >= eq->band_center_freqs[band_count - 1]) {
            gain_db = eq->band_gains_db[band_count - 1];
        } else {
            for (int b = 0; b < band_count - 1; b++) {
                float f0 = eq->band_center_freqs[b];
                float f1 = eq->band_center_freqs[b + 1];
                if (f >= f0 && f <= f1) {
                    float log_f = log2f(f);
                    float log_f0 = log2f(f0);
                    float log_f1 = log2f(f1);
                    float t = (log_f - log_f0) / (log_f1 - log_f0);
                    gain_db = (1.0f - t) * eq->band_gains_db[b] + t * eq->band_gains_db[b + 1];
                    break;
                }
            }
        }
        eq->fft_eq_gains[k] = powf(10.0f, gain_db / 20.0f);
    }
}

BiquadEqualizer* biquad_equalizer_create(int channel_count, int band_count, float sample_rate) {
    if (channel_count <= 0 || band_count <= 0) return NULL;
    int actual_channels = channel_count < 2 ? 2 : channel_count;
    BiquadEqualizer* eq = (BiquadEqualizer*) malloc(sizeof(BiquadEqualizer));
    if (!eq) return NULL;

    eq->channel_count = actual_channels;
    eq->band_count = band_count;
    eq->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    eq->eq_type = EQ_TYPE_IIR;
    eq->limiter_envelope = 1.0f;

    int total_filters = actual_channels * band_count;
    eq->filters = (BiquadFilter*) calloc(total_filters, sizeof(BiquadFilter));
    eq->channel_maxs = (float*) malloc(actual_channels * sizeof(float));
    eq->channel_buffers = (float**) malloc(actual_channels * sizeof(float*));
    eq->channel_delays = (EchoDelay*) malloc(actual_channels * sizeof(EchoDelay));

    eq->buffer_capacity = 4096;
    for (int ch = 0; ch < actual_channels; ch++) {
        eq->channel_maxs[ch] = 1.0f;
        eq->channel_buffers[ch] = (float*) malloc(eq->buffer_capacity * sizeof(float));
        echo_delay_init(&eq->channel_delays[ch], eq->sample_rate);
    }

    for (int i = 0; i < total_filters; i++) {
        eq->filters[i].b0 = 1.0f;
    }

    // FFT Equalizer initialization
    eq->band_gains_db = (float*) calloc(band_count, sizeof(float));
    eq->band_center_freqs = (float*) calloc(band_count, sizeof(float));
    const float default_centers[10] = {31.0f, 62.0f, 125.0f, 250.0f, 500.0f, 1000.0f, 2000.0f, 4000.0f, 8000.0f, 16000.0f};
    for (int b = 0; b < band_count; b++) {
        eq->band_center_freqs[b] = (b < 10) ? default_centers[b] : 1000.0f;
    }

    eq->fft_size = 1024;
    eq->hop_size = 512;
    eq->fft_ctx = fft_create(eq->fft_size);
    int half_fft = eq->fft_size / 2;
    eq->fft_eq_gains = (float*) malloc((half_fft + 1) * sizeof(float));
    for (int k = 0; k <= half_fft; k++) {
        eq->fft_eq_gains[k] = 1.0f;
    }

    eq->fft_in_fifo = (float**) malloc(actual_channels * sizeof(float*));
    eq->fft_in_fifo_count = (int*) calloc(actual_channels, sizeof(int));
    eq->fft_history = (float**) malloc(actual_channels * sizeof(float*));
    eq->fft_overlap = (float**) malloc(actual_channels * sizeof(float*));
    eq->fft_out_fifo_capacity = 8192;
    eq->fft_out_fifo = (float**) malloc(actual_channels * sizeof(float*));
    eq->fft_out_fifo_head = (int*) calloc(actual_channels, sizeof(int));
    eq->fft_out_fifo_count = (int*) calloc(actual_channels, sizeof(int));

    for (int ch = 0; ch < actual_channels; ch++) {
        eq->fft_in_fifo[ch] = (float*) calloc(eq->hop_size, sizeof(float));
        eq->fft_history[ch] = (float*) calloc(eq->hop_size, sizeof(float));
        eq->fft_overlap[ch] = (float*) calloc(eq->hop_size, sizeof(float));
        eq->fft_out_fifo[ch] = (float*) calloc(eq->fft_out_fifo_capacity, sizeof(float));
        eq->fft_out_fifo_count[ch] = eq->hop_size;
    }

    // Advanced Audio Effects
    eq->bass_boost = bass_boost_create(eq->sample_rate);
    eq->virtualizer = virtualizer_create(eq->sample_rate);
    eq->reverb = reverb_create(eq->sample_rate);
    eq->chorus = chorus_create(eq->sample_rate);
    eq->flanger = flanger_create(eq->sample_rate);
    eq->polyphony = polyphony_create(eq->sample_rate);
    eq->delay = delay_create(eq->sample_rate);

    eq->preamp_enabled = 0;
    eq->preamp_gain_db = 0.0f;
    eq->preamp_target_gain = 1.0f;
    eq->preamp_current_gain = 1.0f;
    eq->replay_gain_enabled = 0;
    eq->replay_gain_db = 0.0f;
    eq->replay_gain_target = 1.0f;
    eq->replay_gain_current = 1.0f;
    eq->limiter_hold_counter = 0;
    eq->eq_headroom_current = 1.0f;
    eq->fade_in_total = (int)(eq->sample_rate * 0.020f);
    if (eq->fade_in_total < 1) eq->fade_in_total = 1;
    eq->fade_in_pos = 0;

    return eq;
}

void biquad_equalizer_destroy(BiquadEqualizer* eq) {
    if (!eq) return;
    if (eq->bass_boost) {
        bass_boost_destroy(eq->bass_boost);
        eq->bass_boost = NULL;
    }
    if (eq->virtualizer) {
        virtualizer_destroy(eq->virtualizer);
        eq->virtualizer = NULL;
    }
    if (eq->reverb) {
        reverb_destroy(eq->reverb);
        eq->reverb = NULL;
    }
    if (eq->chorus) {
        chorus_destroy(eq->chorus);
        eq->chorus = NULL;
    }
    if (eq->flanger) {
        flanger_destroy(eq->flanger);
        eq->flanger = NULL;
    }
    if (eq->polyphony) {
        polyphony_destroy(eq->polyphony);
        eq->polyphony = NULL;
    }
    if (eq->delay) {
        delay_destroy(eq->delay);
        eq->delay = NULL;
    }
    if (eq->filters) {
        free(eq->filters);
        eq->filters = NULL;
    }
    if (eq->channel_maxs) {
        free(eq->channel_maxs);
        eq->channel_maxs = NULL;
    }
    if (eq->channel_buffers) {
        for (int ch = 0; ch < eq->channel_count; ch++) {
            if (eq->channel_buffers[ch]) {
                free(eq->channel_buffers[ch]);
            }
        }
        free(eq->channel_buffers);
        eq->channel_buffers = NULL;
    }
    if (eq->channel_delays) {
        for (int ch = 0; ch < eq->channel_count; ch++) {
            echo_delay_free(&eq->channel_delays[ch]);
        }
        free(eq->channel_delays);
        eq->channel_delays = NULL;
    }
    if (eq->band_gains_db) free(eq->band_gains_db);
    if (eq->band_center_freqs) free(eq->band_center_freqs);
    if (eq->fft_eq_gains) free(eq->fft_eq_gains);
    if (eq->fft_ctx) fft_destroy(eq->fft_ctx);
    if (eq->fft_in_fifo) {
        for (int ch = 0; ch < eq->channel_count; ch++) free(eq->fft_in_fifo[ch]);
        free(eq->fft_in_fifo);
    }
    if (eq->fft_in_fifo_count) free(eq->fft_in_fifo_count);
    if (eq->fft_history) {
        for (int ch = 0; ch < eq->channel_count; ch++) free(eq->fft_history[ch]);
        free(eq->fft_history);
    }
    if (eq->fft_overlap) {
        for (int ch = 0; ch < eq->channel_count; ch++) free(eq->fft_overlap[ch]);
        free(eq->fft_overlap);
    }
    if (eq->fft_out_fifo) {
        for (int ch = 0; ch < eq->channel_count; ch++) free(eq->fft_out_fifo[ch]);
        free(eq->fft_out_fifo);
    }
    if (eq->fft_out_fifo_head) free(eq->fft_out_fifo_head);
    if (eq->fft_out_fifo_count) free(eq->fft_out_fifo_count);
    free(eq);
}

void biquad_equalizer_reset(BiquadEqualizer* eq) {
    if (!eq) return;
    int total_filters = eq->channel_count * eq->band_count;
    for (int i = 0; i < total_filters; i++) {
        biquad_reset(&eq->filters[i]);
    }
    for (int ch = 0; ch < eq->channel_count; ch++) {
        echo_delay_reset(&eq->channel_delays[ch]);
        eq->fft_in_fifo_count[ch] = 0;
        memset(eq->fft_history[ch], 0, eq->hop_size * sizeof(float));
        memset(eq->fft_overlap[ch], 0, eq->hop_size * sizeof(float));
        eq->fft_out_fifo_head[ch] = 0;
        eq->fft_out_fifo_count[ch] = eq->hop_size;
        memset(eq->fft_out_fifo[ch], 0, eq->fft_out_fifo_capacity * sizeof(float));
    }
    if (eq->bass_boost) bass_boost_reset(eq->bass_boost);
    if (eq->virtualizer) virtualizer_reset(eq->virtualizer);
    if (eq->reverb) reverb_reset(eq->reverb);
    if (eq->chorus) chorus_reset(eq->chorus);
    if (eq->flanger) flanger_reset(eq->flanger);
    if (eq->polyphony) polyphony_reset(eq->polyphony);
    if (eq->delay) delay_reset(eq->delay);
    eq->preamp_current_gain = eq->preamp_enabled ? eq->preamp_target_gain : 1.0f;
    eq->replay_gain_current = eq->replay_gain_enabled ? eq->replay_gain_target : 1.0f;
    eq->eq_headroom_current = 1.0f;
    eq->fade_in_total = (int)(eq->sample_rate * 0.020f);
    if (eq->fade_in_total < 1) eq->fade_in_total = 1;
    eq->fade_in_pos = 0;
    biquad_equalizer_reset_limiter(eq);
}

void biquad_equalizer_reset_limiter(BiquadEqualizer* eq) {
    if (!eq) return;
    eq->limiter_envelope = 1.0f;
    eq->limiter_hold_counter = 0;
    if (eq->channel_maxs) {
        for (int ch = 0; ch < eq->channel_count; ch++) {
            eq->channel_maxs[ch] = 1.0f;
        }
    }
}

void biquad_equalizer_configure_band(BiquadEqualizer* eq, int channel, int band, int type, float center_freq, float sample_rate, float Q, float gainDB) {
    if (!eq || !eq->filters) return;
    if (band < 0 || band >= eq->band_count) return;

    if (channel < 0) {
        for (int ch = 0; ch < eq->channel_count; ch++) {
            int idx = ch * eq->band_count + band;
            biquad_configure(&eq->filters[idx], type, center_freq, sample_rate, Q, gainDB);
        }
    } else if (channel < eq->channel_count) {
        int idx = channel * eq->band_count + band;
        biquad_configure(&eq->filters[idx], type, center_freq, sample_rate, Q, gainDB);
    }

    eq->band_gains_db[band] = gainDB;
    eq->band_center_freqs[band] = center_freq;
    if (eq->eq_type == EQ_TYPE_FFT) {
        biquad_equalizer_update_fft_gains(eq);
    }
}

void biquad_equalizer_set_echo_params(BiquadEqualizer* eq, float delay_time, float decay, int feedback, float sample_rate) {
    if (!eq || !eq->channel_delays) return;
    for (int ch = 0; ch < eq->channel_count; ch++) {
        echo_delay_set_params(&eq->channel_delays[ch], delay_time, decay, feedback, sample_rate);
    }
}

void biquad_equalizer_set_type(BiquadEqualizer* eq, int type) {
    if (!eq) return;
    int new_type = (type == EQ_TYPE_FFT) ? EQ_TYPE_FFT : EQ_TYPE_IIR;
    if (eq->eq_type != new_type) {
        eq->eq_type = new_type;
        if (new_type == EQ_TYPE_FFT) {
            biquad_equalizer_update_fft_gains(eq);
        }
    }
}

void biquad_equalizer_set_preamp_params(BiquadEqualizer* eq, int enabled, float gain_db) {
    if (!eq) return;
    if (gain_db < -15.0f) gain_db = -15.0f;
    if (gain_db > 15.0f) gain_db = 15.0f;
    eq->preamp_enabled = enabled ? 1 : 0;
    eq->preamp_gain_db = gain_db;
    eq->preamp_target_gain = eq->preamp_enabled ? powf(10.0f, gain_db / 20.0f) : 1.0f;
}

void biquad_equalizer_set_replay_gain(BiquadEqualizer* eq, float gain_db) {
    if (!eq) return;
    if (gain_db < -24.0f) gain_db = -24.0f;
    if (gain_db > 15.0f) gain_db = 15.0f;
    eq->replay_gain_db = gain_db;
    eq->replay_gain_enabled = (fabsf(gain_db) > 0.01f) ? 1 : 0;
    eq->replay_gain_target = eq->replay_gain_enabled ? powf(10.0f, gain_db / 20.0f) : 1.0f;
}

void biquad_equalizer_set_bass_boost_params(BiquadEqualizer* eq, int enabled, float strength) {
    if (!eq || !eq->bass_boost) return;
    bass_boost_set_params(eq->bass_boost, enabled, strength, eq->sample_rate);
}

void biquad_equalizer_set_virtualizer_params(BiquadEqualizer* eq, int enabled, float strength) {
    if (!eq || !eq->virtualizer) return;
    virtualizer_set_params(eq->virtualizer, enabled, strength, eq->sample_rate);
}

void biquad_equalizer_set_reverb_params(BiquadEqualizer* eq, int enabled, float room_size, float damping, float mix) {
    if (!eq || !eq->reverb) return;
    reverb_set_params(eq->reverb, enabled, room_size, damping, mix, eq->sample_rate);
}

void biquad_equalizer_set_chorus_params(BiquadEqualizer* eq, int enabled, float rate, float depth, float mix) {
    if (!eq || !eq->chorus) return;
    chorus_set_params(eq->chorus, enabled, rate, depth, mix, eq->sample_rate);
}

void biquad_equalizer_set_flanger_params(BiquadEqualizer* eq, int enabled, float rate, float depth, float feedback, float mix) {
    if (!eq || !eq->flanger) return;
    flanger_set_params(eq->flanger, enabled, rate, depth, feedback, mix, eq->sample_rate);
}

void biquad_equalizer_set_polyphony_params(BiquadEqualizer* eq, int enabled, int semitones, float detune_cents, float mix) {
    if (!eq || !eq->polyphony) return;
    polyphony_set_params(eq->polyphony, enabled, semitones, detune_cents, mix, eq->sample_rate);
}

void biquad_equalizer_set_delay_params(BiquadEqualizer* eq, int enabled, float delay_time, float feedback, float mix) {
    if (!eq || !eq->delay) return;
    delay_set_params(eq->delay, enabled, delay_time, feedback, mix, eq->sample_rate);
}

static int fft_equalizer_ensure_fifo_capacity(BiquadEqualizer* eq, int max_needed) {
    if (!eq || eq->channel_count <= 0) return 0;
    int cap = eq->fft_out_fifo_capacity;
    if (max_needed <= cap) return 1;

    int new_cap = max_needed + 2048;
    float** new_bufs = (float**) calloc((size_t)eq->channel_count, sizeof(float*));
    if (!new_bufs) return 0;

    for (int ch = 0; ch < eq->channel_count; ch++) {
        new_bufs[ch] = (float*) malloc((size_t)new_cap * sizeof(float));
        if (!new_bufs[ch]) {
            for (int k = 0; k < ch; k++) {
                free(new_bufs[k]);
            }
            free(new_bufs);
            return 0;
        }
    }

    for (int ch = 0; ch < eq->channel_count; ch++) {
        float* old_buf = eq->fft_out_fifo[ch];
        float* new_buf = new_bufs[ch];
        int head = eq->fft_out_fifo_head[ch];
        int count = eq->fft_out_fifo_count[ch];
        for (int i = 0; i < count; i++) {
            new_buf[i] = old_buf[(head + i) % cap];
        }
        free(old_buf);
        eq->fft_out_fifo[ch] = new_buf;
        eq->fft_out_fifo_head[ch] = 0;
    }
    free(new_bufs);
    eq->fft_out_fifo_capacity = new_cap;
    return 1;
}

static int ensure_channel_capacity(BiquadEqualizer* eq, int frames_count, int channel_count) {
    if (!eq || frames_count <= 0 || channel_count <= 0) return 0;

    // 1. Dynamically expand channel count if input has more channels than eq currently has
    if (channel_count > eq->channel_count) {
        int old_ch = eq->channel_count;
        int new_ch = channel_count;

        BiquadFilter* new_filters = (BiquadFilter*) realloc(eq->filters, (size_t)new_ch * (size_t)eq->band_count * sizeof(BiquadFilter));
        if (new_filters) eq->filters = new_filters;
        float* new_maxs = (float*) realloc(eq->channel_maxs, (size_t)new_ch * sizeof(float));
        if (new_maxs) eq->channel_maxs = new_maxs;
        float** new_buf_ptrs = (float**) realloc(eq->channel_buffers, (size_t)new_ch * sizeof(float*));
        if (new_buf_ptrs) eq->channel_buffers = new_buf_ptrs;
        EchoDelay* new_delays = (EchoDelay*) realloc(eq->channel_delays, (size_t)new_ch * sizeof(EchoDelay));
        if (new_delays) eq->channel_delays = new_delays;

        float** new_in_fifo = (float**) realloc(eq->fft_in_fifo, (size_t)new_ch * sizeof(float*));
        if (new_in_fifo) eq->fft_in_fifo = new_in_fifo;
        int* new_in_cnt = (int*) realloc(eq->fft_in_fifo_count, (size_t)new_ch * sizeof(int));
        if (new_in_cnt) eq->fft_in_fifo_count = new_in_cnt;
        float** new_hist = (float**) realloc(eq->fft_history, (size_t)new_ch * sizeof(float*));
        if (new_hist) eq->fft_history = new_hist;
        float** new_ovlp = (float**) realloc(eq->fft_overlap, (size_t)new_ch * sizeof(float*));
        if (new_ovlp) eq->fft_overlap = new_ovlp;
        float** new_out_fifo = (float**) realloc(eq->fft_out_fifo, (size_t)new_ch * sizeof(float*));
        if (new_out_fifo) eq->fft_out_fifo = new_out_fifo;
        int* new_out_head = (int*) realloc(eq->fft_out_fifo_head, (size_t)new_ch * sizeof(int));
        if (new_out_head) eq->fft_out_fifo_head = new_out_head;
        int* new_out_cnt = (int*) realloc(eq->fft_out_fifo_count, (size_t)new_ch * sizeof(int));
        if (new_out_cnt) eq->fft_out_fifo_count = new_out_cnt;

        if (!new_filters || !new_maxs || !new_buf_ptrs || !new_delays ||
            !new_in_fifo || !new_in_cnt || !new_hist || !new_ovlp ||
            !new_out_fifo || !new_out_head || !new_out_cnt) {
            return 0;
        }

        for (int ch = old_ch; ch < new_ch; ch++) {
            eq->channel_buffers[ch] = NULL;
            eq->fft_in_fifo[ch] = NULL;
            eq->fft_history[ch] = NULL;
            eq->fft_overlap[ch] = NULL;
            eq->fft_out_fifo[ch] = NULL;
        }

        for (int ch = old_ch; ch < new_ch; ch++) {
            eq->channel_buffers[ch] = (float*) malloc((size_t)eq->buffer_capacity * sizeof(float));
            eq->fft_in_fifo[ch] = (float*) calloc((size_t)eq->hop_size, sizeof(float));
            eq->fft_history[ch] = (float*) calloc((size_t)eq->hop_size, sizeof(float));
            eq->fft_overlap[ch] = (float*) calloc((size_t)eq->hop_size, sizeof(float));
            eq->fft_out_fifo[ch] = (float*) calloc((size_t)eq->fft_out_fifo_capacity, sizeof(float));

            if (!eq->channel_buffers[ch] || !eq->fft_in_fifo[ch] || !eq->fft_history[ch] ||
                !eq->fft_overlap[ch] || !eq->fft_out_fifo[ch]) {
                for (int k = old_ch; k <= ch; k++) {
                    free(eq->channel_buffers[k]); eq->channel_buffers[k] = NULL;
                    free(eq->fft_in_fifo[k]);     eq->fft_in_fifo[k] = NULL;
                    free(eq->fft_history[k]);     eq->fft_history[k] = NULL;
                    free(eq->fft_overlap[k]);     eq->fft_overlap[k] = NULL;
                    free(eq->fft_out_fifo[k]);    eq->fft_out_fifo[k] = NULL;
                }
                return 0;
            }

            eq->channel_maxs[ch] = 1.0f;
            echo_delay_init(&eq->channel_delays[ch], eq->sample_rate);

            // Copy filter parameters from channel 0 so all channels have matching EQ curves
            for (int b = 0; b < eq->band_count; b++) {
                int src_idx = 0 * eq->band_count + b;
                int dst_idx = ch * eq->band_count + b;
                eq->filters[dst_idx] = eq->filters[src_idx];
                biquad_reset(&eq->filters[dst_idx]);
            }

            eq->fft_in_fifo_count[ch] = 0;
            eq->fft_out_fifo_head[ch] = 0;
            eq->fft_out_fifo_count[ch] = eq->hop_size;
        }
        eq->channel_count = new_ch;
    }

    // 2. Expand frame buffer capacity if needed
    if (frames_count > eq->buffer_capacity) {
        int new_cap = frames_count + 1024;
        float** new_bufs = (float**) calloc((size_t)eq->channel_count, sizeof(float*));
        if (!new_bufs) return 0;

        for (int ch = 0; ch < eq->channel_count; ch++) {
            new_bufs[ch] = (float*) malloc((size_t)new_cap * sizeof(float));
            if (!new_bufs[ch]) {
                for (int k = 0; k < ch; k++) {
                    free(new_bufs[k]);
                }
                free(new_bufs);
                return 0;
            }
        }

        for (int ch = 0; ch < eq->channel_count; ch++) {
            free(eq->channel_buffers[ch]);
            eq->channel_buffers[ch] = new_bufs[ch];
        }
        free(new_bufs);
        eq->buffer_capacity = new_cap;
    }
    return 1;
}

static void fft_equalizer_process_channel(BiquadEqualizer* eq, int ch, float* samples, int frames_count) {
    if (!eq || !eq->fft_ctx || ch < 0 || ch >= eq->channel_count || !samples || frames_count <= 0) return;

    int H = eq->hop_size;
    int N = eq->fft_size;
    FftContext* ctx = eq->fft_ctx;
    float* in_fifo = eq->fft_in_fifo[ch];
    int in_count = eq->fft_in_fifo_count[ch];
    float* history = eq->fft_history[ch];
    float* overlap = eq->fft_overlap[ch];
    float* out_fifo = eq->fft_out_fifo[ch];
    int cap = eq->fft_out_fifo_capacity;
    int head = eq->fft_out_fifo_head[ch];
    int out_count = eq->fft_out_fifo_count[ch];

    int needed = out_count + frames_count + H + 512;
    if (needed > cap) {
        if (!fft_equalizer_ensure_fifo_capacity(eq, needed)) {
            return;
        }
        cap = eq->fft_out_fifo_capacity;
        out_fifo = eq->fft_out_fifo[ch];
        head = eq->fft_out_fifo_head[ch];
    }

    for (int i = 0; i < frames_count; i++) {
        in_fifo[in_count++] = samples[i];
        if (in_count == H) {
            for (int j = 0; j < H; j++) {
                ctx->real[j] = history[j] * ctx->sqrt_hann_window[j];
                ctx->imag[j] = 0.0f;
            }
            for (int j = 0; j < H; j++) {
                ctx->real[H + j] = in_fifo[j] * ctx->sqrt_hann_window[H + j];
                ctx->imag[H + j] = 0.0f;
            }
            memcpy(history, in_fifo, H * sizeof(float));
            in_count = 0;

            fft_transform(ctx, ctx->real, ctx->imag, 0);

            for (int k = 0; k <= H; k++) {
                float g = eq->fft_eq_gains[k];
                ctx->real[k] *= g;
                ctx->imag[k] *= g;
            }
            for (int k = 1; k < H; k++) {
                float g = eq->fft_eq_gains[k];
                ctx->real[N - k] *= g;
                ctx->imag[N - k] *= g;
            }

            fft_transform(ctx, ctx->real, ctx->imag, 1);

            for (int j = 0; j < N; j++) {
                ctx->real[j] *= ctx->sqrt_hann_window[j];
            }

            for (int j = 0; j < H; j++) {
                float out_val = overlap[j] + ctx->real[j];
                out_fifo[(head + out_count) % cap] = out_val;
                out_count++;
            }
            for (int j = 0; j < H; j++) {
                overlap[j] = ctx->real[H + j];
            }
        }
    }

    eq->fft_in_fifo_count[ch] = in_count;

    int to_pop = frames_count < out_count ? frames_count : out_count;
    for (int i = 0; i < to_pop; i++) {
        samples[i] = out_fifo[head];
        head = (head + 1) % cap;
        out_count--;
    }
    for (int i = to_pop; i < frames_count; i++) {
        samples[i] = 0.0f;
    }

    eq->fft_out_fifo_head[ch] = head;
    eq->fft_out_fifo_count[ch] = out_count;
}

void biquad_equalizer_process_pcm(
    BiquadEqualizer* eq,
    const void* input,
    void* output,
    int frames_count,
    int channel_count,
    int encoding,
    int eq_active,
    int echo_active,
    float* vis_out,
    int max_vis_count,
    int* actual_vis_count
) {
    if (!eq || !input || !output || frames_count <= 0 || channel_count <= 0) {
        if (actual_vis_count) *actual_vis_count = 0;
        return;
    }

    if (!ensure_channel_capacity(eq, frames_count, channel_count)) {
        if (input != output) {
            size_t bytes_per_sample = (encoding == 1) ? sizeof(float) : sizeof(int16_t);
            memcpy(output, input, (size_t)frames_count * (size_t)channel_count * bytes_per_sample);
        }
        if (actual_vis_count) *actual_vis_count = 0;
        return;
    }
    int active_channels = channel_count < eq->channel_count ? channel_count : eq->channel_count;

    // 1. De-interleave & Convert to Float [-1.0, 1.0]
    if (encoding == 1) {
        // Float PCM
        const float* in_float = (const float*) input;
        for (int i = 0; i < frames_count; i++) {
            for (int ch = 0; ch < active_channels; ch++) {
                eq->channel_buffers[ch][i] = in_float[i * channel_count + ch];
            }
        }
    } else {
        // 16-bit PCM
        const int16_t* in_16 = (const int16_t*) input;
        const float inv_scale = 1.0f / 32768.0f;
        for (int i = 0; i < frames_count; i++) {
            for (int ch = 0; ch < active_channels; ch++) {
                eq->channel_buffers[ch][i] = ((float) in_16[i * channel_count + ch]) * inv_scale;
            }
        }
    }

    // 1.5. Apply Preamp & ReplayGain (smoothed gain to prevent zipper noise)
    if (eq->preamp_enabled || fabsf(eq->preamp_current_gain - 1.0f) > 1e-5f ||
        eq->replay_gain_enabled || fabsf(eq->replay_gain_current - 1.0f) > 1e-5f) {
        const float target_preamp = eq->preamp_target_gain;
        const float target_rg = eq->replay_gain_target;
        float g_preamp = eq->preamp_current_gain;
        float g_rg = eq->replay_gain_current;
        for (int i = 0; i < frames_count; i++) {
            g_preamp += (target_preamp - g_preamp) * 0.005f;
            g_rg += (target_rg - g_rg) * 0.005f;
            float combined = g_preamp * g_rg;
            for (int ch = 0; ch < active_channels; ch++) {
                eq->channel_buffers[ch][i] *= combined;
            }
        }
        eq->preamp_current_gain = g_preamp;
        eq->replay_gain_current = g_rg;
    }

    // 2. Apply Polyphony (Pitch Shifter / Harmonizer)
    if (eq->polyphony && eq->polyphony->enabled) {
        if (active_channels >= 2) {
            polyphony_process(eq->polyphony, eq->channel_buffers[0], eq->channel_buffers[1], frames_count);
        } else {
            polyphony_process(eq->polyphony, eq->channel_buffers[0], eq->channel_buffers[0], frames_count);
        }
    }

    // 3. Apply Equalizer (if active) with smooth automatic positive-gain headroom
    if (eq_active) {
        float max_pos_db = 0.0f;
        for (int b = 0; b < eq->band_count; b++) {
            if (eq->band_gains_db[b] > max_pos_db) {
                max_pos_db = eq->band_gains_db[b];
            }
        }
        float target_headroom = (max_pos_db > 0.5f) ? powf(10.0f, (-0.65f * max_pos_db) / 20.0f) : 1.0f;
        if (fabsf(target_headroom - 1.0f) > 1e-4f || fabsf(eq->eq_headroom_current - 1.0f) > 1e-4f) {
            float hg = eq->eq_headroom_current;
            for (int i = 0; i < frames_count; i++) {
                hg += (target_headroom - hg) * 0.005f;
                for (int ch = 0; ch < active_channels; ch++) {
                    eq->channel_buffers[ch][i] *= hg;
                }
            }
            eq->eq_headroom_current = hg;
        }

        if (eq->eq_type == EQ_TYPE_FFT) {
            int max_needed = frames_count + eq->hop_size + 512;
            for (int ch = 0; ch < active_channels; ch++) {
                int ch_needed = eq->fft_out_fifo_count[ch] + frames_count + eq->hop_size + 512;
                if (ch_needed > max_needed) max_needed = ch_needed;
            }
            if (fft_equalizer_ensure_fifo_capacity(eq, max_needed)) {
                for (int ch = 0; ch < active_channels; ch++) {
                    fft_equalizer_process_channel(eq, ch, eq->channel_buffers[ch], frames_count);
                }
            }
        } else {
            int band_count = eq->band_count;
            for (int ch = 0; ch < active_channels; ch++) {
                float* samples = eq->channel_buffers[ch];
                BiquadFilter* filters = &eq->filters[ch * band_count];
                for (int i = 0; i < frames_count; i++) {
                    float s = samples[i];
                    for (int b = 0; b < band_count; b++) {
                        BiquadFilter* f = &filters[b];
                        float y = f->b0 * s + f->b1 * f->x1 + f->b2 * f->x2 - f->a1 * f->y1 - f->a2 * f->y2;
                        if (isnan(y) || isinf(y)) {
                            y = 0.0f;
                            f->x1 = f->x2 = f->y1 = f->y2 = 0.0f;
                        } else if (fabsf(y) < 1e-15f) {
                            y = 0.0f;
                        }
                        f->x2 = f->x1;
                        f->x1 = s;
                        f->y2 = f->y1;
                        f->y1 = y;
                        s = y;
                    }
                    samples[i] = s;
                }
            }
        }
    }

    // 4. Apply Delay Effect
    if (eq->delay && eq->delay->enabled) {
        if (active_channels >= 2) {
            delay_process(eq->delay, eq->channel_buffers[0], eq->channel_buffers[1], frames_count);
        } else {
            delay_process(eq->delay, eq->channel_buffers[0], eq->channel_buffers[0], frames_count);
        }
    }

    // 5. Apply Chorus
    if (eq->chorus && eq->chorus->enabled) {
        if (active_channels >= 2) {
            chorus_process(eq->chorus, eq->channel_buffers[0], eq->channel_buffers[1], frames_count);
        } else {
            chorus_process(eq->chorus, eq->channel_buffers[0], eq->channel_buffers[0], frames_count);
        }
    }

    // 6. Apply Flanger
    if (eq->flanger && eq->flanger->enabled) {
        if (active_channels >= 2) {
            flanger_process(eq->flanger, eq->channel_buffers[0], eq->channel_buffers[1], frames_count);
        } else {
            flanger_process(eq->flanger, eq->channel_buffers[0], eq->channel_buffers[0], frames_count);
        }
    }

    // 7. Apply Echo Delay (if active)
    if (echo_active) {
        for (int ch = 0; ch < active_channels; ch++) {
            echo_delay_process(&eq->channel_delays[ch], eq->channel_buffers[ch], frames_count);
        }
    }

    // 8. Apply Reverb
    if (eq->reverb && eq->reverb->enabled) {
        if (active_channels >= 2) {
            reverb_process(eq->reverb, eq->channel_buffers[0], eq->channel_buffers[1], frames_count);
        } else {
            reverb_process(eq->reverb, eq->channel_buffers[0], eq->channel_buffers[0], frames_count);
        }
    }

    // 8.5. Apply Bass Boost
    if (eq->bass_boost && eq->bass_boost->enabled) {
        if (active_channels >= 2) {
            bass_boost_process(eq->bass_boost, eq->channel_buffers[0], eq->channel_buffers[1], frames_count);
        } else {
            bass_boost_process(eq->bass_boost, eq->channel_buffers[0], eq->channel_buffers[0], frames_count);
        }
    }

    // 9. Apply 3D Virtual Surround (Spatializer)
    if (eq->virtualizer && eq->virtualizer->enabled && active_channels >= 2) {
        virtualizer_process(eq->virtualizer, eq->channel_buffers[0], eq->channel_buffers[1], frames_count);
    }

    // 10. Stereo-Linked Peak Limiter (if any effect or EQ active)
    int any_effect_active = eq_active || echo_active ||
        (eq->preamp_enabled && fabsf(eq->preamp_gain_db) > 0.01f) ||
        (eq->bass_boost && eq->bass_boost->enabled) ||
        (eq->polyphony && eq->polyphony->enabled) ||
        (eq->delay && eq->delay->enabled) ||
        (eq->chorus && eq->chorus->enabled) ||
        (eq->flanger && eq->flanger->enabled) ||
        (eq->reverb && eq->reverb->enabled) ||
        (eq->virtualizer && eq->virtualizer->enabled);

    if (any_effect_active) {
        const float sr = (eq->sample_rate > 0.0f) ? eq->sample_rate : 44100.0f;
        const int hold_samples = (int)(0.400f * sr); // 400 ms hold prevents beat-to-beat pumping
        const float release_coeff = 1.0f - expf(-1.0f / (1.500f * sr)); // 1.5 s smooth recovery
        float env = eq->limiter_envelope;
        if (env < 1.0f) env = 1.0f;
        int hold = eq->limiter_hold_counter;

        // Per-sample instantaneous attack (0 lag -> strictly <= 1.0, zero clipping/distortion)
        // + 400 ms hold + 1.5 s slow release (prevents permanent ducking after an opening spike)
        for (int i = 0; i < frames_count; i++) {
            float frame_peak = 0.0f;
            for (int ch = 0; ch < active_channels; ch++) {
                float val = eq->channel_buffers[ch][i];
                if (isnan(val) || isinf(val)) {
                    eq->channel_buffers[ch][i] = 0.0f;
                    val = 0.0f;
                }
                float abs_val = fabsf(val);
                if (abs_val > frame_peak) frame_peak = abs_val;
            }

            if (frame_peak > env) {
                env = frame_peak;
                hold = hold_samples;
            } else if (hold > 0) {
                hold--;
            } else if (env > 1.0f) {
                env += (1.0f - env) * release_coeff;
                if (env < 1.0001f) env = 1.0f;
            }

            if (env > 1.0f) {
                float inv_env = 1.0f / env;
                for (int ch = 0; ch < active_channels; ch++) {
                    eq->channel_buffers[ch][i] *= inv_env;
                }
            }
        }

        eq->limiter_envelope = env;
        eq->limiter_hold_counter = hold;
        for (int ch = 0; ch < eq->channel_count; ch++) {
            eq->channel_maxs[ch] = env;
        }
    }

    // 10.5. Apply short 5ms fade-in ramp after create/reset to eliminate startup/sample-rate switch pops
    if (eq->fade_in_pos < eq->fade_in_total) {
        const float inv_total = 1.0f / (float)eq->fade_in_total;
        for (int i = 0; i < frames_count && eq->fade_in_pos < eq->fade_in_total; i++) {
            float ramp = (float)eq->fade_in_pos * inv_total;
            for (int ch = 0; ch < active_channels; ch++) {
                eq->channel_buffers[ch][i] *= ramp;
            }
            eq->fade_in_pos++;
        }
    }

    // 10. Downmix for Visualization (if requested)
    if (vis_out != NULL && max_vis_count > 0) {
        int vis_samples = frames_count < max_vis_count ? frames_count : max_vis_count;
        if (active_channels >= 2) {
            for (int i = 0; i < vis_samples; i++) {
                vis_out[i] = (eq->channel_buffers[0][i] + eq->channel_buffers[1][i]) * 0.5f;
            }
        } else {
            for (int i = 0; i < vis_samples; i++) {
                vis_out[i] = eq->channel_buffers[0][i];
            }
        }
        if (actual_vis_count) *actual_vis_count = vis_samples;
    } else {
        if (actual_vis_count) *actual_vis_count = 0;
    }

    // 11. Interleave & Write Output
    if (encoding == 1) {
        // Float PCM
        float* out_float = (float*) output;
        const float* in_float = (const float*) input;
        for (int i = 0; i < frames_count; i++) {
            for (int ch = 0; ch < active_channels; ch++) {
                out_float[i * channel_count + ch] = eq->channel_buffers[ch][i];
            }
            for (int ch = active_channels; ch < channel_count; ch++) {
                out_float[i * channel_count + ch] = in_float[i * channel_count + ch];
            }
        }
    } else {
        // 16-bit PCM with saturation clipping
        int16_t* out_16 = (int16_t*) output;
        const int16_t* in_16 = (const int16_t*) input;
        for (int i = 0; i < frames_count; i++) {
            for (int ch = 0; ch < active_channels; ch++) {
                float v = eq->channel_buffers[ch][i] * 32767.0f;
                if (v > 32767.0f) v = 32767.0f;
                else if (v < -32768.0f) v = -32768.0f;
                out_16[i * channel_count + ch] = (int16_t) v;
            }
            for (int ch = active_channels; ch < channel_count; ch++) {
                out_16[i * channel_count + ch] = in_16[i * channel_count + ch];
            }
        }
    }
}
