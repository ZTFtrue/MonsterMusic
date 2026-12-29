#include "resampler.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>

#if defined(__aarch64__) || defined(__ARM_NEON)
#include <arm_neon.h>
#define RESAMPLER_HAS_NEON 1
#else
#define RESAMPLER_HAS_NEON 0
#endif

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

int resampler_is_neon_available(void) {
    return RESAMPLER_HAS_NEON;
}

static inline float sanitize_float(float v) {
    return isfinite(v) ? v : 0.0f;
}

static inline float read_sample(const void* in_buf, int frame_idx, int ch, int in_channels, int is_float) {
    int idx = frame_idx * in_channels + ch;
    if (is_float) {
        return sanitize_float(((const float*)in_buf)[idx]);
    } else {
        return ((const int16_t*)in_buf)[idx] / 32768.0f;
    }
}

Resampler* resampler_create(int from_rate, int to_rate, int in_channels, int mix_mode) {
    if (from_rate <= 0 || to_rate <= 0 || in_channels <= 0) return NULL;

    Resampler* r = (Resampler*)calloc(1, sizeof(Resampler));
    if (!r) return NULL;

    r->from_rate = from_rate;
    r->to_rate = to_rate;
    r->in_channels = in_channels;
    r->mix_mode = mix_mode;
    r->out_channels = (mix_mode != 0 && (in_channels == 6 || in_channels == 8)) ? 2 : in_channels;
    r->simd_enabled = RESAMPLER_HAS_NEON;

    if (from_rate == to_rate) {
        r->radius = 0;
        r->taps = 1;
        r->kernels = NULL;
    } else {
        double ratio = (double)to_rate / (double)from_rate;
        double cutoff = 0.94 * (ratio < 1.0 ? ratio : 1.0);
        int radius = (int)ceil(72.0 / cutoff);
        if (radius < 16) radius = 16;
        if (radius > 512) radius = 512;
        r->radius = radius;
        r->taps = radius * 2 + 1;

        r->kernels = (float*)calloc((size_t)RESAMPLER_PHASES * (size_t)r->taps, sizeof(float));
        if (!r->kernels) {
            free(r);
            return NULL;
        }

        for (int p = 0; p < RESAMPLER_PHASES; p++) {
            float* row = &r->kernels[(size_t)p * (size_t)r->taps];
            double sum = 0.0;
            for (int i = 0; i < r->taps; i++) {
                double x = (double)(i - radius) - (double)p / (double)RESAMPLER_PHASES;
                double t = M_PI * x / (double)radius;
                double win = 0.35875 + 0.48829 * cos(t) + 0.14128 * cos(2.0 * t) + 0.01168 * cos(3.0 * t);
                double val = (fabs(x) < 1e-12) ? cutoff : (sin(M_PI * x * cutoff) / (M_PI * x) * win);
                row[i] = (float)val;
                sum += val;
            }
            if (fabs(sum) > 1e-12) {
                double inv_sum = 1.0 / sum;
                for (int i = 0; i < r->taps; i++) {
                    row[i] = (float)((double)row[i] * inv_sum);
                }
            }
        }
    }

    r->history = (float*)calloc((size_t)(2 * r->taps * r->out_channels), sizeof(float));
    if (!r->history) {
        free(r->kernels);
        free(r);
        return NULL;
    }

    r->seen = 0;
    r->phase = 0;
    return r;
}

void resampler_destroy(Resampler* r) {
    if (!r) return;
    free(r->kernels);
    free(r->history);
    free(r);
}

void resampler_reset(Resampler* r) {
    if (!r) return;
    r->seen = 0;
    r->phase = 0;
    if (r->history) {
        memset(r->history, 0, (size_t)(2 * r->taps * r->out_channels) * sizeof(float));
    }
}

void resampler_set_simd_enabled(Resampler* r, int enabled) {
    if (!r) return;
    r->simd_enabled = (enabled && RESAMPLER_HAS_NEON) ? 1 : 0;
}

int resampler_max_output_frames(const Resampler* r, int in_frames, int flush) {
    if (!r || r->from_rate <= 0 || r->to_rate <= 0) return 0;
    if (in_frames < 0) in_frames = 0;
    uint64_t stop = flush ? r->seen : ((r->seen + (uint64_t)in_frames > (uint64_t)r->radius)
                                        ? (r->seen + (uint64_t)in_frames - (uint64_t)r->radius)
                                        : 0ULL);
    if (stop * (uint64_t)r->to_rate <= r->phase) return 0;
    uint64_t num = stop * (uint64_t)r->to_rate - r->phase + (uint64_t)r->from_rate - 1ULL;
    return (int)(num / (uint64_t)r->from_rate) + 4;
}

static inline void convolve_frame_scalar(
    const float* history_start,
    const float* row,
    int taps,
    int out_channels,
    float* out_frame
) {
    for (int ch = 0; ch < out_channels; ch++) {
        double sum = 0.0;
        const float* hp = history_start + ch;
        for (int i = 0; i < taps; i++) {
            sum += (double)(*hp) * (double)row[i];
            hp += out_channels;
        }
        out_frame[ch] = sanitize_float((float)sum);
    }
}

#if RESAMPLER_HAS_NEON
static inline void convolve_frame_neon(
    const float* history_start,
    const float* row,
    int taps,
    int out_channels,
    float* out_frame
) {
    if (out_channels == 2) {
        float32x4_t acc_l = vdupq_n_f32(0.0f);
        float32x4_t acc_r = vdupq_n_f32(0.0f);
        int i = 0;
        for (; i + 4 <= taps; i += 4) {
            float32x4x2_t h2 = vld2q_f32(history_start + i * 2);
            float32x4_t w = vld1q_f32(row + i);
            acc_l = vmlaq_f32(acc_l, h2.val[0], w);
            acc_r = vmlaq_f32(acc_r, h2.val[1], w);
        }
#if defined(__aarch64__)
        float sum_l = vaddvq_f32(acc_l);
        float sum_r = vaddvq_f32(acc_r);
#else
        float32x2_t l2 = vadd_f32(vget_low_f32(acc_l), vget_high_f32(acc_l));
        float32x2_t r2 = vadd_f32(vget_low_f32(acc_r), vget_high_f32(acc_r));
        l2 = vpadd_f32(l2, l2);
        r2 = vpadd_f32(r2, r2);
        float sum_l = vget_lane_f32(l2, 0);
        float sum_r = vget_lane_f32(r2, 0);
#endif
        for (; i < taps; i++) {
            float w = row[i];
            sum_l += history_start[i * 2] * w;
            sum_r += history_start[i * 2 + 1] * w;
        }
        out_frame[0] = sanitize_float(sum_l);
        out_frame[1] = sanitize_float(sum_r);
        return;
    }

    if (out_channels == 1) {
        float32x4_t acc = vdupq_n_f32(0.0f);
        int i = 0;
        for (; i + 4 <= taps; i += 4) {
            float32x4_t h = vld1q_f32(history_start + i);
            float32x4_t w = vld1q_f32(row + i);
            acc = vmlaq_f32(acc, h, w);
        }
#if defined(__aarch64__)
        float sum = vaddvq_f32(acc);
#else
        float32x2_t s2 = vadd_f32(vget_low_f32(acc), vget_high_f32(acc));
        s2 = vpadd_f32(s2, s2);
        float sum = vget_lane_f32(s2, 0);
#endif
        for (; i < taps; i++) {
            sum += history_start[i] * row[i];
        }
        out_frame[0] = sanitize_float(sum);
        return;
    }

    convolve_frame_scalar(history_start, row, taps, out_channels, out_frame);
}
#endif

int resampler_process(
    Resampler* r,
    const void* in_buf,
    int in_frames,
    int is_float,
    float* out_buf,
    int out_capacity_frames,
    int flush
) {
    if (!r || !out_buf || out_capacity_frames <= 0) return 0;
    if (in_frames < 0) in_frames = 0;
    if (!in_buf) in_frames = 0;

    const int in_ch = r->in_channels;
    const int out_ch = r->out_channels;
    const int taps = r->taps;
    const int radius = r->radius;
    const int ring_stride = taps * out_ch;
    const uint64_t end = r->seen + (uint64_t)in_frames;
    const uint64_t limit = flush ? (end + (uint64_t)radius) : end;

    int out_frames = 0;
    uint64_t frame_idx = 0;

    while (r->seen < limit) {
        int base = (int)(r->seen % (uint64_t)taps) * out_ch;
        int is_padding = (r->seen >= end);

        for (int ch = 0; ch < out_ch; ch++) {
            float v = 0.0f;
            if (!is_padding && in_buf != NULL) {
                v = read_sample(in_buf, (int)frame_idx, ch, in_ch, is_float);
                if (in_ch != out_ch) {
                    float center = (r->mix_mode == 2) ? 1.0f : 0.70710677f;
                    float surrounds = (in_ch == 8)
                        ? (read_sample(in_buf, (int)frame_idx, 4 + ch, in_ch, is_float) +
                           read_sample(in_buf, (int)frame_idx, 6 + ch, in_ch, is_float)) * 0.5f
                        : read_sample(in_buf, (int)frame_idx, 4 + ch, in_ch, is_float) * 0.70710677f;
                    float denom = 1.0f + center + ((in_ch == 8) ? 1.0f : 0.70710677f);
                    v = (v + center * read_sample(in_buf, (int)frame_idx, 2, in_ch, is_float) + surrounds) / denom;
                }
            }
            r->history[base + ch] = v;
            r->history[base + ch + ring_stride] = v;
        }

        if (!is_padding) frame_idx++;
        r->seen++;

        while ((r->phase / (uint64_t)r->to_rate) + (uint64_t)radius < r->seen) {
            if (out_frames >= out_capacity_frames) {
                return out_frames;
            }
            int start = (int)(r->seen % (uint64_t)taps) * out_ch;
            float* dst = out_buf + (size_t)out_frames * (size_t)out_ch;
            if (radius == 0) {
                for (int ch = 0; ch < out_ch; ch++) {
                    dst[ch] = r->history[start + ch];
                }
            } else {
                uint64_t mod = r->phase % (uint64_t)r->to_rate;
                int p_idx = (int)((mod * (uint64_t)RESAMPLER_PHASES) / (uint64_t)r->to_rate);
                const float* row = &r->kernels[(size_t)p_idx * (size_t)taps];
#if RESAMPLER_HAS_NEON
                if (r->simd_enabled) {
                    convolve_frame_neon(&r->history[start], row, taps, out_ch, dst);
                } else {
                    convolve_frame_scalar(&r->history[start], row, taps, out_ch, dst);
                }
#else
                convolve_frame_scalar(&r->history[start], row, taps, out_ch, dst);
#endif
            }
            out_frames++;
            r->phase += (uint64_t)r->from_rate;
        }
    }

    return out_frames;
}
