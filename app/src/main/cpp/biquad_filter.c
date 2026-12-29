#include "dsp_vectors.h"
#include "biquad_filter.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>
enum { PCM_BLOCK = 4096 };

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
    float beta = sqrtf(gain_abs) / Q;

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
    if (!isfinite(decay)) decay = 0.f;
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
    echo->return_gain = echo->loop_gain = 0.f;
    echo->source_power = echo->tap_power = echo->cross_power = 0.f;
    echo->power_count = echo->hold = 0;
    echo->reserve = 0.f;
}

static inline float slew_mix(float level, float target, float step) {
    if (level < target) return fminf(target,level+step);
    return fmaxf(target,level-step);
}

enum EchoGuard { ECHO_FIXED, ECHO_ADAPTIVE, ECHO_ISOLATED };

static void echo_delay_process(EchoDelay* echo, float* samples, int count,
                               float *wet, float target, float slew, enum EchoGuard adaptive) {
    if (!echo || !echo->buffer || echo->size <= 0) return;
    int buffer_len = echo->size;
    int cursor = echo->position;
    float decay = echo->decay;
    int feedback = echo->feedback;

    // When feedback is enabled, cap decay to 0.85 to strictly prevent infinite runaway
    if (feedback && decay > 0.85f) decay = 0.85f;

    // Smooth the audible return and the recirculated signal separately.
    // Slewing only the mix leaves a hard step when decay is set to zero.
    float gain = echo->return_gain, loop = echo->loop_gain;
    const float target_gain = target*decay;
    const float target_loop = feedback ? decay : 0.f;
    const float loop_step = 1.f / (.015f * echo->sample_rate);
    // Most blocks have a constant return level. Ramp only the leading
    // samples on a change, then reuse the same gain for the rest.
    int i = 0;
    // At high feedback, isolated repeats can keep their original level.
    // Reduce only the audible return when the source reinforces the tap.
    // Measure fixed time windows so PCM block boundaries have no effect.
    if (adaptive) {
        int window = (int)fmaxf(1.f,.005f*echo->sample_rate);
        for (; i < count; ++i) {
#if MM_DSP_NEON
            // Leave the decision sample to the scalar code. Neither the
            // detector window nor the ring may wrap inside this run.
            if (loop==target_loop && gain==target_gain+echo->reserve*(decay-target_gain)) {
                int run=count-i;
                if (run>buffer_len-cursor) run=buffer_len-cursor;
                if (run>=window-echo->power_count) run=window-echo->power_count-1;
                if (run>=4) {
                    int end=i+(run&~3);
                    echo->power_count+=end-i;
                    float32x4_t xx=vdupq_n_f32(0.f), yy=xx, xy=xx;
                    do {
                        float32x4_t in=finite4(vld1q_f32(samples+i));
                        float32x4_t tap=vld1q_f32(echo->buffer+cursor);
                        xx=vmlaq_f32(xx,in,in);
                        yy=vmlaq_f32(yy,tap,tap);
                        xy=vmlaq_f32(xy,in,tap);
                        vst1q_f32(samples+i,vmlaq_n_f32(in,tap,gain));
                        vst1q_f32(echo->buffer+cursor,feedback4(vmlaq_n_f32(in,tap,loop)));
                        i+=4;
                        cursor+=4;
                    } while (i<end);
                    echo->source_power+=vaddvq_f32(xx);
                    echo->tap_power+=vaddvq_f32(yy);
                    echo->cross_power+=vaddvq_f32(xy);
                    if (cursor==buffer_len) cursor=0;
                    if (i==count) break;
                }
            }
#endif
            float x = isfinite(samples[i]) ? samples[i] : 0.f;
            float tap = echo->buffer[cursor];
            echo->source_power += x*x;
            echo->tap_power += tap*tap;
            echo->cross_power += x*tap;
            if (++echo->power_count >= window) {
                float a = echo->source_power, b = echo->tap_power;
                float coherence = fabsf(echo->cross_power)/sqrtf(a*b+1e-16f);
                // Never open the return on a charged loop just because
                // the dry source stopped. Hold through gaps between taps.
                if (a > 1e-10f && b > 1e-10f) {
                    echo->reserve = adaptive==ECHO_ISOLATED ? 0.f : fmaxf(0.f, fminf(1.f, (.8f-coherence)*2.f));
                    echo->hold = echo->size + window;
                } else if (b > 1e-10f) {
                    echo->hold = echo->size + window;
                } else if (echo->hold > 0) {
                    echo->hold -= window;
                } else {
                    echo->reserve = a < 1e-10f ? 1.f : 0.f;
                }
                echo->source_power = echo->tap_power = echo->cross_power = 0.f;
                echo->power_count = 0;
            }
            float goal = target_gain + echo->reserve*(decay-target_gain);
            gain = slew_mix(gain,goal,loop_step);
            loop = slew_mix(loop,target_loop,loop_step);
            samples[i] = x + tap*gain;
            echo->buffer[cursor] = feedback_sample(x + tap*loop);
            if (++cursor == buffer_len) cursor=0;
        }
    } else {
        echo->source_power = echo->tap_power = echo->cross_power = 0.f;
        echo->power_count = echo->hold = 0;
        echo->reserve = 0.f;
    }
    for (; i < count && (gain != target_gain || loop != target_loop); ++i) {
        float in = samples[i];
        if (isnan(in) || isinf(in)) in = 0.0f;
        float delayed = echo->buffer[cursor];
        gain = slew_mix(gain,target_gain,slew);
        loop = slew_mix(loop,target_loop,loop_step);
        samples[i] = in + delayed*gain;
        echo->buffer[cursor] = feedback_sample(in + delayed*loop);
        cursor++;
        if (cursor >= buffer_len) {
            cursor = 0;
        }
    }
    for (; i < count; ++i) {
#if MM_DSP_NEON
        // Never vectorize across the wrap or a feedback dependency.
        if (i+4 <= count && cursor+4 <= buffer_len) {
            float32x4_t in = finite4(vld1q_f32(samples+i));
            float32x4_t tap = vld1q_f32(echo->buffer+cursor);
            vst1q_f32(samples+i,vmlaq_n_f32(in,tap,gain));
            vst1q_f32(echo->buffer+cursor,feedback4(vmlaq_n_f32(in,tap,loop)));
            cursor += 4;
            if (cursor == buffer_len) cursor = 0;
            i += 3;
            continue;
        }
#endif
        float in = isfinite(samples[i]) ? samples[i] : 0.f;
        float delayed = echo->buffer[cursor];
        samples[i] = in + delayed*gain;
        echo->buffer[cursor] = feedback_sample(in + delayed*loop);
        if (++cursor == buffer_len) cursor = 0;
    }
    echo->return_gain = gain;
    echo->loop_gain = loop;
    // A zero-decay line is still live while enabled; retain its history.
    *wet = target > 0.f ? target : gain;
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
    // Graphic EQ shares storage with a larger PEQ. Ignore unused slots.
    while (band_count > 0 && eq->band_center_freqs[band_count-1] <= 0) --band_count;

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

// Evaluate |H|² from the actual normalized coefficients, including both
// endpoints and every configured centre (narrow peaks between grid points).
static double magnitude2(double b0, double b1, double b2, double a1, double a2,
                         double c, double s2) {
    double nr = (b0+b2)*c+b1, dr = (1+a2)*c+a1;
    double den = dr*dr + (1-a2)*(1-a2)*s2;
    return den > 0 ? (nr*nr + (b0-b2)*(b0-b2)*s2) / den : 1;
}

static inline int transparent(const BiquadFilter *f) {
    return f->b0 == 1.f && f->b1 == 0.f && f->b2 == 0.f &&
           f->a1 == 0.f && f->a2 == 0.f;
}

static float response_gain(const BiquadEqualizer *eq, int active) {
    const BassBoostEffect *bass = eq->bass_boost;
    int shelf = bass && bass->enabled && bass->strength > .001f;
    if (!active && !shelf) return 1;
    double peak2 = 1, eq_peak2 = 1;
    int fft = active && eq->eq_type == EQ_TYPE_FFT;
    int bins = fft ? eq->hop_size : 512;
    double step = log(eq->sample_rate / 20.0) / bins;
    for (int k = 0; k <= bins + (fft ? 0 : eq->band_count); k++) {
        double hz = fft ? k * (double)eq->sample_rate / eq->fft_size :
            (k > bins ? eq->band_center_freqs[k-bins-1] : k ? 10*exp(k*step) : 0);
        double c = cos(2*M_PI*hz/eq->sample_rate);
        double s2 = fmax(0, 1-c*c);
        double base = shelf ? magnitude2(bass->b0,bass->b1,bass->b2,bass->a1,bass->a2,c,s2) : 1;
        double eq_base = fft ? (double)eq->fft_eq_gains[k]*eq->fft_eq_gains[k] : 1;
        for (int ch = 0; ch < eq->channel_count; ch++) {
            double power = eq_base;
            if (active && !fft) {
                for (int b = 0; b < eq->band_count; b++) {
                    const BiquadFilter *f = &eq->filters[ch*eq->band_count+b].target;
                    if (!transparent(f)) power *= magnitude2(f->b0,f->b1,f->b2,f->a1,f->a2,c,s2);
                }
            }
            if (power > eq_peak2) eq_peak2 = power;
            if (power*base > peak2) peak2 = power*base;
        }
    }
    // Keep flat EQ and bypass identical. A narrow EQ peak away from
    // the shelf should not cancel the entire bass allowance. Permit up
    // to half of a moderate EQ boost, tapering to zero at +6 dB.
    if (shelf && eq->safe_effects && eq->force_limit) {
        double lift = pow(10., fmin(6., .80*bass->gain_db)/20.);
        double eq_peak = sqrt(eq_peak2);
        double allowance = sqrt(fmax(1., fmin(eq_peak, 1.995262315 / eq_peak)));
        return (float)fmin(allowance / eq_peak, lift / sqrt(peak2));
    }
    // Leave flat/cut-only curves at unity. Transients still need the limiter.
    return (float)(1 / sqrt(peak2));
}

static void reset_stage(FilterStage *stage) {
    stage->current = stage->target;
    biquad_reset(&stage->current);
    stage->remaining = stage->pending = 0;
}

// Crossfade independent stable filters. Coalesce slider events during a ramp
// instead of interrupting it or reusing history with incompatible coefficients.
static inline float filter_step(FilterStage *stage, float x, int length) {
    if (stage->pending && !stage->remaining) {
        stage->pending = 0;
        stage->next = stage->target;
        stage->remaining = length;
    }
    float a = biquad_filter_sample(&stage->current,x);
    if (!stage->remaining) return a;
    float b = biquad_filter_sample(&stage->next,x);
    if (--stage->remaining == 0) stage->current = stage->next;
    return b + (a-b)*((float)stage->remaining/length);
}

// 8x polyphase reconstruction. Phase zero is an original PCM sample.
// The other seven phases use DC-normalized Hann-windowed sinc filters.
// Allow ~0.41 dB of interpolation margin below the -1 dBTP target.
enum { TP_TAPS = 96, TP_PHASES = 8 };


struct PeakLimiter {
    float coefficients[TP_TAPS][TP_PHASES];
    float *audio;
    double *gains;
    double gain_sum;
    double fast, slow, activity_step;
    double dc_bound, curvature_bound, absolute_bound;
    int write, gain_pos, attack;
};

static int init_peak_limiter(BiquadEqualizer *eq) {
    struct PeakLimiter *p = calloc(1,sizeof(*p));
    if (!p) return 0;
    eq->peak = p;
    // Reserve the entire detector window before the attack deadline, so
    // both neighbours of a reconstructed peak are already attenuated.
    eq->lookahead = (int)fmin(eq->buffer_capacity,
                             fmax(TP_TAPS+ceil(.002*eq->sample_rate), round(.005*eq->sample_rate)));
    p->attack = eq->lookahead-TP_TAPS;
    p->audio = calloc((size_t)(eq->lookahead+TP_TAPS)*eq->channel_count,sizeof(float));
    p->gains = calloc(p->attack,sizeof(double));
    if (!p->audio || !p->gains) return 0;
    p->fast = -expm1(-1.0 / (.12 * eq->sample_rate));
    p->slow = -expm1(-1.0 / (.65 * eq->sample_rate));
    p->activity_step = -expm1(-1.0 / (.08 * eq->sample_rate));
    p->dc_bound = p->absolute_bound = 1; // original PCM phase
    for (int phase=1; phase<TP_PHASES; phase++) {
        double sum = 0;
        for (int k=0; k<TP_TAPS; k++) {
            double x = M_PI*(k-(TP_TAPS/2-1)-phase/(double)TP_PHASES);
            double w = x/(TP_TAPS/2);
            double coeff = sin(x)/x * (.5 + .5*cos(w));
            p->coefficients[k][phase] = (float)coeff;
            sum += coeff;
        }
        for (int k=0; k<TP_TAPS; k++) p->coefficients[k][phase] /= sum;

        // Decompose h into two centre weights and a second difference.
        // Match the zeroth and first moments so the residual sums twice
        // to zero. Use the actual rounded FIR taps, not ideal sinc values.
        const int centre = TP_TAPS/2-1;
        double dc = 0, right = 0, absolute = 0;
        for (int k=0; k<TP_TAPS; k++) {
            double h = p->coefficients[k][phase];
            dc += h;
            right += (k-centre)*h;
            absolute += fabs(h);
        }
        double first = 0, second = 0, norm = 0;
        for (int k=0; k<TP_TAPS-2; k++) {
            first += p->coefficients[k][phase];
            if (k == centre) first -= dc-right;
            if (k == centre+1) first -= right;
            second += first;
            norm += fabs(second);
        }
        p->dc_bound = fmax(p->dc_bound,fabs(dc-right)+fabs(right));
        p->curvature_bound = fmax(p->curvature_bound,norm);
        p->absolute_bound = fmax(p->absolute_bound,absolute);
    }
    return 1;
}

static void clear_peak_delay(BiquadEqualizer *eq) {
    struct PeakLimiter *p = eq->peak;
    eq->lookahead_fill = p->write = p->gain_pos = 0;
    memset(p->audio,0,(size_t)(eq->lookahead+TP_TAPS)*eq->channel_count*sizeof(float));
    double gain = 1.0/eq->limiter_envelope;
    for (int i=0; i<p->attack; i++) p->gains[i] = gain;
    p->gain_sum = gain*p->attack;
}

static inline float reconstructed_peak(const struct PeakLimiter *p, const float *history) {
#if MM_DSP_NEON
    // Vectorize phases, not time. Each phase still sums all 96 taps in order.
    float32x4_t lo = vdupq_n_f32(0), hi = lo;
    for (int k=0; k<TP_TAPS; ++k) {
        lo = vmlaq_n_f32(lo,vld1q_f32(p->coefficients[k]),history[k]);
        hi = vmlaq_n_f32(hi,vld1q_f32(p->coefficients[k]+4),history[k]);
    }
    lo = vsetq_lane_f32(history[TP_TAPS/2-1],lo,0);
    return vmaxvq_f32(vmaxq_f32(vabsq_f32(lo),vabsq_f32(hi)));
#else
    float phases[TP_PHASES] = {0};
    for (int k=0; k<TP_TAPS; k++)
        for (int j=0; j<TP_PHASES; j++)
            phases[j] += history[k]*p->coefficients[k][j];
    float peak = fabsf(history[TP_TAPS/2-1]);
    for (int j=1; j<TP_PHASES; j++) peak = fmaxf(peak,fabsf(phases[j]));
    return peak;
#endif
}

enum { PEAK_BLOCK = 128 };

static inline uint32_t magnitude_bits(float x) {
    // IEEE-754 positive float encodings sort as unsigned integers. A NaN
    // or infinity forces full detection and its usual input sanitization.
    uint32_t bits;
    memcpy(&bits,&x,sizeof bits);
    return bits & 0x7fffffffU;
}

// For every phase and window, |h*x| <= (|left|+|right|) max|x|
// + ||second||_1 max|x[i]-2x[i+1]+x[i+2]|. Include the previous 95
// samples, even on a one-frame callback. Leave room for float rounding.
// Below threshold the envelope only uses the fact that required <= 1.
// If a transient invalidates the block bound, tighten only its centre
// term per sample. Keep the full-window curvature bound. Each bit identifies a
// channel requiring the original FIR. The linked envelope only uses
// peaks above the ceiling, so proven-safe channels may be skipped.
static int below_ceiling(const BiquadEqualizer *eq, int channels, int pos, int count,
                         uint8_t detect[PEAK_BLOCK]) {
    int flagged=0;
    const struct PeakLimiter *p = eq->peak;
    const double safe = eq->ceiling - .0001;
    int start = p->write-(TP_TAPS-1);
    if (start < 0) start += eq->lookahead;
    for (int ch=0; ch<channels; ch++) {
        const float *ring = p->audio + ch*(eq->lookahead+TP_TAPS);
        float x[TP_TAPS-1+PEAK_BLOCK];
        memcpy(x,ring+start,(TP_TAPS-1)*sizeof(float));
        memcpy(x+TP_TAPS-1,eq->channel_buffers[ch]+pos,count*sizeof(float));
        int n = TP_TAPS-1+count;
        uint32_t max_bits = 0;
        for (int i=0; i<n; i++) {
            uint32_t bits = magnitude_bits(x[i]);
            if (bits > max_bits) max_bits = bits;
        }
        // Corrupt or very large inputs need the full sanitizing path.
        if (max_bits>=magnitude_bits(8.f)) {
            memset(detect,0xff,count);
            return 0;
        }
        float amplitude;
        memcpy(&amplitude,&max_bits,sizeof amplitude);
        if (amplitude*p->absolute_bound < safe) continue;
        uint32_t max_curve = 0;
        for (int i=0; i<n-2; i++) {
            uint32_t bits = magnitude_bits(x[i]-2*x[i+1]+x[i+2]);
            if (bits > max_curve) max_curve = bits;
        }
        float curvature;
        memcpy(&curvature,&max_curve,sizeof curvature);
        double residual=curvature*p->curvature_bound;
        if (amplitude*p->dc_bound+residual<safe) continue;
        const unsigned mask = ch < 8 ? 1u<<ch : 0xff;
        if (residual>=safe) {
            if (!flagged) memset(detect,mask,count);
            else for (int i=0;i<count;i++) detect[i]|=mask;
            flagged=1;
            continue;
        }
        // The two centre weights multiply samples 47 and 48. Round
        // conservatively: the original 0.0001 margin remains intact.
        float limit=nextafterf((float)((safe-residual)/p->dc_bound),0.f);
        const float *centre=x+TP_TAPS/2-1;
        if (!flagged) memset(detect,0,count);
        for (int i=0;i<count;i++)
            if (fabsf(centre[i])>=limit || fabsf(centre[i+1])>=limit) detect[i]|=mask;
        flagged=1;
    }
    return !flagged;
}

// While the limiter is completely idle the gain history is all ones.
// Exchange contiguous PCM runs without evaluating the envelope per frame.
static int delay_unity(BiquadEqualizer *eq, int channels, int pos, int n, int written) {
    struct PeakLimiter *p = eq->peak;
    int delay = eq->lookahead;
    while (n > 0) {
        int len = n < delay-p->write ? n : delay-p->write;
        int ready = eq->lookahead_fill == delay;
        for (int ch=0; ch<channels; ch++) {
            float *ring = p->audio + ch*(delay+TP_TAPS);
            float *samples = eq->channel_buffers[ch];
            float temp[PEAK_BLOCK];
            if (ready) memcpy(temp,ring+p->write,len*sizeof(float));
            memcpy(ring+p->write,samples+pos,len*sizeof(float));
            if (p->write < TP_TAPS) {
                int mirror = len < TP_TAPS-p->write ? len : TP_TAPS-p->write;
                memcpy(ring+delay+p->write,samples+pos,mirror*sizeof(float));
            }
            if (ready) memcpy(samples+written,temp,len*sizeof(float));
        }
        if (ready) written += len;
        else eq->lookahead_fill += len;
        p->write += len;
        if (p->write == delay) p->write = 0;
        pos += len;
        n -= len;
    }
    return written;
}

static int limit_pcm(BiquadEqualizer *eq, int channels, int frames) {
    struct PeakLimiter *p = eq->peak;
    const int delay = eq->lookahead;
    const double sr = eq->sample_rate;
    int written = 0;
    int skip = 0;
    uint8_t detect[PEAK_BLOCK];
    for (int i=0; i<frames; i++) {
        if (i % PEAK_BLOCK == 0) {
            int n = frames-i < PEAK_BLOCK ? frames-i : PEAK_BLOCK;
            skip = below_ceiling(eq,channels,i,n,detect);
            if (skip && eq->limiter_activity == 0 && eq->limiter_envelope == 1 &&
                p->gain_sum == p->attack && !eq->limiter_hold_counter) {
                written = delay_unity(eq,channels,i,n,written);
                i += n-1;
                continue;
            }
        }
        float peak = 0;
        int ready = eq->lookahead_fill == delay;
        for (int ch=0; ch<channels; ch++) {
            float *ring = p->audio + ch*(delay+TP_TAPS);
            float x = eq->channel_buffers[ch][i];
            if (!isfinite(x)) x = 0;
            if (ready) eq->channel_buffers[ch][written] = ring[p->write];
            ring[p->write] = x;
            // Mirror the first taps for contiguous reads across the wrap.
            if (p->write < TP_TAPS) ring[delay+p->write] = x;
            if (skip || (ch < 8 && !(detect[i%PEAK_BLOCK] & (1u<<ch)))) continue;
            int start = p->write+1-TP_TAPS;
            if (start < 0) start += delay;
            peak = fmaxf(peak,reconstructed_peak(p,ring+start));
        }
        if (++p->write == delay) p->write = 0;

        double required = peak/eq->ceiling;
        eq->limiter_activity += ((required > 1) - eq->limiter_activity)*p->activity_step;
        double weight = fmin(1.0,eq->limiter_activity*5);
        double env = eq->limiter_envelope;
        if (required > 1 && required >= .99*env) {
            env = fmax(env,required);
            eq->limiter_hold_counter = (int)(sr*(.035+.165*weight));
        } else if (eq->limiter_hold_counter > 0) {
            eq->limiter_hold_counter--;
        } else if (env > 1) {
            env += (1-env)*eq->release_scale*(p->fast+weight*(p->slow-p->fast));
            if (env < 1.0001) env = 1;
            env = fmax(env,required);
        }
        eq->limiter_envelope = env;

        // Moving average of linked gain, in advance of the delayed PCM.
        // Hold exceeds the attack window. No per-peak scans or allocations.
        double gain = 1.0/env;
        p->gain_sum += gain-p->gains[p->gain_pos];
        p->gains[p->gain_pos] = gain;
        if (++p->gain_pos == p->attack) p->gain_pos = 0;
        if (!ready) {
            eq->lookahead_fill++;
            continue;
        }
        float g = (float)fmin(1.0,fmax(0.0,p->gain_sum/p->attack));
        for (int ch=0; ch<channels; ch++)
            eq->channel_buffers[ch][written] *= g;
        written++;
    }
    for (int ch=0; ch<channels; ch++) eq->channel_maxs[ch] = eq->limiter_envelope;
    return written;
}

BiquadEqualizer* biquad_equalizer_create(int channel_count, int band_count, float sample_rate) {
    if (channel_count <= 0 || band_count <= 0) return NULL;
    int actual_channels = channel_count < 2 ? 2 : channel_count;
    BiquadEqualizer* eq = (BiquadEqualizer*) calloc(1, sizeof(BiquadEqualizer));
    if (!eq) return NULL;

    eq->channel_count = actual_channels;
    eq->band_count = band_count;
    eq->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    eq->eq_type = EQ_TYPE_IIR;
    eq->ceiling = .85;
    eq->release_scale = 1;
    eq->limiter_envelope = 1.0f;

    int total_filters = actual_channels * band_count;
    eq->filters = (FilterStage*) calloc(total_filters, sizeof(FilterStage));
    eq->channel_maxs = (float*) malloc(actual_channels * sizeof(float));
    eq->channel_buffers = (float**) calloc(actual_channels, sizeof(float*));
    eq->channel_delays = (EchoDelay*) calloc(actual_channels, sizeof(EchoDelay));

    // Channel layout is fixed at configure(). Chunk large inputs instead of
    // reallocating interdependent arrays in the audio callback.
    if (!eq->filters || !eq->channel_maxs || !eq->channel_buffers || !eq->channel_delays) goto fail;
    eq->buffer_capacity = PCM_BLOCK;
    for (int ch = 0; ch < actual_channels; ch++) {
        eq->channel_maxs[ch] = 1.0f;
        eq->channel_buffers[ch] = (float*) malloc(eq->buffer_capacity * sizeof(float));
        if (!eq->channel_buffers[ch]) goto fail;
        echo_delay_init(&eq->channel_delays[ch], eq->sample_rate);
    }

    for (int i = 0; i < total_filters; i++) {
        eq->filters[i].target.b0 = eq->filters[i].current.b0 = 1.0f;
    }

    // FFT Equalizer initialization
    eq->band_gains_db = (float*) calloc(band_count, sizeof(float));
    eq->band_center_freqs = (float*) calloc(band_count, sizeof(float));
    if (!eq->band_gains_db || !eq->band_center_freqs) goto fail;
    const float default_centers[10] = {31.0f, 62.0f, 125.0f, 250.0f, 500.0f, 1000.0f, 2000.0f, 4000.0f, 8000.0f, 16000.0f};
    for (int b = 0; b < band_count; b++) {
        eq->band_center_freqs[b] = (b < 10) ? default_centers[b] : 1000.0f;
    }

    eq->fft_size = 1024;
    eq->hop_size = 512;
    eq->fft_ctx = fft_create(eq->fft_size);
    int half_fft = eq->fft_size / 2;
    eq->fft_eq_gains = (float*) malloc((half_fft + 1) * sizeof(float));
    eq->dry_delay = calloc((size_t)actual_channels*eq->fft_size, sizeof(float));
    if (!eq->fft_ctx || !eq->fft_eq_gains || !eq->dry_delay) goto fail;
    for (int k = 0; k <= half_fft; k++) {
        eq->fft_eq_gains[k] = 1.0f;
    }

    eq->fft_in_fifo = (float**) calloc(actual_channels, sizeof(float*));
    eq->fft_in_fifo_count = (int*) calloc(actual_channels, sizeof(int));
    eq->fft_history = (float**) calloc(actual_channels, sizeof(float*));
    eq->fft_overlap = (float**) calloc(actual_channels, sizeof(float*));
    // At most two pending hops, including the newly computed hop.
    eq->fft_out_fifo_capacity = eq->fft_size;
    eq->fft_out_fifo = (float**) calloc(actual_channels, sizeof(float*));
    eq->fft_out_fifo_head = (int*) calloc(actual_channels, sizeof(int));
    eq->fft_out_fifo_count = (int*) calloc(actual_channels, sizeof(int));

    if (!eq->fft_in_fifo || !eq->fft_in_fifo_count || !eq->fft_history ||
        !eq->fft_overlap || !eq->fft_out_fifo || !eq->fft_out_fifo_head ||
        !eq->fft_out_fifo_count) goto fail;
    for (int ch = 0; ch < actual_channels; ch++) {
        eq->fft_in_fifo[ch] = (float*) calloc(eq->hop_size, sizeof(float));
        eq->fft_history[ch] = (float*) calloc(eq->hop_size, sizeof(float));
        eq->fft_overlap[ch] = (float*) calloc(eq->hop_size, sizeof(float));
        eq->fft_out_fifo[ch] = (float*) calloc(eq->fft_out_fifo_capacity, sizeof(float));
        if (!eq->fft_in_fifo[ch] || !eq->fft_history[ch] || !eq->fft_overlap[ch] ||
            !eq->fft_out_fifo[ch]) goto fail;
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
    eq->limiter_activity = 0;
    eq->eq_headroom_current = eq->headroom_target = 1.0f;
    eq->response_dirty = 1;
    eq->ramp_length = (int)fmax(1, .015 * eq->sample_rate);
    memset(eq->wet, 0, sizeof(eq->wet));
    memset(&eq->delay_meter,0,sizeof(eq->delay_meter));
    eq->reverb_position = 0.f;
    memset(eq->sweep, 0, sizeof(eq->sweep));
    memset(eq->level, 0, sizeof(eq->level));
    eq->balance_amount = eq->stack_wet = eq->stack_lift = eq->stack_program = 0.f;
    eq->delayed = eq->delay_pos = eq->delay_fill = 0;
    eq->eq_wet = eq->fft_mix = eq->fft_warmup = eq->transitions_pending = 0;
    eq->fade_in_total = (int)(eq->sample_rate * 0.020f);
    if (eq->fade_in_total < 1) eq->fade_in_total = 1;
    eq->fade_in_pos = 0;

    if (!init_peak_limiter(eq)) goto fail;
    clear_peak_delay(eq);
    return eq;
fail:
    biquad_equalizer_destroy(eq);
    return NULL;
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
    if (eq->peak) {
        free(eq->peak->audio);
        free(eq->peak->gains);
        free(eq->peak);
    }
    free(eq->dry_delay);
    free(eq);
}

void biquad_equalizer_reset(BiquadEqualizer* eq) {
    if (!eq) return;
    int total_filters = eq->channel_count * eq->band_count;
    for (int i = 0; i < total_filters; i++) {
        reset_stage(&eq->filters[i]);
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
    eq->eq_headroom_current = eq->headroom_target = 1.0f;
    eq->response_dirty = 1;
    eq->ramp_length = (int)fmax(1, .015 * eq->sample_rate);
    memset(eq->wet, 0, sizeof(eq->wet));
    memset(&eq->delay_meter,0,sizeof(eq->delay_meter));
    eq->reverb_position = 0.f;
    memset(eq->sweep, 0, sizeof(eq->sweep));
    memset(eq->level, 0, sizeof(eq->level));
    eq->balance_amount = eq->stack_wet = eq->stack_lift = eq->stack_program = 0.f;
    eq->delayed = eq->delay_pos = eq->delay_fill = 0;
    eq->eq_wet = eq->fft_mix = eq->fft_warmup = eq->transitions_pending = 0;
    eq->fade_in_total = (int)(eq->sample_rate * 0.020f);
    if (eq->fade_in_total < 1) eq->fade_in_total = 1;
    eq->fade_in_pos = 0;
    eq->lookahead_fill = 0;
    biquad_equalizer_reset_limiter(eq);
    clear_peak_delay(eq);
}

void biquad_equalizer_reset_limiter(BiquadEqualizer* eq) {
    if (!eq) return;
    // A live reset must not discard already queued PCM or its peak protection.
    if (eq->lookahead_fill) {
        eq->limiter_hold_counter = eq->lookahead;
        eq->limiter_activity = 0;
        return;
    }
    eq->limiter_envelope = 1.0f;
    eq->limiter_hold_counter = 0;
    eq->limiter_activity = 0;
    if (eq->channel_maxs) {
        for (int ch = 0; ch < eq->channel_count; ch++) {
            eq->channel_maxs[ch] = 1.0f;
        }
    }
}

void biquad_equalizer_configure_band(BiquadEqualizer* eq, int channel, int band, int type, float center_freq, float sample_rate, float Q, float gainDB) {
    if (!eq || !eq->filters) return;
    if (band < 0 || band >= eq->band_count) return;

    BiquadFilter target = {0};
    biquad_configure(&target, type, center_freq, sample_rate, Q, gainDB);
    for (int ch = 0; ch < eq->channel_count; ch++) {
        if (channel >= 0 && channel != ch) continue;
        FilterStage *stage = &eq->filters[ch*eq->band_count+band];
        if (!memcmp(&target, &stage->target, sizeof target)) continue;
        stage->target = target;
        if (!eq->eq_wet || eq->fft_mix == eq->ramp_length) reset_stage(stage);
        else stage->pending = 1;
    }
    eq->response_dirty = 1;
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
        eq->response_dirty = 1;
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
    if (!isfinite(gain_db)) gain_db = 0.0f;
    if (gain_db < -24.0f) gain_db = -24.0f;
    if (gain_db > 15.0f) gain_db = 15.0f;
    eq->replay_gain_db = gain_db;
    eq->replay_gain_enabled = (fabsf(gain_db) > 0.01f) ? 1 : 0;
    eq->replay_gain_target = eq->replay_gain_enabled ? powf(10.0f, gain_db / 20.0f) : 1.0f;
}

void biquad_equalizer_set_bass_boost_params(BiquadEqualizer* eq, int enabled, float strength) {
    if (!eq || !eq->bass_boost) return;
    eq->response_dirty = 1;
    if (enabled && !eq->bass_boost->enabled && !eq->wet[BASS]) bass_boost_reset(eq->bass_boost);
    if (!enabled && eq->wet[BASS]) {
        eq->bass_boost->enabled = 0; // Preserve the old parameters through fade-out.
        return;
    }
    bass_boost_set_params(eq->bass_boost, enabled, strength, eq->sample_rate);
}

void biquad_equalizer_set_virtualizer_params(BiquadEqualizer* eq, int enabled, float strength) {
    if (!eq || !eq->virtualizer) return;
    if (enabled && !eq->virtualizer->enabled && !eq->wet[SPATIAL]) virtualizer_reset(eq->virtualizer);
    if (!enabled && eq->wet[SPATIAL]) {
        eq->virtualizer->enabled = 0; // Preserve the old parameters through fade-out.
        return;
    }
    virtualizer_set_params(eq->virtualizer, enabled, strength, eq->sample_rate);
}

void biquad_equalizer_set_reverb_params(BiquadEqualizer* eq, int enabled, float room_size, float damping, float mix) {
    if (!eq || !eq->reverb) return;
    if (enabled && !eq->reverb->enabled && !eq->wet[REVERB]) reverb_reset(eq->reverb);
    if (!enabled && eq->wet[REVERB]) {
        eq->reverb->enabled = 0; // Preserve the old parameters through fade-out.
        return;
    }
    reverb_set_params(eq->reverb, enabled, room_size, damping, mix, eq->sample_rate);
}

void biquad_equalizer_set_chorus_params(BiquadEqualizer* eq, int enabled, float rate, float depth, float mix) {
    if (!eq || !eq->chorus) return;
    if (enabled && !eq->chorus->enabled && !eq->wet[CHORUS]) chorus_reset(eq->chorus);
    if (!enabled && eq->wet[CHORUS]) {
        eq->chorus->enabled = 0; // Preserve the old parameters through fade-out.
        return;
    }
    chorus_set_params(eq->chorus, enabled, rate, depth, mix, eq->sample_rate);
}

void biquad_equalizer_set_flanger_params(BiquadEqualizer* eq, int enabled, float rate, float depth, float feedback, float mix) {
    if (!eq || !eq->flanger) return;
    if (enabled && !eq->flanger->enabled && !eq->wet[FLANGER]) flanger_reset(eq->flanger);
    if (!enabled && eq->wet[FLANGER]) {
        eq->flanger->enabled = 0; // Preserve the old parameters through fade-out.
        return;
    }
    flanger_set_params(eq->flanger, enabled, rate, depth, feedback, mix, eq->sample_rate);
}

void biquad_equalizer_set_polyphony_params(BiquadEqualizer* eq, int enabled, int semitones, float detune_cents, float mix) {
    if (!eq || !eq->polyphony) return;
    // Treat unison as bypass so moving to/from zero uses the normal fade.
    if (!semitones && fabsf(detune_cents) < .01f) enabled = 0;
    if (enabled && !eq->polyphony->enabled && !eq->wet[POLY]) polyphony_reset(eq->polyphony);
    if (!enabled && eq->wet[POLY]) {
        eq->polyphony->enabled = 0; // Preserve the old parameters through fade-out.
        return;
    }
    polyphony_set_params(eq->polyphony, enabled, semitones, detune_cents, mix, eq->sample_rate);
}

void biquad_equalizer_set_delay_params(BiquadEqualizer* eq, int enabled, float delay_time, float feedback, float mix) {
    if (!eq || !eq->delay) return;
    if (enabled && !eq->delay->enabled && !eq->wet[DELAY]) delay_reset(eq->delay);
    if (!enabled && eq->wet[DELAY]) {
        eq->delay->enabled = 0; // Preserve the old parameters through fade-out.
        return;
    }
    delay_set_params(eq->delay, enabled, delay_time, feedback, mix, eq->sample_rate);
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

    // Each call is <= MIX_BLOCK (256). The FIFO holds at most one
    // pending hop plus one newly computed hop before the read below.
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
                out_fifo[(head + out_count) & (cap-1)] = out_val;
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
        head = (head + 1) & (cap-1);
        out_count--;
    }
    for (int i = to_pop; i < frames_count; i++) {
        samples[i] = 0.0f;
    }

    eq->fft_out_fifo_head[ch] = head;
    eq->fft_out_fifo_count[ch] = out_count;
}

// Fixed scratch space, independent of the player's PCM buffer size.
enum { MIX_BLOCK = 256 };

static int advance_mix(int value, int on, int length) {
    return on ? (value < length ? value+1 : length) : (value ? value-1 : 0);
}

// Only two reinforcing feedback loops need shared headroom. Neither
// spatial width nor unrelated mix sliders should attenuate a wet path.
static float loop_budget(const BiquadEqualizer *eq, int echo) {
    if (!eq->safe_effects || !echo || !eq->channel_delays[0].feedback ||
        !eq->delay || !eq->delay->enabled) return 1.f;
    float fb = fminf(eq->channel_delays[0].decay, eq->delay->feedback);
    float overlap = fminf(1.f, 4.f*eq->delay->mix)*fminf(1.f,fmaxf(0.f,(fb-.5f)/.3f));
    return 1.f/(1.f+.5f*overlap);
}

// Fixed eight-frame power estimates carry across PCM boundaries. Interpolate
// the correction on the summed signal, outside the feedback path.
static inline void sweep_update(struct SweepState *s, float alpha, float scale) {
    // A slower estimate compares input power to the first correction's
    // output. Limit the second boost to 15% to protect transient peaks.
    float slow=fminf(1.f,alpha*.35f);
    s->reference+=slow*(s->xx*.125f-s->reference);
    s->actual+=slow*(s->zz*.125f-s->actual);
    s->zz=0;
    s->input += alpha*(s->xx*.125f-s->input);
    s->output += alpha*(s->yy*.125f-s->output);
    s->tap += alpha*(s->tt*.125f-s->tap);
    s->xx=s->yy=s->tt=0.f;
    s->count=0;
    float ratio=sqrtf((s->input*scale+1e-8f)/(s->output+1e-8f));
    float overlap=fminf(1.f,64.f*fminf(s->tap,s->input)/(s->input+s->tap+1e-8f));
    float target=(fminf(3.f,fmaxf(.15f,ratio))-1.f)*overlap;
    float trim=sqrtf((s->reference*scale+1e-8f)/(s->actual+1e-8f));
    float aim=(fminf(1.15f,fmaxf(.65f,trim))-1.f)*overlap;
    s->trimstep=(aim-s->trim)*fminf(1.f,alpha*1.5f)*.125f;
    s->step=(target-s->gain)*alpha*.125f;
}

static inline float balance_sweep(struct SweepState *s, float x, float y,
                                  float mix, float alpha) {
    float tap=y-(1.f-mix)*x;
    s->xx+=x*x;
    s->yy+=y*y;
    s->tt+=tap*tap;
    float depth=fminf(1.f,fmaxf(0.f,10.f*(mix-.05f)));
    float value=y*(1.f+depth*fminf(1.f,4.f*mix)*s->gain);
    s->zz+=value*value;
    value*=1.f+s->trim*depth*fminf(1.f,4.f*mix);
    s->trim+=s->trimstep;
    s->gain+=s->step;
    if (++s->count==8) sweep_update(s,alpha,mix*mix+(1.f-mix)*(1.f-mix));
    return value;
}

// Once the controls settle, process complete power windows in parallel.
// Finish a partial window first so a different PCM split cannot move the
// envelope update. No read crosses the end of a callback.
static void sweep_block(struct SweepState *s, const float *dry, float *audio,
                        int n, float mix, float alpha) {
    int i = 0;
    for (; i < n && s->count; ++i)
        audio[i] = balance_sweep(s,dry[i],audio[i],mix,alpha);
    float direct = 1.f-mix;
    float scale = direct*direct + mix*mix;
    float depth = fminf(1.f,10.f*(mix-.05f))*fminf(1.f,4.f*mix);
    for (; i+8 <= n; i+=8) {
#if MM_DSP_NEON
        const float32x4_t lanes = {0.f,1.f,2.f,3.f};
        float32x4_t power = vdupq_n_f32(0.f);
        float32x4_t raw = power, tap = power, corrected = power;
        for (int j=0; j<8; j+=4) {
            float32x4_t x = vld1q_f32(dry+i+j);
            float32x4_t y = vld1q_f32(audio+i+j);
            float32x4_t t = direct==0.f ? y : vmlsq_n_f32(y,x,direct);
            float32x4_t k = vaddq_f32(lanes,vdupq_n_f32((float)j));
            float32x4_t g = vmlaq_n_f32(vdupq_n_f32(1.f+depth*s->gain),k,depth*s->step);
            float32x4_t h = vmlaq_n_f32(vdupq_n_f32(1.f+depth*s->trim),k,depth*s->trimstep);
            float32x4_t z = vmulq_f32(y,g);
            power = vmlaq_f32(power,x,x);
            raw = vmlaq_f32(raw,y,y);
            if (direct!=0.f) tap = vmlaq_f32(tap,t,t);
            corrected = vmlaq_f32(corrected,z,z);
            vst1q_f32(audio+i+j,vmulq_f32(z,h));
        }
        s->xx = vaddvq_f32(power);
        s->yy = vaddvq_f32(raw);
        s->tt = direct==0.f ? s->yy : vaddvq_f32(tap);
        s->zz = vaddvq_f32(corrected);
#else
        float xx=0, yy=0, tt=0, zz=0;
        for (int j=0; j<8; ++j) {
            float x=dry[i+j], y=audio[i+j], tap=y-direct*x;
            float z=y*(1.f+depth*(s->gain+j*s->step));
            xx+=x*x;
            yy+=y*y;
            tt+=tap*tap;
            zz+=z*z;
            audio[i+j]=z*(1.f+depth*(s->trim+j*s->trimstep));
        }
        s->xx=xx;
        s->yy=yy;
        s->tt=tt;
        s->zz=zz;
#endif
        s->gain+=8.f*s->step;
        s->trim+=8.f*s->trimstep;
        sweep_update(s,alpha,scale);
    }
    for (; i<n; ++i)
        audio[i] = balance_sweep(s,dry[i],audio[i],mix,alpha);
}

// Judge overlap on the unmixed taps, outside the feedback loop. Both
// channels share a gain so the stereo delay offset cannot move the image.
static inline void meter_delay(struct DelayMeter *m, float l, float r, float dl, float dr,
                               int window, int hold, float spare) {
    m->input+=l*l+r*r;
    m->tap+=dl*dl+dr*dr;
    m->cross_l+=l*dl;
    m->cross_r+=r*dr;
    if (++m->count < window) return;
    if (m->input>1e-10f) {
        float goal=0.f;
        if (m->tap>1e-10f) {
            float corr=(fabsf(m->cross_l)+fabsf(m->cross_r))/sqrtf(m->input*m->tap+1e-20f);
            goal=spare*fminf(1.f,fmaxf(0.f,(.75f-corr)*2.f));
            m->hold=hold;
        }
        // Close immediately on coherent input. The mix itself slews.
        m->reserve=goal>0.f ? m->reserve+.05f*(goal-m->reserve) : 0.f;
    } else if (m->tap>1e-10f) {
        m->hold=hold;
    } else if (m->hold>0) {
        m->hold-=window;
    } else {
        m->reserve=1.f;
    }
    m->input=m->tap=m->cross_l=m->cross_r=0.f;
    m->count=0;
}

static void mix_effect(BiquadEqualizer *eq, enum DspStage stage, int *enabled,
                       int channels, int frames, float budget) {
    if (!enabled) return;
    int on = *enabled;
    float wet = eq->wet[stage];
    if (!on && !wet) return;
    eq->transitions_pending = 1;
    // Ramp the actual mix, including slider and stack changes.
    float *mix = NULL;
    switch (stage) {
        case POLY: mix=&eq->polyphony->mix; break;
        case DELAY: mix=&eq->delay->mix; break;
        case CHORUS: mix=&eq->chorus->mix; break;
        case FLANGER: mix=&eq->flanger->mix; break;
        case REVERB: mix=&eq->reverb->mix; break;
        default: break;
    }
    float requested = mix ? *mix : 1.f;
    float fraction = requested;
    if (eq->safe_effects && mix) {
        if (stage == DELAY) {
            // Only high feedback needs a coherent loop gain bound.
            // At ordinary feedback allow the full wet range.
            float fb = eq->delay->feedback;
            float normal = requested;
            float guarded = .60f*requested;
            if (fb > 0.f)
                guarded = fminf(guarded, .16f*sqrtf(requested*budget)/fb);
            guarded *= 1.f-fb;
            float blend = fminf(1.f, fmaxf(0.f, (.8f-fb)/.3f));
            if (fb > .5f) normal *= (1.f-fb)/fb;
            guarded *= sqrtf(budget);
            fraction = guarded + blend*(normal-guarded);
        } else if (stage == REVERB) {
            float dry = 1.f-requested;
            float normal = requested/sqrtf(dry*dry+requested*requested);
            float spare = fminf(1.f, 2.f*(1.f-eq->reverb->room_size));
            fraction = .25f*requested + spare*(normal-.25f*requested);
        }
    }
    float target = on ? fminf(1.f,fmaxf(0.f,fraction)) : 0.f;
    float slew = (eq->safe_effects && mix ? .2f : 1.f)/eq->ramp_length;
    // At a steady level the processor can do its own dry/wet blend.
    // The two moving taps also need the input as a power reference.
    // Very quiet sends cannot form deep notches. Skip their analysis
    // and ramp compensation in smoothly above 5% wet.
    int balance = eq->safe_effects && (stage == CHORUS || stage == FLANGER)
                  && fmaxf(wet,target) > .05f;
    // Cascaded moving taps form shorter notches than a single sweep.
    // Keep the slower response when the second tap is bypassed.
    int paired = balance && eq->chorus && eq->flanger &&
                 eq->chorus->enabled && eq->flanger->enabled &&
                 eq->chorus->mix > .05f && eq->flanger->mix > .05f;
    float alpha = fminf(1.f,8.f/((paired ? .00055f : .0015f)*eq->sample_rate));
    struct SweepState *state=eq->sweep[stage == FLANGER];
    if (balance && wet <= .05f) memset(state,0,2*sizeof(*state));
    int adaptive = stage==DELAY && on && eq->safe_effects &&
                   eq->delay->feedback>.5f && requested>target;
    int window=0;
    int hold=0;
    // When two loops reinforce each other keep the coherent bound.
    // For unrelated material use the energy of a geometric decay.
    float spare=0.f;
    if (adaptive) {
        window=(int)fmaxf(1.f,.005f*eq->sample_rate);
        float fb=eq->delay->feedback;
        spare=fminf(1.f,sqrtf(1.f-fb*fb)/requested)*fmaxf(0.f,3.f*budget-2.f);
        hold=(int)((fminf(2.f,eq->delay->delay_time)+eq->delay->stereo_offset)*eq->sample_rate)+window;
    } else if (stage==DELAY) {
        memset(&eq->delay_meter,0,sizeof(eq->delay_meter));
    }
    int steady = !adaptive && mix && target == wet && target > .001f;
    // Reverb is diffuse: preserve dry energy as its return rises.
    int equal_power = stage == REVERB && eq->safe_effects;
    // Ramp in slider space. Linear wet steps near unity would make
    // sqrt(1-wet²) jump at the end of a full-wet transition.
    float position=0.f, destination=0.f;
    if (equal_power && !steady) {
        position=eq->reverb_position;
        destination=target/(target+sqrtf(1.f-target*target));
    }
    if (stage == REVERB) eq->reverb->preserve_dry = steady && equal_power;
    if (mix) *mix = steady ? target : 1.f;
    // The processors normally bypass disabled effects. Run the previous
    // settings until the wet signal has faded completely.
    *enabled = 1;
    for (int offset = 0; offset < frames && (on || wet); offset += MIX_BLOCK) {
        int n = frames-offset < MIX_BLOCK ? frames-offset : MIX_BLOCK;
        float *left = eq->channel_buffers[0]+offset;
        float *right = channels > 1 ? eq->channel_buffers[1]+offset : left;
        float dry[2][MIX_BLOCK];
        int fading = !steady && (target < 1.f || wet < 1.f);
        if (fading || balance) {
            memcpy(dry[0],left,n*sizeof(float));
            memcpy(dry[1],right,n*sizeof(float));
        }
        switch (stage) {
            case POLY: polyphony_process(eq->polyphony,left,right,n); break;
            case DELAY: delay_process(eq->delay,left,right,n); break;
            case CHORUS: chorus_process(eq->chorus,left,right,n); break;
            case FLANGER: flanger_process(eq->flanger,left,right,n); break;
            case REVERB: reverb_process(eq->reverb,left,right,n); break;
            case BASS: bass_boost_process(eq->bass_boost,left,right,n); break;
            case SPATIAL: virtualizer_process(eq->virtualizer,left,right,n); break;
            default: break;
        }
        if (steady && balance) {
            sweep_block(state,dry[0],left,n,wet,alpha);
            if (right != left) sweep_block(state+1,dry[1],right,n,wet,alpha);
        } else if (fading || balance) {
            for (int i = 0; i < n; i++) {
#if MM_DSP_NEON
                // A fixed mix can be processed in parallel right up to the
                // next detector boundary. Preserve the mono alias path.
                if (adaptive && right!=left && i+4<=n &&
                    wet==target+eq->delay_meter.reserve*(requested-target)) {
                    struct DelayMeter *m=&eq->delay_meter;
                    int run=window-m->count-1;
                    if (run>n-i) run=n-i;
                    if (run>=4) {
                        int end=i+(run&~3);
                        m->count+=end-i;
                        float32x4_t xx=vdupq_n_f32(0.f), yy=xx, xl=xx, xr=xx;
                        do {
                            float32x4_t l=vld1q_f32(dry[0]+i), r=vld1q_f32(dry[1]+i);
                            float32x4_t dl=vld1q_f32(left+i), dr=vld1q_f32(right+i);
                            xx=vmlaq_f32(vmlaq_f32(xx,l,l),r,r);
                            yy=vmlaq_f32(vmlaq_f32(yy,dl,dl),dr,dr);
                            xl=vmlaq_f32(xl,l,dl);
                            xr=vmlaq_f32(xr,r,dr);
                            vst1q_f32(left+i,vmlaq_n_f32(vmulq_n_f32(l,1.f-wet),dl,wet));
                            vst1q_f32(right+i,vmlaq_n_f32(vmulq_n_f32(r,1.f-wet),dr,wet));
                            i+=4;
                        } while(i<end);
                        m->input+=vaddvq_f32(xx);
                        m->tap+=vaddvq_f32(yy);
                        m->cross_l+=vaddvq_f32(xl);
                        m->cross_r+=vaddvq_f32(xr);
                        if (i==n) break;
                    }
                }
#endif
                if (fading) {
                    float direct;
                    if (equal_power) {
                        position=slew_mix(position,destination,slew);
                        float dry_pos=1.f-position;
                        float norm=1.f/sqrtf(position*position+dry_pos*dry_pos);
                        wet=position==destination ? target : fminf(1.f,position*norm);
                        direct=dry_pos*norm;
                    } else {
                        float goal=target;
                        if (adaptive) {
                            goal+=eq->delay_meter.reserve*(requested-target);
                            meter_delay(&eq->delay_meter,dry[0][i],dry[1][i],left[i],right[i],window,hold,spare);
                        }
                        wet=slew_mix(wet,goal,slew);
                        direct=1.f-wet;
                    }
                    left[i] = direct*dry[0][i] + wet*left[i];
                    if (right != left) right[i] = direct*dry[1][i] + wet*right[i];
                }
                if (balance) {
                    left[i] = balance_sweep(state,dry[0][i],left[i],wet,alpha);
                    if (right != left)
                        right[i] = balance_sweep(state+1,dry[1][i],right[i],wet,alpha);
                }
            }
        }
    }
    if (stage == REVERB) {
        eq->reverb->preserve_dry = 0;
        eq->reverb_position = equal_power && !steady ? position : wet/(wet+sqrtf(1.f-wet*wet));
    }
    if (mix) *mix = requested;
    *enabled = on;
    eq->wet[stage] = wet;
}

static void mix_echo(BiquadEqualizer *eq, int on, int channels, int frames, float budget) {
    if (!on && !eq->wet[ECHO]) return;
    eq->transitions_pending = 1;
    float wet = 0;
    for (int ch = 0; ch < channels; ch++) {
        wet = eq->wet[ECHO];
        if (on && !wet) echo_delay_reset(&eq->channel_delays[ch]);
        EchoDelay *line = &eq->channel_delays[ch];
        float weight = 1.f;
        if (eq->safe_effects) {
            // A single repeat needs no loop reserve. For feedback,
            // bound the sum of the repeats as decay approaches its cap.
            float fb = line->feedback ? fminf(line->decay,.85f) : 0.f;
            float spare = fminf(1.f,2.f*budget)*fminf(1.f,(.85f-fb)/.35f);
            weight = .2f*budget*(1.f-fb);
            weight += spare*(1.f-weight);
        }
        float slew = (eq->safe_effects ? .2f : 1.f)/eq->ramp_length;
        echo_delay_process(line,eq->channel_buffers[ch],frames,&wet,on ? weight : 0.f,slew,
                           on && eq->safe_effects && line->feedback && line->decay > .5f ?
                           (budget<1.f ? ECHO_ISOLATED : ECHO_ADAPTIVE) : ECHO_FIXED);
    }
    eq->wet[ECHO] = wet;
}

static void mix_eq(BiquadEqualizer *eq, int on, int channels, int frames) {
    int length = eq->ramp_length;
    int want_fft = on && eq->eq_type == EQ_TYPE_FFT;
    if (eq->response_dirty || on != eq->last_eq_active) {
        eq->headroom_target = response_gain(eq,on);
        eq->response_dirty = 0;
        eq->last_eq_active = on;
    }
    if (!eq->delayed && !on && !eq->eq_wet && eq->headroom_target == 1 && eq->eq_headroom_current == 1)
        return;
    eq->transitions_pending = 1;
    int wet = 0, fft = 0, warmup = 0;
    float gain = 1;
    for (int ch = 0; ch < channels; ch++) {
        FilterStage *stages = eq->filters + ch*eq->band_count;
        wet = eq->eq_wet;
        fft = eq->fft_mix;
        warmup = eq->fft_warmup;
        gain = eq->eq_headroom_current;
        if (eq->delayed && !eq->delay_fill) {
            // Prime a fresh FFT path while the previous path is still audible.
            eq->fft_in_fifo_count[ch] = eq->fft_out_fifo_head[ch] = 0;
            eq->fft_out_fifo_count[ch] = eq->hop_size;
            memset(eq->fft_history[ch],0,eq->hop_size*sizeof(float));
            memset(eq->fft_overlap[ch],0,eq->hop_size*sizeof(float));
            memset(eq->fft_out_fifo[ch],0,eq->hop_size*sizeof(float));
            warmup = eq->fft_size;
            if (!wet) fft = length;
        }
        if (on && !want_fft && (!wet || fft == length))
            for (int b = 0; b < eq->band_count; b++) reset_stage(&stages[b]);
        // Compact once per channel/block. A bypassed stage may still have
        // a queued update or fade in progress, in which case it must run.
        FilterStage *live[32];
        int count = 0, changing = 0;
        const int compact = eq->band_count <= (int)(sizeof live / sizeof *live);
        if (compact && !(want_fft && fft == length)) {
            for (int b = 0; b < eq->band_count; ++b) {
                FilterStage *stage = &stages[b];
                changing |= stage->pending || stage->remaining;
                if (stage->pending || stage->remaining || !transparent(&stage->current))
                    live[count++] = stage;
            }
        }
        // Stable IIR blocks need neither crossfade bookkeeping nor a dry
        // delay. Keep the per-sample order and the same biquad state updates.
        if (compact && on && !eq->delayed && !changing && wet == length &&
            gain == eq->headroom_target) {
            float *samples = eq->channel_buffers[ch];
            for (int i=0; i<frames; ++i) {
                float y = samples[i];
                for (int b=0; b<count; ++b)
                    y = biquad_filter_sample(&live[b]->current,y);
                samples[i] = y*gain;
            }
            continue;
        }
        for (int start = 0; start < frames; start += MIX_BLOCK) {
            int n = frames-start < MIX_BLOCK ? frames-start : MIX_BLOCK;
            float *x = eq->channel_buffers[ch]+start, spectral[MIX_BLOCK];
            if (eq->delayed) {
                memcpy(spectral,x,n*sizeof(float));
                fft_equalizer_process_channel(eq,ch,spectral,n);
            }
            if (want_fft && fft == length && wet == length && !warmup &&
                gain == eq->headroom_target) {
                // Keep the latency-aligned dry ring ready for an IIR switch.
                int pos = (eq->delay_pos + start) & (eq->fft_size-1);
                int first = n < eq->fft_size-pos ? n : eq->fft_size-pos;
                float *ring = eq->dry_delay + ch*eq->fft_size;
                memcpy(ring+pos,x,first*sizeof(float));
                if (first < n) memcpy(ring,x+first,(n-first)*sizeof(float));
                for (int i=0;i<n;++i) x[i] = spectral[i]*gain;
                continue;
            }
            for (int i = 0; i < n; i++) {
                float dry = x[i];
                if (eq->delayed) {
                    int pos = (eq->delay_pos + start + i) & (eq->fft_size-1);
                    float *slot = &eq->dry_delay[ch*eq->fft_size + pos];
                    dry = *slot;
                    *slot = x[i];
                    if (warmup > 0) {
                        warmup--;
                        continue; // Discard priming, not real samples.
                    }
                }
                wet = advance_mix(wet,on,length);
                if (on) fft = advance_mix(fft,want_fft,length);
                float filtered = dry;
                if (wet && fft < length) {
                    if (compact) {
                        for (int b = 0; b < count; ++b)
                            filtered = filter_step(live[b],filtered,length);
                    } else {
                        for (int b = 0; b < eq->band_count; ++b)
                            filtered = filter_step(&stages[b],filtered,length);
                    }
                }
                if (fft) filtered += ((float)fft/length)*(spectral[i]-filtered);
                // Reduce gain faster than we restore it when curves change.
                float delta = eq->headroom_target-gain;
                float step = (delta < 0 ? 2.0f : 0.5f)/length;
                gain += fmaxf(-step, fminf(step,delta));
                x[i] = (dry + ((float)wet/length)*(filtered-dry))*gain;
            }
        }
    }
    eq->eq_wet = wet;
    eq->fft_mix = (wet || warmup || want_fft) ? fft : 0;
    eq->fft_warmup = warmup;
    eq->eq_headroom_current = gain;
}

static int write_pcm(BiquadEqualizer *eq, void *output, int frames_count, int channel_count,
                     int encoding, float *vis_out, int max_vis_count, int *actual_vis_count) {
    int active_channels = channel_count;
    // 10.5. Apply short 20ms fade-in ramp after create/reset to eliminate startup/sample-rate switch pops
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
        int i = 0;
#if MM_DSP_NEON
        if (channel_count == 2) {
            for (; i+4<=frames_count; i+=4) {
                float32x4x2_t pair = {{vld1q_f32(eq->channel_buffers[0]+i),
                                       vld1q_f32(eq->channel_buffers[1]+i)}};
                vst2q_f32(out_float+2*i,pair);
            }
        }
#endif
        for (; i < frames_count; i++) {
            for (int ch = 0; ch < active_channels; ch++) {
                out_float[i * channel_count + ch] = eq->channel_buffers[ch][i];
            }
        }
    } else {
        // 16-bit PCM with saturation clipping
        int16_t* out_16 = (int16_t*) output;
        for (int i = 0; i < frames_count; i++) {
            for (int ch = 0; ch < active_channels; ch++) {
                float v = eq->channel_buffers[ch][i] * 32768.0f;
                if (v > 32767.0f) v = 32767.0f;
                else if (v < -32768.0f) v = -32768.0f;
                out_16[i * channel_count + ch] = (int16_t) lrintf(v);
            }
        }
    }
    return frames_count;
}

// Exact n-step smoothing coefficient for a constant target, n=1..4.
static inline float stack_response(float rate, int n) {
    float r=1.f-rate;
    return 1.f-(n==4 ? (r*r)*(r*r) : n==3 ? r*r*r : n==2 ? r*r : r);
}

static inline float stack_power(const float *x, int n) {
#if MM_DSP_NEON
    if (n==4) {
        float32x4_t v=vld1q_f32(x);
        return .25f*vaddvq_f32(vmulq_f32(v,v));
    }
#endif
    float power=0.f;
    for (int i=0;i<n;i++) power+=x[i]*x[i];
    return power/n;
}

static inline void stack_ramp(float *x, int n, float start, float end) {
#if MM_DSP_NEON
    if (n==4) {
        const float32x4_t phase={.25f,.5f,.75f,1.f};
        float32x4_t gain=vmlaq_n_f32(vdupq_n_f32(1.f+start),phase,end-start);
        vst1q_f32(x,vmulq_f32(vld1q_f32(x),gain));
        return;
    }
#endif
    float delta=(end-start)/n;
    for(int i=0;i<n;i++) x[i]*=1.f+start+delta*(i+1);
}

// Specialize the steady stereo groups so rate coefficients are loop
// invariant. The same code handles mono, partial groups and transitions.
static inline __attribute__((always_inline)) void stack_group(
        BiquadEqualizer *eq, const float reference[2][PCM_BLOCK/16],
        int i, int n, int frames_count, int linked, float wet) {
    float fast = fminf(1.f,1.f/(.00055f*eq->sample_rate));
    float full=fminf(1.f,1.f/(.00028f*eq->sample_rate));
    float slow=fminf(1.f,1.f/(.025f*eq->sample_rate));
    float sustained=fminf(1.f,1.f/(.055f*eq->sample_rate));
    float recover=fminf(1.f,1.f/(.45f*eq->sample_rate));
    float meter=fminf(1.f,1.f/(.00165f*eq->sample_rate));
    float attack=fast+(full-fast)*wet;
    float smooth=stack_response(fminf(1.f,8.f*attack),n);
    float follow=stack_response(attack,n);
    float track=stack_response(slow+(sustained-slow)*wet,n);
    float floor_power=.33f+(.56f-.33f)*wet;
    float combined=0.f, energy[2], desired[2];
    for (int ch=0;ch<linked;ch++) {
        float *x=eq->channel_buffers[ch]+i;
        struct StackLevel *p=&eq->level[ch];
        float ref=reference[ch][i/16];
        p->reference+=track*(ref-p->reference);
        energy[ch]=stack_power(x,n);
        p->power+=follow*(energy[ch]-p->power);
        // Preview only samples already in this block. Never advance
        // the persistent envelope past the current group.
        float power=p->power;
        if (wet>0.f) {
            float next=energy[ch];
            if (i+8<=frames_count) {
                next=stack_power(x+4,4);
            } else if (n>=2) {
                // At a block edge estimate the next group's centre
                // from the local slope. Bound extrapolation on noise.
                float end=x[n-1];
                float centre=end+(end-x[0])*(.5f*(n+1)/(n-1));
                next=fmaxf(next,fminf(8.f*next,centre*centre));
            }
            power+=wet*follow*(next-power);
        }
        float trim=fmaxf(floor_power,1.f/(1.f+(14.f+wet)*p->reference));
        desired[ch]=trim*p->reference;
        int tail=ref<1e-10f;
        float target=tail ? 1.f : sqrtf((desired[ch]+1e-7f)/(power+1e-7f));
        p->gain+=(tail ? track : smooth)*(fminf(3.f,fmaxf(.12f,target))-1.f-p->gain);
        combined+=p->gain;
    }
    // The wet path loses more energy on dense material. Measure both
    // channels over a longer interval than the peak guard. Keep the
    // original makeup for quiet passages, and never boost the loops.
    if (wet>0.f) {
        float ref_peak=fmaxf(eq->level[0].reference,eq->level[linked-1].reference);
        float room=fminf(1.f,fmaxf(0.f,(.115f-ref_peak)*22.f));
        float mean=.5f*(eq->level[0].reference+eq->level[linked-1].reference);
        eq->stack_program+=stack_response(recover,n)*(mean-eq->stack_program);
        float dense=fminf(1.f,fmaxf(0.f,(eq->stack_program-.014f)*55.f));
        // Taper the extra return before the linked limiter has to act.
        float extra=fminf(1.f,fmaxf(0.f,(.11f-eq->stack_program)*40.f));
        float lift=(.30f*room+.275f*dense*extra)*fminf(1.f,ref_peak*1000.f);
        eq->stack_lift+=stack_response(lift<eq->stack_lift ? sustained : recover,n)*
                        (lift-eq->stack_lift);
    } else {
        eq->stack_lift=eq->stack_program=0.f;
    }
    float boost=eq->balance_amount*wet*eq->stack_lift;
    // Full-wet levelling otherwise trims the side signal when mid energy
    // recovers. Follow the bounded lift smoothly, outside all feedback paths.
    Virtualizer3D *v = eq->virtualizer;
    if (v && linked==2 && (v->enabled || v->makeup>0.f)) {
        float room = fminf(1.f, fmaxf(0.f, (.26f-eq->level[0].reference-eq->level[1].reference)*20.f));
        float target = v->enabled ? .48f*v->lift*room : 0.f;
        v->makeup += track*(target-v->makeup);
        if (v->makeup<1.e-7f) v->makeup=0.f;
        boost += (1.f+boost)*wet*eq->balance_amount*v->makeup;
    }
    float meter_rate=stack_response(meter,n);
    float recovered=fminf(1.f,fmaxf(0.f,(eq->stack_lift-.3f)*5.f));
    float correction=wet*(.45f+.22f*recovered);
    for (int ch=0;ch<linked;ch++) {
        struct StackLevel *p=&eq->level[ch];
        float own=p->gain, diff=combined/linked-own;
        float share=.3f+wet*(diff<0.f ? .16f : -.3f);
        float gain=eq->balance_amount*(own+share*diff);
        // Meter the uncorrected mix, outside the delay feedback loops.
        // A bounded second correction reduces short dips at full wet.
        float level=energy[ch]*(1.f+gain)*(1.f+gain);
        p->avg+=meter_rate*(level-p->avg);
        if (wet>0.f && reference[ch][i/16]>=1e-10f) {
            // Match the primary trim: a fixed floor would attenuate
            // quiet passages again even when there is headroom.
            float aim=desired[ch];
            float error=(aim-p->avg)/(aim+p->avg+1e-6f);
            gain+=(1.f+gain)*correction*fminf(.3f,fmaxf(-.3f,error));
        }
        gain+=(1.f+gain)*boost;
        stack_ramp(eq->channel_buffers[ch]+i,n,p->last,gain);
        p->last=gain;
    }
}

static int process_block(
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
    int active_channels = channel_count;
    // A settled stereo gain can share the input pass without changing
    // the gain ramp or the order of any enabled effect.
    const int settled=channel_count==2 &&
        eq->preamp_current_gain==eq->preamp_target_gain &&
        eq->replay_gain_current==eq->replay_gain_target &&
        (eq->preamp_enabled || eq->replay_gain_enabled ||
         fabsf(eq->preamp_current_gain-1.f)>1e-5f ||
         fabsf(eq->replay_gain_current-1.f)>1e-5f);
    const float input_gain=settled ? eq->preamp_current_gain*eq->replay_gain_current : 1.f;
    // 1. De-interleave & Convert to Float [-1.0, 1.0]
    if (encoding == 1) {
        // Float PCM
        const float* in_float = (const float*) input;
        int i = 0;
#if MM_DSP_NEON
        if (channel_count == 2) {
            for (; i+4<=frames_count; i+=4) {
                float32x4x2_t pair = vld2q_f32(in_float+2*i);
                for (int ch=0;ch<2;ch++) {
                    vst1q_f32(eq->channel_buffers[ch]+i,vmulq_n_f32(finite4(pair.val[ch]),input_gain));
                }
            }
        }
#endif
        for (; i < frames_count; i++) {
            for (int ch = 0; ch < active_channels; ch++) {
                const float sample = in_float[i * channel_count + ch];
                eq->channel_buffers[ch][i] = isfinite(sample) ? sample*input_gain : 0.0f;
            }
        }
    } else {
        // 16-bit PCM
        const int16_t* in_16 = (const int16_t*) input;
        const float inv_scale = 1.0f / 32768.0f;
        int i = 0;
#if MM_DSP_NEON
        if (channel_count == 2) {
            for (; i+4<=frames_count; i+=4) {
                int16x4x2_t pair = vld2_s16(in_16+2*i);
                for (int ch=0;ch<2;ch++)
                    vst1q_f32(eq->channel_buffers[ch]+i,
                        vmulq_n_f32(vcvtq_f32_s32(vmovl_s16(pair.val[ch])),inv_scale*input_gain));
            }
        }
#endif
        for (; i < frames_count; i++) {
            for (int ch = 0; ch < active_channels; ch++) {
                eq->channel_buffers[ch][i] = ((float) in_16[i * channel_count + ch]) * inv_scale * input_gain;
            }
        }
    }

    // 1.5. Apply Preamp & ReplayGain (smoothed gain to prevent zipper noise)
    // Capture gain before smoothing, which may settle within this buffer.
    const int gain_active = eq->replay_gain_enabled || eq->preamp_enabled ||
        eq->replay_gain_current > 1.0f || eq->preamp_current_gain > 1.0f;
    if (!settled && (eq->preamp_enabled || fabsf(eq->preamp_current_gain - 1.0f) > 1e-5f ||
        eq->replay_gain_enabled || fabsf(eq->replay_gain_current - 1.0f) > 1e-5f)) {
        const float target_preamp = eq->preamp_target_gain;
        const float target_rg = eq->replay_gain_target;
        float g_preamp = eq->preamp_current_gain;
        float g_rg = eq->replay_gain_current;
        // Once both ramps settle the gain is constant. Avoid two serial
        // recurrences per frame and let each channel run contiguously.
        if (g_preamp==target_preamp && g_rg==target_rg) {
            float gain=g_preamp*g_rg;
            if (gain!=1.f) for (int ch=0;ch<active_channels;ch++) {
                float *x=eq->channel_buffers[ch];
                int i=0;
#if MM_DSP_NEON
                for (;i+4<=frames_count;i+=4)
                    vst1q_f32(x+i,vmulq_n_f32(vld1q_f32(x+i),gain));
#endif
                for (;i<frames_count;i++) x[i]*=gain;
            }
        } else for (int i = 0; i < frames_count; i++) {
            g_preamp += (target_preamp - g_preamp) * 0.005f;
            g_rg += (target_rg - g_rg) * 0.005f;
            float combined = g_preamp * g_rg;
            for (int ch = 0; ch < active_channels; ch++) {
                eq->channel_buffers[ch][i] *= combined;
            }
        }
        // Float smoothing can stall one rounding step above the bypass threshold.
        if (fabsf(g_preamp - target_preamp) < 2e-5f) g_preamp = target_preamp;
        if (fabsf(g_rg - target_rg) < 2e-5f) g_rg = target_rg;
        eq->preamp_current_gain = g_preamp;
        eq->replay_gain_current = g_rg;
    }

    eq->transitions_pending = 0;
    float budget = loop_budget(eq,echo_active);
    mix_effect(eq, POLY, eq->polyphony ? &eq->polyphony->enabled : NULL, active_channels, frames_count, budget);
    if (eq_active && eq->eq_type == EQ_TYPE_FFT) eq->delayed = 1;
    mix_eq(eq, eq_active, active_channels, frames_count);
    if (eq->delayed) {
        int skip = eq->fft_size - eq->delay_fill;
        if (skip > frames_count) skip = frames_count;
        eq->delay_pos = (eq->delay_pos + frames_count) % eq->fft_size;
        eq->delay_fill += skip;
        frames_count -= skip;
        if (!frames_count) return 0;
        if (skip) {
            for (int ch = 0; ch < active_channels; ch++)
                memmove(eq->channel_buffers[ch],eq->channel_buffers[ch]+skip,frames_count*sizeof(float));
        }
    }
    // Measure after EQ, so intentional gain changes and FFT
    // latency are already reflected in the reference. Keep tails audible.
    float reference[2][PCM_BLOCK/16];
    int pair = eq->safe_effects && eq->chorus && eq->chorus->enabled &&
               eq->flanger && eq->flanger->enabled;
    float amount = 0.f, hot = 0.f;
    if (pair) {
        float c=eq->chorus->mix, f=eq->flanger->mix;
        float width = active_channels>=2 && eq->virtualizer && eq->virtualizer->enabled ?
                      eq->virtualizer->strength : 0.f;
        hot = fmaxf(0.f, 2.f*fminf(c,f)-1.f);
        amount = fminf(1.f, 4.f*fminf(c,f))*fmaxf(sqrtf(width),hot);
    }
    int linked = active_channels<2 ? 1 : 2;
    if (amount>0.f || eq->balance_amount>0.f) {
        if (eq->balance_amount == 0.f) {
            memset(eq->level,0,sizeof(eq->level));
            eq->stack_lift=eq->stack_program=0.f;
        }
        for (int ch=0;ch<linked;ch++) {
            const float *x=eq->channel_buffers[ch];
            for (int i=0;i<frames_count;i+=16) {
                float sum=0;
                int n=frames_count-i<16 ? frames_count-i : 16;
#if MM_DSP_NEON
                if (n==16) {
                    float32x4_t power=vdupq_n_f32(0.f);
                    for (int j=0;j<16;j+=4) {
                        float32x4_t v=vld1q_f32(x+i+j);
                        power=vmlaq_f32(power,v,v);
                    }
                    reference[ch][i/16]=vaddvq_f32(power)*.0625f;
                    continue;
                }
#endif
                for (int j=0;j<n;j++) sum+=x[i+j]*x[i+j];
                reference[ch][i/16]=sum/n;
            }
        }
    }
    mix_effect(eq, DELAY, eq->delay ? &eq->delay->enabled : NULL, active_channels, frames_count, budget);
    mix_effect(eq, CHORUS, eq->chorus ? &eq->chorus->enabled : NULL, active_channels, frames_count, budget);
    mix_effect(eq, FLANGER, eq->flanger ? &eq->flanger->enabled : NULL, active_channels, frames_count, budget);
    mix_echo(eq, echo_active, active_channels, frames_count, budget);
    mix_effect(eq, REVERB, eq->reverb ? &eq->reverb->enabled : NULL, active_channels, frames_count, budget);
    mix_effect(eq, BASS, eq->bass_boost ? &eq->bass_boost->enabled : NULL, active_channels, frames_count, budget);
    if (active_channels >= 2)
        mix_effect(eq, SPATIAL, eq->virtualizer ? &eq->virtualizer->enabled : NULL, active_channels, frames_count, budget);

    if (active_channels >= 2 && eq->virtualizer && (eq->virtualizer->enabled || eq->virtualizer->lift>0.f))
        virtualizer_protect(eq->virtualizer, eq->channel_buffers[0], eq->channel_buffers[1], frames_count);

    // Smooth the summed output, never the individual send coefficients.
    // Share part of each correction across channels to limit image drift.
    if (amount>0.f || eq->balance_amount>0.f) {
        int i=0;
        if (linked==2 && eq->balance_amount==amount && eq->stack_wet==hot) {
            if (hot==0.f) {
                for (;i+4<=frames_count;i+=4)
                    stack_group(eq,reference,i,4,frames_count,2,0.f);
            } else {
                for (;i+4<=frames_count;i+=4)
                    stack_group(eq,reference,i,4,frames_count,2,hot);
            }
        }
        for (;i<frames_count;i+=4) {
            int n=frames_count-i<4 ? frames_count-i : 4;
            float step=(float)n/eq->ramp_length;
            eq->balance_amount=slew_mix(eq->balance_amount,amount,step);
            eq->stack_wet=slew_mix(eq->stack_wet,hot,step);
            stack_group(eq,reference,i,n,frames_count,linked,eq->stack_wet);
        }
    }
    if (eq->force_limit || eq->ceiling < .85 || eq->transitions_pending || gain_active || eq->lookahead_fill || eq->limiter_envelope > 1.0)
        frames_count = limit_pcm(eq,active_channels,frames_count);
    return write_pcm(eq,output,frames_count,channel_count,encoding,vis_out,max_vis_count,actual_vis_count);
}

int biquad_equalizer_process_pcm(BiquadEqualizer *eq, const void *input, void *output,
        int frames, int channels, int encoding, int active, int echo,
        float *vis, int max_vis, int *vis_count) {
    if (vis_count) *vis_count = 0;
    if (!eq || !input || !output || frames <= 0 || channels <= 0 || channels > eq->channel_count)
        return 0;
    size_t stride = (size_t)channels * (encoding == 1 ? sizeof(float) : sizeof(int16_t));
    int written = 0, visible = 0;
    for (int pos = 0; pos < frames;) {
        int n = frames-pos < eq->buffer_capacity ? frames-pos : eq->buffer_capacity;
        int count = 0;
        written += process_block(eq, (const char *)input+pos*stride, (char *)output+written*stride,
            n, channels, encoding, active, echo, vis ? vis+visible : NULL, max_vis-visible, &count);
        visible += count;
        pos += n;
    }
    if (vis_count) *vis_count = visible;
    return written;
}

int biquad_equalizer_drain_stream(BiquadEqualizer *eq, void *output, int channels,
                                  int encoding, int active, int echo, int gapless) {
    if (!eq || !output || channels <= 0 || channels > eq->channel_count) return 0;
    size_t stride = (size_t)channels * (encoding == 1 ? sizeof(float) : sizeof(int16_t));
    int n = 0;
    if (eq->delayed) {
        memset(output,0,stride*eq->fft_size);
        n = biquad_equalizer_process_pcm(eq,output,output,eq->fft_size,channels,encoding,
                                         active,echo,NULL,0,NULL);
        eq->delay_pos = eq->delay_fill = eq->delayed = eq->fft_warmup = 0;
        eq->fft_mix = 0;
    }
    if (eq->lookahead_fill) {
        // Flush the detector with silence without running upstream effects twice.
        for (int ch=0; ch<channels; ch++)
            memset(eq->channel_buffers[ch],0,eq->lookahead*sizeof(float));
        int tail = limit_pcm(eq,channels,eq->lookahead);
        n += write_pcm(eq,(char *)output+n*stride,tail,channels,encoding,NULL,0,NULL);
        clear_peak_delay(eq);
    }
    // Only taper an active time-effect tail on EOS. Keep frame count and
    // dry gapless playback intact. The next stream already fades in.
    if (!gapless && n > 1 && (eq->wet[DELAY] || eq->wet[ECHO] || eq->wet[REVERB] ||
                  eq->wet[CHORUS] || eq->wet[FLANGER] || eq->wet[POLY])) {
        int fade = (int)(.005f * eq->sample_rate);
        if (fade > n) fade = n;
        for (int i = 0; i < fade; ++i) {
            float gain = fade > 1 ? (float)i / (fade-1) : 0.f;
            for (int ch = 0; ch < channels; ++ch) {
                int k = (n-1-i)*channels + ch;
                if (encoding == 1) ((float *)output)[k] *= gain;
                else ((int16_t *)output)[k] = (int16_t)lrintf(((int16_t *)output)[k]*gain);
            }
        }
    }
    return n;
}

int biquad_equalizer_drain(BiquadEqualizer *eq, void *output, int channels,
                           int encoding, int active, int echo) {
    return biquad_equalizer_drain_stream(eq,output,channels,encoding,active,echo,0);
}
