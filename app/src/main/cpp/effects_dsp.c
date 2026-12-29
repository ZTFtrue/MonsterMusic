#include "effects_dsp.h"
#include "dsp_vectors.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

// =========================================================================
// Helpers
// =========================================================================



typedef struct { int first, second; float fraction; } TapPosition;

// All callers subtract a bounded delay from the current ring position.
// A negative fractional index can round up to exactly size on wrap.
static inline TapPosition tap_position(int size, float index) {
    if (index < 0.f) index += (float)size;
    if (!(index >= 0.f && index < (float)size)) index = 0.f;
    int first = (int)index;
    return (TapPosition){first, first+1 == size ? 0 : first+1, index-first};
}

static inline float read_tap(const float *buffer, TapPosition p) {
    return undenormalise(buffer[p.first]*(1.f-p.fraction) + buffer[p.second]*p.fraction);
}

// =========================================================================
// 0. Bass Boost Implementation
// =========================================================================

BassBoostEffect* bass_boost_create(float sample_rate) {
    BassBoostEffect* bb = (BassBoostEffect*)calloc(1, sizeof(BassBoostEffect));
    if (!bb) return NULL;

    bb->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    bass_boost_set_params(bb, 0, 0.0f, bb->sample_rate);
    return bb;
}

void bass_boost_destroy(BassBoostEffect* bb) {
    if (!bb) return;
    free(bb);
}

void bass_boost_reset(BassBoostEffect* bb) {
    if (!bb) return;
    bb->primed = bb->ramp = 0;
    bb->x1_l = bb->x2_l = bb->y1_l = bb->y2_l = 0.0f;
    bb->x1_r = bb->x2_r = bb->y1_r = bb->y2_r = 0.0f;
}

void bass_boost_set_params(BassBoostEffect* bb, int enabled, float strength, float sample_rate) {
    if (!bb) return;
    if (sample_rate > 0.0f) {
        bb->sample_rate = sample_rate;
    }
    bb->enabled = enabled;
    if (strength < 0.0f) strength = 0.0f;
    if (strength > 1.0f) strength = 1.0f;
    if (bb->primed && bb->strength != strength)
        bb->ramp = (int)(.025f*bb->sample_rate);
    bb->strength = strength;
    bb->gain_db = strength * 15.0f;

    if (bb->sample_rate <= 0.0f) bb->sample_rate = 44100.0f;

    float f0 = 90.0f;
    if (f0 >= bb->sample_rate * 0.49f) {
        f0 = bb->sample_rate * 0.49f;
    }

    float A = powf(10.0f, bb->gain_db / 40.0f);
    float omega = 2.0f * (float)M_PI * f0 / bb->sample_rate;
    float sn = sinf(omega);
    float cs = cosf(omega);
    float Q = 0.7071f;
    float alpha = sn / (2.0f * Q);
    float beta = 2.0f * sqrtf(A) * alpha;

    float a0 = (A + 1.0f) + (A - 1.0f) * cs + beta;
    if (fabsf(a0) < 1e-9f) {
        bb->b0 = 1.0f;
        bb->b1 = bb->b2 = bb->a1 = bb->a2 = 0.0f;
        return;
    }

    bb->b0 = (A * ((A + 1.0f) - (A - 1.0f) * cs + beta)) / a0;
    bb->b1 = (2.0f * A * ((A - 1.0f) - (A + 1.0f) * cs)) / a0;
    bb->b2 = (A * ((A + 1.0f) - (A - 1.0f) * cs - beta)) / a0;
    bb->a1 = (-2.0f * ((A - 1.0f) + (A + 1.0f) * cs)) / a0;
    bb->a2 = ((A + 1.0f) + (A - 1.0f) * cs - beta) / a0;
}

void bass_boost_process(BassBoostEffect* bb, float* left, float* right, int count) {
    if (!bb || !bb->enabled || !left || !right || count <= 0) return;
    const float target[5] = {bb->b0,bb->b1,bb->b2,bb->a1,bb->a2};
    if (!bb->primed) {
        memcpy(bb->coeff,target,sizeof(target));
        bb->primed = 1;
    }

    float x1_l = bb->x1_l, x2_l = bb->x2_l, y1_l = bb->y1_l, y2_l = bb->y2_l;
    float x1_r = bb->x1_r, x2_r = bb->x2_r, y1_r = bb->y1_r, y2_r = bb->y2_r;

    for (int i = 0; i < count; i++) {
        // Keep input and filter history live at zero strength. Interpolate
        // normalized coefficients of the same stable low-shelf section.
        if (bb->ramp > 0) {
            float t = 1.f/bb->ramp--;
            for (int j=0;j<5;j++) bb->coeff[j] += (target[j]-bb->coeff[j])*t;
        }
        float b0=bb->coeff[0], b1=bb->coeff[1], b2=bb->coeff[2];
        float a1=bb->coeff[3], a2=bb->coeff[4];
        float xl = left[i];
        // Mono uses the same storage for both channels. Read before writing.
        float xr = right[i];
        float yl = b0 * xl + b1 * x1_l + b2 * x2_l - a1 * y1_l - a2 * y2_l;
        x2_l = x1_l;
        x1_l = xl;
        y2_l = y1_l;
        y1_l = undenormalise(yl);
        left[i] = y1_l;

        // Right channel
        float yr = b0 * xr + b1 * x1_r + b2 * x2_r - a1 * y1_r - a2 * y2_r;
        x2_r = x1_r;
        x1_r = xr;
        y2_r = y1_r;
        y1_r = undenormalise(yr);
        right[i] = y1_r;
    }

    bb->x1_l = x1_l;
    bb->x2_l = x2_l;
    bb->y1_l = y1_l;
    bb->y2_l = y2_l;

    bb->x1_r = x1_r;
    bb->x2_r = x2_r;
    bb->y1_r = y1_r;
    bb->y2_r = y2_r;
}

// =========================================================================
// 1. 3D Virtual Surround Implementation
// =========================================================================

Virtualizer3D* virtualizer_create(float sample_rate) {
    Virtualizer3D* v = (Virtualizer3D*)calloc(1, sizeof(Virtualizer3D));
    if (!v) return NULL;

    v->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    v->cross_buf_size = (int)ceil(.0003 * v->sample_rate) + 2;
    v->cross_buf_mid = (float*)calloc(v->cross_buf_size, sizeof(float));
    v->cross_buf_side = (float*)calloc(v->cross_buf_size, sizeof(float));

    virtualizer_set_params(v, 0, 0.0f, v->sample_rate);
    return v;
}

void virtualizer_destroy(Virtualizer3D* v) {
    if (!v) return;
    if (v->cross_buf_mid) free(v->cross_buf_mid);
    if (v->cross_buf_side) free(v->cross_buf_side);
    free(v);
}

void virtualizer_reset(Virtualizer3D* v) {
    if (!v) return;
    v->current_strength = 0.f;
    v->side_lp = 0.0f;
    v->mid_sum = v->side_sum = v->mid_power = v->side_power = 0.f;
    v->lift = v->increment = v->makeup = 0.f;
    v->remaining = v->window;
    v->cross_mid = 0.0f;
    v->cross_side = 0.0f;
    v->cross_head = 0;
    if (v->cross_buf_mid) memset(v->cross_buf_mid, 0, v->cross_buf_size * sizeof(float));
    if (v->cross_buf_side) memset(v->cross_buf_side, 0, v->cross_buf_size * sizeof(float));
}

void virtualizer_set_params(Virtualizer3D* v, int enabled, float strength, float sample_rate) {
    if (!v) return;
    if (isfinite(sample_rate) && sample_rate > 0.0f) v->sample_rate = sample_rate;

    v->window = (int)fmaxf(1.f,.01f*v->sample_rate);
    if (!isfinite(strength)) strength = v->strength;
    v->enabled = enabled;
    if (strength < 0.0f) strength = 0.0f;
    if (strength > 1.0f) strength = 1.0f;
    v->strength = strength;

    // Headroom factor to prevent harsh clipping when expanding soundstage
    v->headroom = 1.0f / (1.0f + strength * 0.45f);

    // 120 Hz cutoff for bass anchor (mono anchor preserves low-end impact)
    float bass_fc = 120.0f;
    v->bass_alpha = expf(-2.0f * (float)M_PI * bass_fc / v->sample_rate);

    // 0.3 ms delay for interaural time difference (approx 13 samples @ 44.1kHz)
    v->cross_delay_samples = (int)(0.0003f * v->sample_rate);
    if (v->cross_delay_samples < 1) v->cross_delay_samples = 1;
    if (v->cross_delay_samples >= v->cross_buf_size) v->cross_delay_samples = v->cross_buf_size - 1;
    if (v->cross_head >= v->cross_delay_samples) v->cross_head = 0;

    // 2500 Hz cutoff for head-shadowing lowpass filter
    float cross_fc = 2500.0f;
    v->cross_alpha = expf(-2.0f * (float)M_PI * cross_fc / v->sample_rate);
}

// For a stereo pair, L*R = mid^2 - side^2. Measure the expanded signal
// before correction, so the gain cannot chase its own output.
static void spatial_window(Virtualizer3D *v) {
    v->mid_power += .1f*(v->mid_sum - v->mid_power);
    v->side_power += .1f*(v->side_sum - v->side_power);
    v->mid_sum = v->side_sum = 0.f;
    float m = v->mid_power, s = v->side_power;
    float target = 0.f;
    if (s > m && m > 1.e-10f) {
        // Do not amplify near-null mid content or manufacture a centre
        // from a deliberately inverted pair.
        target = fminf(1.25f, sqrtf(s/m)-1.f) * fminf(1.f, 16.f*m/s);
    }
    // Gain acts on L+R, twice the mid amplitude.
    // Reserve peak headroom on dense passages. Estimate stereo power
    // before correction, (mid_sum + side_sum) / (4 * window).
    float power = (m+s) / (4.f*v->window);
    float room = fminf(1.f, .032f/fmaxf(power,1.e-9f));
    target *= .5f*v->current_strength*room;
    v->remaining = v->window;
    v->increment = (target-v->lift) * (target > v->lift ? .2f : .06f) / v->window;
}

#if MM_DSP_NEON
// Parallel prefix of four one-pole steps: y[i] = a*y[i-1] + b*x[i].
static inline float32x4_t spatial_filter(float32x4_t x, float a, float *state) {
    float32x4_t z = vdupq_n_f32(0);
    float32x4_t y = vmulq_n_f32(x,1.f-a);
    // Seed lane zero before both shifts, so lane three includes a^4*state.
    y = vmlaq_n_f32(y,vsetq_lane_f32(*state,z,0),a);
    y = vmlaq_n_f32(y,vextq_f32(z,y,3),a);
    y = vmlaq_n_f32(y,vextq_f32(z,y,2),a*a);
    *state = vgetq_lane_f32(y,3);
    return y;
}
#endif

void virtualizer_process(Virtualizer3D* v, float* left, float* right, int count) {
    if (!v || !v->enabled || !left || !right || left == right || count <= 0) return;
    float amount = v->current_strength;
    const float slew = 1.f / (.025f*v->sample_rate);
    float side_lp = v->side_lp, cm = v->cross_mid, cs = v->cross_side;
    int head = v->cross_head;
    float headroom = v->headroom;
    for (int pos=0;pos<count;pos++) {
#if MM_DSP_NEON
        if (amount == v->strength && pos+4<=count && head+4<=v->cross_delay_samples) {
            float32x4_t l=finite4(vld1q_f32(left+pos)), r=finite4(vld1q_f32(right+pos));
            float32x4_t mid=vmulq_n_f32(vaddq_f32(l,r),.5f);
            float32x4_t side=vmulq_n_f32(vsubq_f32(l,r),.5f);
            float32x4_t bass=spatial_filter(side,v->bass_alpha,&side_lp);
            float32x4_t m=spatial_filter(vld1q_f32(v->cross_buf_mid+head),v->cross_alpha,&cm);
            float32x4_t s=spatial_filter(vld1q_f32(v->cross_buf_side+head),v->cross_alpha,&cs);
            vst1q_f32(v->cross_buf_mid+head,mid);
            vst1q_f32(v->cross_buf_side+head,side);
            float32x4_t centre=vmlaq_n_f32(mid,m,.32f*amount);
            float32x4_t width=vmlsq_n_f32(vmlsq_n_f32(vmulq_n_f32(side,1.f+1.5f*amount),
                                                        bass,2.5f*amount),s,.32f*amount);
            vst1q_f32(left+pos,vmulq_n_f32(vaddq_f32(centre,width),headroom));
            vst1q_f32(right+pos,vmulq_n_f32(vsubq_f32(centre,width),headroom));
            head+=4;
            if (head==v->cross_delay_samples) head=0;
            pos+=3;
            continue;
        }
#endif
        if (amount != v->strength) {
            amount += fminf(slew,fmaxf(-slew,v->strength-amount));
            headroom = 1.f/(1.f+.45f*amount);
        }
        float l = left[pos], r = right[pos];
        if (!isfinite(l)) l = 0.f;
        if (!isfinite(r)) r = 0.f;
        float mid = .5f*(l+r), side = .5f*(l-r);
        // The common bass cancels from the difference. One lowpass
        // replaces the two channel filters without changing the side gain.
        side_lp += (1.f-v->bass_alpha)*(side-side_lp);
        cm += (1.f-v->cross_alpha)*(v->cross_buf_mid[head]-cm);
        cs += (1.f-v->cross_alpha)*(v->cross_buf_side[head]-cs);
        v->cross_buf_mid[head] = mid;
        v->cross_buf_side[head] = side;
        if (++head >= v->cross_delay_samples) head = 0;
        float centre = mid + amount*(.32f*cm);
        float width = side + amount*(1.5f*side - 2.5f*side_lp - .32f*cs);
        left[pos] = (centre+width)*headroom;
        right[pos] = (centre-width)*headroom;
    }
    v->current_strength = amount;
    v->side_lp = undenormalise(side_lp);
    v->cross_mid = undenormalise(cm);
    v->cross_side = undenormalise(cs);
    v->cross_head = head;
}

// Add only the common component, ahead of stack levelling and the linked
// limiter. The existing channel difference is unchanged at this stage.
void virtualizer_protect(Virtualizer3D *v, float *left, float *right, int count) {
    if (!v || left == right || !left || !right || count <= 0) return;
    if (!v->enabled || v->strength == 0.f) {
        // Finish releasing the centre even when the last wet block ends.
        float step = .75f/v->window;
        for (int i=0; i<count && v->lift>0.f; ++i) {
            v->lift=fmaxf(0.f,v->lift-step);
            float add=(left[i]+right[i])*v->lift;
            left[i]+=add;
            right[i]+=add;
        }
        v->increment=0.f;
        v->mid_sum=v->side_sum=v->mid_power=v->side_power=0.f;
        v->remaining=v->window;
        return;
    }
    int pos = 0;
    while (pos < count) {
        if (!v->remaining) spatial_window(v);
        int n = count-pos < v->remaining ? count-pos : v->remaining;
        v->remaining -= n;
        int end = pos+n;
        float m2 = v->mid_sum, s2 = v->side_sum;
        float gain = v->lift;
        const float step = v->increment;
#if MM_DSP_NEON
        if (pos+4 <= end) {
            const float offsets[4] = {1.f,2.f,3.f,4.f};
            float32x4_t g = vmlaq_n_f32(vdupq_n_f32(gain),vld1q_f32(offsets),step);
            float32x4_t m = vdupq_n_f32(0), s = m;
            for (;pos+4<=end;pos+=4) {
                float32x4_t l=vld1q_f32(left+pos), r=vld1q_f32(right+pos);
                float32x4_t mid=vaddq_f32(l,r), side=vsubq_f32(l,r);
                m=vmlaq_f32(m,mid,mid);
                s=vmlaq_f32(s,side,side);
                float32x4_t add=vmulq_f32(mid,g);
                vst1q_f32(left+pos,vaddq_f32(l,add));
                vst1q_f32(right+pos,vaddq_f32(r,add));
                g=vaddq_f32(g,vdupq_n_f32(4.f*step));
            }
            m2+=vaddvq_f32(m);
            s2+=vaddvq_f32(s);
            gain=vgetq_lane_f32(g,3)-4.f*step;
        }
#endif
        for (;pos<end;pos++) {
            float mid=left[pos]+right[pos], side=left[pos]-right[pos];
            m2+=mid*mid;
            s2+=side*side;
            gain+=step;
            left[pos]+=mid*gain;
            right[pos]+=mid*gain;
        }
        v->lift=gain;
        v->mid_sum=m2;
        v->side_sum=s2;
    }
}

// =========================================================================
// 2. Freeverb Algorithmic Reverb Implementation
// =========================================================================

static const int comb_lengths_44k[FREEVERB_NUM_COMBS] = {
    1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617
};

static const int allpass_lengths_44k[FREEVERB_NUM_ALLPASSES] = {
    556, 441, 341, 225
};

static const int stereo_spread = 23;

ReverbEffect* reverb_create(float sample_rate) {
    ReverbEffect* rev = (ReverbEffect*)calloc(1, sizeof(ReverbEffect));
    if (!rev) return NULL;

    rev->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    float sr_scale = rev->sample_rate / 44100.0f;

    for (int i = 0; i < FREEVERB_NUM_COMBS; i++) {
        int len_l = (int)(comb_lengths_44k[i] * sr_scale);
        int len_r = (int)((comb_lengths_44k[i] + stereo_spread) * sr_scale);
        if (len_l < 10) len_l = 10;
        if (len_r < 10) len_r = 10;

        rev->combs_l[i].buffer = (float*)calloc(len_l, sizeof(float));
        rev->combs_l[i].size = len_l;
        rev->combs_r[i].buffer = (float*)calloc(len_r, sizeof(float));
        rev->combs_r[i].size = len_r;
    }

    for (int i = 0; i < FREEVERB_NUM_ALLPASSES; i++) {
        int len_l = (int)(allpass_lengths_44k[i] * sr_scale);
        int len_r = (int)((allpass_lengths_44k[i] + stereo_spread) * sr_scale);
        if (len_l < 5) len_l = 5;
        if (len_r < 5) len_r = 5;

        rev->allpasses_l[i].buffer = (float*)calloc(len_l, sizeof(float));
        rev->allpasses_l[i].size = len_l;
        rev->allpasses_l[i].feedback = 0.5f;

        rev->allpasses_r[i].buffer = (float*)calloc(len_r, sizeof(float));
        rev->allpasses_r[i].size = len_r;
        rev->allpasses_r[i].feedback = 0.5f;
    }

    reverb_set_params(rev, 0, 0.5f, 0.5f, 0.3f, rev->sample_rate);
    rev->dc_in = 0.0f;
    rev->dc_out = 0.0f;
    rev->dc_r = 1.0f - (2.0f * (float)M_PI * 20.0f / rev->sample_rate);
    return rev;
}

void reverb_destroy(ReverbEffect* rev) {
    if (!rev) return;
    for (int i = 0; i < FREEVERB_NUM_COMBS; i++) {
        if (rev->combs_l[i].buffer) free(rev->combs_l[i].buffer);
        if (rev->combs_r[i].buffer) free(rev->combs_r[i].buffer);
    }
    for (int i = 0; i < FREEVERB_NUM_ALLPASSES; i++) {
        if (rev->allpasses_l[i].buffer) free(rev->allpasses_l[i].buffer);
        if (rev->allpasses_r[i].buffer) free(rev->allpasses_r[i].buffer);
    }
    free(rev);
}

void reverb_reset(ReverbEffect* rev) {
    if (!rev) return;
    rev->dc_in = 0.0f;
    rev->dc_out = 0.0f;
    for (int i = 0; i < FREEVERB_NUM_COMBS; i++) {
        if (rev->combs_l[i].buffer) memset(rev->combs_l[i].buffer, 0, rev->combs_l[i].size * sizeof(float));
        rev->combs_l[i].index = 0;
        rev->combs_l[i].filter_store = 0.0f;

        if (rev->combs_r[i].buffer) memset(rev->combs_r[i].buffer, 0, rev->combs_r[i].size * sizeof(float));
        rev->combs_r[i].index = 0;
        rev->combs_r[i].filter_store = 0.0f;
    }
    for (int i = 0; i < FREEVERB_NUM_ALLPASSES; i++) {
        if (rev->allpasses_l[i].buffer) memset(rev->allpasses_l[i].buffer, 0, rev->allpasses_l[i].size * sizeof(float));
        rev->allpasses_l[i].index = 0;

        if (rev->allpasses_r[i].buffer) memset(rev->allpasses_r[i].buffer, 0, rev->allpasses_r[i].size * sizeof(float));
        rev->allpasses_r[i].index = 0;
    }
}

void reverb_set_params(ReverbEffect* rev, int enabled, float room_size, float damping, float mix, float sample_rate) {
    if (!rev) return;
    if (sample_rate > 0.0f) {
        rev->sample_rate = sample_rate;
        rev->dc_r = 1.0f - (2.0f * (float)M_PI * 20.0f / rev->sample_rate);
    }

    rev->enabled = enabled;
    rev->room_size = room_size < 0.0f ? 0.0f : (room_size > 1.0f ? 1.0f : room_size);
    rev->damping = damping < 0.0f ? 0.0f : (damping > 1.0f ? 1.0f : damping) * 0.4f;
    rev->mix = mix < 0.0f ? 0.0f : (mix > 1.0f ? 1.0f : mix);

    // Freeverb feedback formula capped at 0.96 to ensure stability
    rev->feedback = rev->room_size * 0.26f + 0.7f;
    if (rev->feedback > 0.96f) rev->feedback = 0.96f;
}

#if MM_DSP_NEON
static inline float32x4_t reverb_clean4(float32x4_t x) {
    return vbslq_f32(vcltq_f32(vabsq_f32(x),vdupq_n_f32(1.e-15f)),vdupq_n_f32(0.f),x);
}

static inline float32x4_t reverb_bound4(float32x4_t x) {
    return vmaxq_f32(vdupq_n_f32(-3.f),vminq_f32(vdupq_n_f32(3.f),x));
}

// Transpose four contiguous samples from each delay line. Each lane
// then carries one independent comb, preserving its recursive state.
static inline void transpose_combs(float32x4_t v[4]) {
    float32x4x2_t a=vtrnq_f32(v[0],v[1]), b=vtrnq_f32(v[2],v[3]);
    v[0]=vcombine_f32(vget_low_f32(a.val[0]),vget_low_f32(b.val[0]));
    v[1]=vcombine_f32(vget_low_f32(a.val[1]),vget_low_f32(b.val[1]));
    v[2]=vcombine_f32(vget_high_f32(a.val[0]),vget_high_f32(b.val[0]));
    v[3]=vcombine_f32(vget_high_f32(a.val[1]),vget_high_f32(b.val[1]));
}

static void reverb_bank(CombFilter *bank, AllpassFilter *diffusers,
                        const float *mono, float *out, int n, float damp, float fb) {
    memset(out,0,n*sizeof(float));
    for (int c=0;c<FREEVERB_NUM_COMBS;c+=4) {
        CombFilter *f=bank+c;
        float32x4_t state={f[0].filter_store,f[1].filter_store,f[2].filter_store,f[3].filter_store};
        for (int i=0;i<n;) {
            int run=n-i;
            for (int k=0;k<4;k++) {
                int left=f[k].size-f[k].index;
                if (run>left) run=left;
            }
            int end=i+run;
            for (;i+4<=end;i+=4) {
                float32x4_t y[4], sum=vld1q_f32(out+i);
                for (int k=0;k<4;k++) {
                    y[k]=reverb_clean4(vld1q_f32(f[k].buffer+f[k].index));
                    sum=vaddq_f32(sum,y[k]);
                }
                vst1q_f32(out+i,sum);
                transpose_combs(y);
                for (int j=0;j<4;j++) {
                    state=reverb_clean4(vmlaq_n_f32(vmulq_n_f32(y[j],1.f-damp),state,damp));
                    y[j]=reverb_bound4(vmlaq_n_f32(vdupq_n_f32(mono[i+j]),state,fb));
                }
                transpose_combs(y);
                for (int k=0;k<4;k++) {
                    vst1q_f32(f[k].buffer+f[k].index,y[k]);
                    f[k].index+=4;
                }
            }
            for (;i<end;i++) {
                float taps[4];
                for (int k=0;k<4;k++) {
                    taps[k]=undenormalise(f[k].buffer[f[k].index]);
                    out[i]+=taps[k];
                }
                state=reverb_clean4(vmlaq_n_f32(vmulq_n_f32(vld1q_f32(taps),1.f-damp),state,damp));
                vst1q_f32(taps,reverb_bound4(vmlaq_n_f32(vdupq_n_f32(mono[i]),state,fb)));
                for (int k=0;k<4;k++) f[k].buffer[f[k].index++]=taps[k];
            }
            for (int k=0;k<4;k++) if (f[k].index==f[k].size) f[k].index=0;
        }
        float stores[4];
        vst1q_f32(stores,state);
        for (int k=0;k<4;k++) f[k].filter_store=stores[k];
    }
    for (int a=0;a<FREEVERB_NUM_ALLPASSES;a++) {
        AllpassFilter *ap=diffusers+a;
        for (int i=0;i<n;) {
            int run=ap->size-ap->index;
            if (run>n-i) run=n-i;
            int end=i+run;
            for (;i+4<=end;i+=4) {
                float *tap=ap->buffer+ap->index;
                float32x4_t x=vld1q_f32(out+i), y=reverb_clean4(vld1q_f32(tap));
                vst1q_f32(tap,reverb_clean4(reverb_bound4(vmlaq_n_f32(x,y,ap->feedback))));
                vst1q_f32(out+i,vsubq_f32(y,x));
                ap->index+=4;
            }
            for (;i<end;i++) {
                float y=undenormalise(ap->buffer[ap->index]);
                ap->buffer[ap->index++]=undenormalise(fminf(3.f,fmaxf(-3.f,out[i]+y*ap->feedback)));
                out[i]=y-out[i];
            }
            if (ap->index==ap->size) ap->index=0;
        }
    }
}
#endif

void reverb_process(ReverbEffect* rev, float* left, float* right, int count) {
    if (!rev || !rev->enabled || !left || !right || count <= 0) return;

    float mix = rev->mix;
    if (mix <= 0.001f) return;

    float dry = rev->preserve_dry ? sqrtf(1.f-mix*mix) : 1.f-mix;
    // Leave headroom inside the comb/allpass network. Restore the scale
    // at its output, before the common lookahead limiter.
    float wet = mix * (0.025f * 64.f);
    float damp = rev->damping;
    float feedback = rev->feedback;
    float dc_r = rev->dc_r;
    float dc_in = rev->dc_in;
    float dc_out = rev->dc_out;

#if MM_DSP_NEON
    if (left!=right && count>=16) {
        enum { TILE=128 };
        float mono[TILE], l[TILE], r[TILE];
        for (int pos=0;pos<count;pos+=TILE) {
            int n=count-pos<TILE ? count-pos : TILE;
            for (int i=0;i<n;i++) {
                float x=(left[pos+i]+right[pos+i])*.5f;
                dc_out=undenormalise(x-dc_in+dc_r*dc_out);
                dc_in=x;
                mono[i]=dc_out/64.f;
            }
            reverb_bank(rev->combs_l,rev->allpasses_l,mono,l,n,damp,feedback);
            reverb_bank(rev->combs_r,rev->allpasses_r,mono,r,n,damp,feedback);
            for (int i=0;i<n;i++) {
                left[pos+i]=left[pos+i]*dry+l[i]*wet;
                right[pos+i]=right[pos+i]*dry+r[i]*wet;
            }
        }
    } else
#endif
    for (int i = 0; i < count; i++) {
        float in_l = left[i];
        float in_r = right[i];
        float raw_mono = (in_l + in_r) * 0.5f;

        // 1. DC Blocker high-pass filter (~20 Hz) to eliminate DC accumulation in comb loops
        float next_dc_out = raw_mono - dc_in + dc_r * dc_out;
        dc_in = raw_mono;
        dc_out = undenormalise(next_dc_out);
        float in_mono = dc_out / 64.f;

        float out_l = 0.0f;
        float out_r = 0.0f;

        // 2. 8 parallel Low-pass Feedback Comb Filters
        for (int c = 0; c < FREEVERB_NUM_COMBS; c++) {
            // Left Comb
            CombFilter* comb_l = &rev->combs_l[c];
            float y_l = undenormalise(comb_l->buffer[comb_l->index]);
            comb_l->filter_store = undenormalise(y_l * (1.0f - damp) + comb_l->filter_store * damp);
            float next_comb_l = in_mono + comb_l->filter_store * feedback;
            if (next_comb_l > 3.0f) next_comb_l = 3.0f;
            else if (next_comb_l < -3.0f) next_comb_l = -3.0f;
            comb_l->buffer[comb_l->index] = next_comb_l;
            if (++comb_l->index >= comb_l->size) comb_l->index = 0;
            out_l += y_l;

            // Right Comb
            CombFilter* comb_r = &rev->combs_r[c];
            float y_r = undenormalise(comb_r->buffer[comb_r->index]);
            comb_r->filter_store = undenormalise(y_r * (1.0f - damp) + comb_r->filter_store * damp);
            float next_comb_r = in_mono + comb_r->filter_store * feedback;
            if (next_comb_r > 3.0f) next_comb_r = 3.0f;
            else if (next_comb_r < -3.0f) next_comb_r = -3.0f;
            comb_r->buffer[comb_r->index] = next_comb_r;
            if (++comb_r->index >= comb_r->size) comb_r->index = 0;
            out_r += y_r;
        }

        // 3. 4 series Allpass Filters for dense diffusion
        for (int a = 0; a < FREEVERB_NUM_ALLPASSES; a++) {
            // Left Allpass
            AllpassFilter* ap_l = &rev->allpasses_l[a];
            float buf_l = undenormalise(ap_l->buffer[ap_l->index]);
            float ap_out_l = -out_l + buf_l;
            float next_ap_l = out_l + (buf_l * ap_l->feedback);
            if (next_ap_l > 3.0f) next_ap_l = 3.0f;
            else if (next_ap_l < -3.0f) next_ap_l = -3.0f;
            ap_l->buffer[ap_l->index] = undenormalise(next_ap_l);
            if (++ap_l->index >= ap_l->size) ap_l->index = 0;
            out_l = ap_out_l;

            // Right Allpass
            AllpassFilter* ap_r = &rev->allpasses_r[a];
            float buf_r = undenormalise(ap_r->buffer[ap_r->index]);
            float ap_out_r = -out_r + buf_r;
            float next_ap_r = out_r + (buf_r * ap_r->feedback);
            if (next_ap_r > 3.0f) next_ap_r = 3.0f;
            else if (next_ap_r < -3.0f) next_ap_r = -3.0f;
            ap_r->buffer[ap_r->index] = undenormalise(next_ap_r);
            if (++ap_r->index >= ap_r->size) ap_r->index = 0;
            out_r = ap_out_r;
        }

        left[i] = in_l * dry + out_l * wet;
        right[i] = in_r * dry + out_r * wet;
    }

    rev->dc_in = dc_in;
    rev->dc_out = dc_out;
}

// =========================================================================
// 3. Chorus Implementation
// =========================================================================

ChorusEffect* chorus_create(float sample_rate) {
    ChorusEffect* c = (ChorusEffect*)calloc(1, sizeof(ChorusEffect));
    if (!c) return NULL;

    c->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    // Recreated on format change: 20 ms base + 8 ms modulation, plus interpolation guards.
    c->buffer_size = (int)ceil(.028 * c->sample_rate) + 2;

    c->buffer_l = (float*)calloc(c->buffer_size, sizeof(float));
    c->buffer_r = (float*)calloc(c->buffer_size, sizeof(float));

    chorus_set_params(c, 0, 1.5f, 0.5f, 0.5f, c->sample_rate);
    return c;
}

void chorus_destroy(ChorusEffect* c) {
    if (!c) return;
    if (c->buffer_l) free(c->buffer_l);
    if (c->buffer_r) free(c->buffer_r);
    free(c);
}

void chorus_reset(ChorusEffect* c) {
    if (!c) return;
    c->write_pos = 0;
    c->lfo_phase = 0.0f;
    if (c->buffer_l) memset(c->buffer_l, 0, c->buffer_size * sizeof(float));
    if (c->buffer_r) memset(c->buffer_r, 0, c->buffer_size * sizeof(float));
}

void chorus_set_params(ChorusEffect* c, int enabled, float rate, float depth, float mix, float sample_rate) {
    if (!c) return;
    if (isfinite(sample_rate) && sample_rate > 0.0f) c->sample_rate = sample_rate;

    c->enabled = enabled;
    if (!isfinite(rate)) rate = c->rate;
    if (rate < 0.1f) rate = 0.1f;
    if (rate > 5.0f) rate = 5.0f;
    c->rate = rate;

    if (!isfinite(depth)) depth = c->depth;
    if (depth < 0.0f) depth = 0.0f;
    if (depth > 1.0f) depth = 1.0f;
    c->depth = depth;

    if (!isfinite(mix)) mix = c->mix;
    if (mix < 0.0f) mix = 0.0f;
    if (mix > 1.0f) mix = 1.0f;
    c->mix = mix;
}

// Anchor at the actual accumulated phase, including float rounding and
// wrap. Within .02 radians the angle-addition remainder is below 3e-11.
typedef struct { double phase, sine, cosine; } Quadrature;

static inline void quadrature(Quadrature *q, float phase, float *sn, float *cs) {
    double d = (double)phase-q->phase;
    if (fabs(d) > .02) {
        q->phase = phase;
        q->sine = sin(q->phase);
        q->cosine = cos(q->phase);
        d = 0;
    }
    double square = d*d;
    double sd = d*(1.0-square/6.0);
    double cd = 1.0+square*(square/24.0-.5);
    *sn = (float)(q->sine*cd+q->cosine*sd);
    *cs = (float)(q->cosine*cd-q->sine*sd);
}

#if MM_DSP_NEON
// Evaluate the same double-precision angle addition as quadrature(), two
// frames at a time. The caller advances float phase in original order.
static inline void phase_pair(const Quadrature *q, float32x2_t phases,
                              float32x2_t *sn, float32x2_t *cs) {
    float64x2_t d=vsubq_f64(vcvt_f64_f32(phases),vdupq_n_f64(q->phase));
    float64x2_t square=vmulq_f64(d,d);
    float64x2_t sd=vmulq_f64(d,vsubq_f64(vdupq_n_f64(1.),vmulq_n_f64(square,1./6.)));
    float64x2_t cd=vaddq_f64(vdupq_n_f64(1.),vmulq_f64(square,
        vsubq_f64(vmulq_n_f64(square,1./24.),vdupq_n_f64(.5))));
    *sn=vcvt_f32_f64(vaddq_f64(vmulq_n_f64(cd,q->sine),vmulq_n_f64(sd,q->cosine)));
    *cs=vcvt_f32_f64(vsubq_f64(vmulq_n_f64(cd,q->cosine),vmulq_n_f64(sd,q->sine)));
}

static inline float32x4_t moving_taps(const float *buf, int size, int pos,
                                    float32x4_t delays) {
    const float32x4_t lanes={0,1,2,3};
    float32x4_t x=vsubq_f32(vaddq_f32(vdupq_n_f32((float)pos),lanes),delays);
    x=vaddq_f32(x,vbslq_f32(vcltq_f32(x,vdupq_n_f32(0)),vdupq_n_f32(size),vdupq_n_f32(0)));
    x=vbslq_f32(vcltq_f32(x,vdupq_n_f32(size)),x,vdupq_n_f32(0));
    int32x4_t indices=vcvtq_s32_f32(x);
    int start=vgetq_lane_s32(indices,0);
    float32x4_t frac=vsubq_f32(x,vcvtq_f32_s32(indices));
    // Consecutive taps share two vector loads. Gather individually when
    // the moving read head skips/repeats a sample or crosses the wrap.
    const int32x4_t offsets={0,1,2,3};
    if (start+4<size && vminvq_u32(vceqq_s32(indices,vaddq_s32(vdupq_n_s32(start),offsets)))) {
        float32x4_t y=vaddq_f32(vmulq_f32(vld1q_f32(buf+start),vsubq_f32(vdupq_n_f32(1),frac)),
                                 vmulq_f32(vld1q_f32(buf+start+1),frac));
        return vbslq_f32(vcltq_f32(vabsq_f32(y),vdupq_n_f32(1e-15f)),vdupq_n_f32(0),y);
    }
    float taps[4];
    vst1q_f32(taps,x);
    for (int k=0;k<4;k++) taps[k]=read_tap(buf,tap_position(size,taps[k]));
    return vld1q_f32(taps);
}

static inline void modulate4(float *left, float *right, float *bl, float *br,
                            int pos, int size, float32x4_t phase, const Quadrature *q,
                            float base, float depth, float wet, float fb, int flange) {
    float32x2_t sl,cl,sh,ch;
    phase_pair(q,vget_low_f32(phase),&sl,&cl);
    phase_pair(q,vget_high_f32(phase),&sh,&ch);
    float32x4_t s=vcombine_f32(sl,sh), c=vcombine_f32(cl,ch);
    if (flange) {
        s=vmulq_n_f32(vaddq_f32(s,vdupq_n_f32(1.f)),.5f);
        c=vmulq_n_f32(vaddq_f32(c,vdupq_n_f32(1.f)),.5f);
    }
    float32x4_t dl=moving_taps(bl,size,pos,vmlaq_n_f32(vdupq_n_f32(base),s,depth));
    float32x4_t dr=moving_taps(br,size,pos,vmlaq_n_f32(vdupq_n_f32(base),c,depth));
    float32x4_t l=finite4(vld1q_f32(left)),r=finite4(vld1q_f32(right));
    vst1q_f32(bl+pos,flange ? feedback4(vmlaq_n_f32(l,dl,fb)) : l);
    vst1q_f32(br+pos,flange ? feedback4(vmlaq_n_f32(r,dr,fb)) : r);
    vst1q_f32(left,vmlaq_n_f32(vmulq_n_f32(l,1.f-wet),dl,wet));
    vst1q_f32(right,vmlaq_n_f32(vmulq_n_f32(r,1.f-wet),dr,wet));
}
#endif

void chorus_process(ChorusEffect* c, float* left, float* right, int count) {
    if (!c || !c->enabled || !left || !right || count <= 0) return;

    float mix = c->mix;
    if (mix <= 0.001f) return;

    float dry = 1.0f - mix;
    float wet = mix;

    // Base delay: 20 ms. Mod depth: up to 8 ms.
    float base_delay_samples = 0.020f * c->sample_rate;
    float depth_samples = c->depth * (0.008f * c->sample_rate);

    float phase_step = (float)(2.0 * M_PI * (double)c->rate / (double)c->sample_rate);
    Quadrature q = {0,0,1};
    float lfo = c->lfo_phase;
    int w_pos = c->write_pos;
    int b_size = c->buffer_size;

#if MM_DSP_NEON
    const int batched=left!=right && c->sample_rate>=8000.f &&
        c->sample_rate<=192000.f && base_delay_samples+depth_samples+1.f<=b_size;
#endif
    for (int i = 0; i < count; i++) {
#if MM_DSP_NEON
        if (batched && i+4<=count && w_pos+4<=b_size) {
#if defined(__clang__)
// Preserve the original four float additions under -ffast-math.
#pragma clang fp reassociate(off)
#endif
            float p1=lfo+phase_step, p2=p1+phase_step, p3=p2+phase_step;
            if (p3<2.f*(float)M_PI && lfo>=q.phase && (double)p3-q.phase<=.02) {
                float32x4_t phase={lfo,p1,p2,p3};
                modulate4(left+i,right+i,c->buffer_l,c->buffer_r,w_pos,b_size,
                          phase,&q,base_delay_samples,depth_samples,wet,0.f,0);
                lfo=p3+phase_step;
                if (lfo>=2.f*(float)M_PI) lfo-=2.f*(float)M_PI;
                w_pos+=4;
                if (w_pos==b_size) w_pos=0;
                i+=3;
                continue;
            }
        }
#endif
        float in_l = left[i];
        float in_r = right[i];
        if (isnan(in_l) || isinf(in_l)) in_l = 0.0f;
        if (isnan(in_r) || isinf(in_r)) in_r = 0.0f;

        c->buffer_l[w_pos] = in_l;
        c->buffer_r[w_pos] = in_r;

        float sn,cs;
        quadrature(&q,lfo,&sn,&cs);
        // Quadrature LFO: Left is sine, Right is cosine (90 deg phase offset for rich stereo!)
        float delay_l = base_delay_samples + depth_samples * sn;
        float delay_r = base_delay_samples + depth_samples * cs;

        float read_l = (float)w_pos - delay_l;
        float read_r = (float)w_pos - delay_r;

        float wet_l = read_tap(c->buffer_l, tap_position(b_size, read_l));
        float wet_r = read_tap(c->buffer_r, tap_position(b_size, read_r));

        // Mono aliases both destinations. Commit the primary voice last.
        right[i] = in_r * dry + wet_r * wet;
        left[i] = in_l * dry + wet_l * wet;

        lfo += phase_step;
        if (lfo >= 2.0f * (float)M_PI) lfo -= 2.0f * (float)M_PI;

        w_pos++;
        if (w_pos >= b_size) w_pos = 0;
    }

    c->lfo_phase = lfo;
    c->write_pos = w_pos;
}

// =========================================================================
// 4. Flanger Implementation
// =========================================================================

FlangerEffect* flanger_create(float sample_rate) {
    FlangerEffect* f = (FlangerEffect*)calloc(1, sizeof(FlangerEffect));
    if (!f) return NULL;

    f->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    // Recreated on format change: 1 ms base + 3.5 ms modulation, plus interpolation guards.
    f->buffer_size = (int)ceil(.0045 * f->sample_rate) + 2;

    f->buffer_l = (float*)calloc(f->buffer_size, sizeof(float));
    f->buffer_r = (float*)calloc(f->buffer_size, sizeof(float));

    flanger_set_params(f, 0, 0.5f, 0.7f, 0.5f, 0.5f, f->sample_rate);
    return f;
}

void flanger_destroy(FlangerEffect* f) {
    if (!f) return;
    if (f->buffer_l) free(f->buffer_l);
    if (f->buffer_r) free(f->buffer_r);
    free(f);
}

void flanger_reset(FlangerEffect* f) {
    if (!f) return;
    f->write_pos = 0;
    f->current_feedback = f->feedback;
    f->lfo_phase = 0.0f;
    if (f->buffer_l) memset(f->buffer_l, 0, f->buffer_size * sizeof(float));
    if (f->buffer_r) memset(f->buffer_r, 0, f->buffer_size * sizeof(float));
}

void flanger_set_params(FlangerEffect* f, int enabled, float rate, float depth, float feedback, float mix, float sample_rate) {
    if (!f) return;
    if (isfinite(sample_rate) && sample_rate > 0.0f) f->sample_rate = sample_rate;

    int starting = !f->enabled;
    f->enabled = enabled;
    if (!isfinite(rate)) rate = f->rate;
    if (rate < 0.05f) rate = 0.05f;
    if (rate > 3.0f) rate = 3.0f;
    f->rate = rate;

    if (!isfinite(depth)) depth = f->depth;
    if (depth < 0.0f) depth = 0.0f;
    if (depth > 1.0f) depth = 1.0f;
    f->depth = depth;

    if (!isfinite(feedback)) feedback = 0.f;
    if (feedback < -0.85f) feedback = -0.85f;
    if (feedback > 0.85f) feedback = 0.85f;
    f->feedback = feedback;
    if (starting) f->current_feedback = feedback;

    if (!isfinite(mix)) mix = f->mix;
    if (mix < 0.0f) mix = 0.0f;
    if (mix > 1.0f) mix = 1.0f;
    f->mix = mix;
}

void flanger_process(FlangerEffect* f, float* left, float* right, int count) {
    if (!f || !f->enabled || !left || !right || count <= 0) return;

    float mix = f->mix;
    if (mix <= 0.001f) return;

    float dry = 1.0f - mix;
    float wet = mix;
    float feedback = f->current_feedback;
    const float target = f->feedback;
    const float step = 1.f / (.015f*f->sample_rate);

    // Base delay: 1.0 ms. Mod sweep: up to 3.5 ms (total 1.0 ms .. 4.5 ms)
    float base_delay_samples = 0.0010f * f->sample_rate;
    float depth_samples = f->depth * (0.0035f * f->sample_rate);

    float phase_step = (float)(2.0 * M_PI * (double)f->rate / (double)f->sample_rate);
    Quadrature q = {0,0,1};
    float lfo = f->lfo_phase;
    int w_pos = f->write_pos;
    int b_size = f->buffer_size;

#if MM_DSP_NEON
    const int batched=left!=right && f->sample_rate>=8000.f &&
        f->sample_rate<=192000.f && base_delay_samples+depth_samples+1.f<=b_size;
#endif
    for (int i = 0; i < count; i++) {
#if MM_DSP_NEON
        if (batched && i+4<=count && w_pos+4<=b_size && feedback==target) {
#if defined(__clang__)
// Preserve the original four float additions under -ffast-math.
#pragma clang fp reassociate(off)
#endif
            float p1=lfo+phase_step, p2=p1+phase_step, p3=p2+phase_step;
            if (p3<2.f*(float)M_PI && lfo>=q.phase && (double)p3-q.phase<=.02) {
                float32x4_t phase={lfo,p1,p2,p3};
                modulate4(left+i,right+i,f->buffer_l,f->buffer_r,w_pos,b_size,
                          phase,&q,base_delay_samples,depth_samples,wet,feedback,1);
                lfo=p3+phase_step;
                if (lfo>=2.f*(float)M_PI) lfo-=2.f*(float)M_PI;
                w_pos+=4;
                if (w_pos==b_size) w_pos=0;
                i+=3;
                continue;
            }
        }
#endif
        float in_l = left[i];
        float in_r = right[i];
        if (isnan(in_l) || isinf(in_l)) in_l = 0.0f;
        if (isnan(in_r) || isinf(in_r)) in_r = 0.0f;

        float sn,cs;
        quadrature(&q,lfo,&sn,&cs);
        // Modulation sweeps between 0 and 1
        float mod_l = 0.5f * (1.0f + sn);
        float mod_r = 0.5f * (1.0f + cs); // Stereo swirl

        float delay_l = base_delay_samples + depth_samples * mod_l;
        float delay_r = base_delay_samples + depth_samples * mod_r;

        float read_l = (float)w_pos - delay_l;
        float read_r = (float)w_pos - delay_r;

        float delayed_l = read_tap(f->buffer_l, tap_position(b_size, read_l));
        float delayed_r = read_tap(f->buffer_r, tap_position(b_size, read_r));

        // Keep repeats linear until the final output limiter
        if (feedback != target)
            feedback += fminf(step,fmaxf(-step,target-feedback));
        f->buffer_l[w_pos] = feedback_sample(in_l + delayed_l * feedback);
        f->buffer_r[w_pos] = feedback_sample(in_r + delayed_r * feedback);

        // Mono aliases both destinations. Commit the primary voice last.
        right[i] = in_r * dry + delayed_r * wet;
        left[i] = in_l * dry + delayed_l * wet;

        lfo += phase_step;
        if (lfo >= 2.0f * (float)M_PI) lfo -= 2.0f * (float)M_PI;

        w_pos++;
        if (w_pos >= b_size) w_pos = 0;
    }

    f->lfo_phase = lfo;
    f->current_feedback = feedback;
    f->write_pos = w_pos;
}

// =========================================================================
// 5. Polyphony (Pitch Shifter / Harmonizer) Implementation
// =========================================================================

PolyphonyEffect* polyphony_create(float sample_rate) {
    PolyphonyEffect* p = (PolyphonyEffect*)calloc(1, sizeof(PolyphonyEffect));
    if (!p) return NULL;

    p->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    // Window length: 50 ms
    p->window_size = 0.050f * p->sample_rate;
    if (p->window_size < 512.0f) p->window_size = 512.0f;

    p->buffer_size = (int)(p->window_size * 4.0f);
    p->buffer_l = (float*)calloc(p->buffer_size, sizeof(float));
    p->buffer_r = (float*)calloc(p->buffer_size, sizeof(float));

    p->grain_pos1 = 0.0f;
    p->grain_pos2 = p->window_size * 0.5f;

    polyphony_set_params(p, 0, 0, 0.0f, 0.5f, p->sample_rate);
    return p;
}

void polyphony_destroy(PolyphonyEffect* p) {
    if (!p) return;
    if (p->buffer_l) free(p->buffer_l);
    if (p->buffer_r) free(p->buffer_r);
    free(p);
}

void polyphony_reset(PolyphonyEffect* p) {
    if (!p) return;
    p->write_pos = 0;
    p->grain_pos1 = 0.0f;
    p->grain_pos2 = p->window_size * 0.5f;
    if (p->buffer_l) memset(p->buffer_l, 0, p->buffer_size * sizeof(float));
    if (p->buffer_r) memset(p->buffer_r, 0, p->buffer_size * sizeof(float));
}

void polyphony_set_params(PolyphonyEffect* p, int enabled, int semitones, float detune_cents, float mix, float sample_rate) {
    if (!p) return;
    if (isfinite(sample_rate) && sample_rate > 0.0f) p->sample_rate = sample_rate;

    p->enabled = enabled;
    if (semitones < -12) semitones = -12;
    if (semitones > 12) semitones = 12;
    p->semitones = semitones;

    if (!isfinite(detune_cents)) detune_cents = p->detune_cents;
    if (detune_cents < -50.0f) detune_cents = -50.0f;
    if (detune_cents > 50.0f) detune_cents = 50.0f;
    p->detune_cents = detune_cents;

    if (!isfinite(mix)) mix = p->mix;
    if (mix < 0.0f) mix = 0.0f;
    if (mix > 1.0f) mix = 1.0f;
    p->mix = mix;

    float total_semitones = (float)semitones + (detune_cents / 100.0f);
    p->pitch_ratio = powf(2.0f, total_semitones / 12.0f);
}

void polyphony_process(PolyphonyEffect* p, float* left, float* right, int count) {
    if (!p || !p->enabled || !left || !right || count <= 0) return;

    // If semitones == 0 and detune == 0, pitch ratio is 1.0 (bypass pitch shift)
    if (p->semitones == 0 && fabsf(p->detune_cents) < 0.01f) return;

    float mix = p->mix;
    if (mix <= 0.001f) return;

    float dry = 1.0f - mix;
    float wet = mix;
    float rate = 1.0f - p->pitch_ratio; // relative playback rate inside delay window
    float win_size = p->window_size;
    float half_win = win_size * 0.5f;
    int b_size = p->buffer_size;

    float g1 = p->grain_pos1;
    float g2 = p->grain_pos2;
    int w_pos = p->write_pos;

    for (int i = 0; i < count; i++) {
        float in_l = left[i];
        float in_r = right[i];
        if (isnan(in_l) || isinf(in_l)) in_l = 0.0f;
        if (isnan(in_r) || isinf(in_r)) in_r = 0.0f;

        p->buffer_l[w_pos] = in_l;
        p->buffer_r[w_pos] = in_r;

        // Symmetric linear crossfade envelope normalized to constant total amplitude
        float w1 = 1.0f - fabsf((g1 - half_win) / half_win);
        float w2 = 1.0f - fabsf((g2 - half_win) / half_win);
        if (w1 < 0.0f) w1 = 0.0f;
        if (w2 < 0.0f) w2 = 0.0f;
        float total_w = w1 + w2;
        if (total_w > 1e-6f) {
            float inv_w = 1.0f / total_w;
            w1 *= inv_w;
            w2 *= inv_w;
        }

        TapPosition tap1 = tap_position(b_size, (float)w_pos-g1);
        TapPosition tap2 = tap_position(b_size, (float)w_pos-g2);

        float s1_l = read_tap(p->buffer_l, tap1);
        float s2_l = read_tap(p->buffer_l, tap2);
        float pitched_l = s1_l * w1 + s2_l * w2;

        float s1_r = read_tap(p->buffer_r, tap1);
        float s2_r = read_tap(p->buffer_r, tap2);
        float pitched_r = s1_r * w1 + s2_r * w2;

        // Mono aliases both destinations. Commit the primary voice last.
        right[i] = in_r * dry + pitched_r * wet;
        left[i] = in_l * dry + pitched_l * wet;

        // Advance grain delay read heads
        g1 += rate;
        if (g1 >= win_size) g1 -= win_size;
        else if (g1 < 0.0f) g1 += win_size;

        g2 += rate;
        if (g2 >= win_size) g2 -= win_size;
        else if (g2 < 0.0f) g2 += win_size;

        w_pos++;
        if (w_pos >= b_size) w_pos = 0;
    }

    p->grain_pos1 = g1;
    p->grain_pos2 = g2;
    p->write_pos = w_pos;
}

// =========================================================================
// 6. Delay Effect Implementation
// =========================================================================

DelayEffect* delay_create(float sample_rate) {
    DelayEffect* d = (DelayEffect*)calloc(1, sizeof(DelayEffect));
    if (!d) return NULL;

    d->sample_rate = sample_rate > 0.0f ? sample_rate : 44100.0f;
    // Recreated on format change: 2 s delay + full 200 ms stereo offset, plus interpolation guards.
    d->buffer_size = (int)ceil(2.200 * d->sample_rate) + 2;

    d->buffer_l = (float*)calloc(d->buffer_size, sizeof(float));
    d->buffer_r = (float*)calloc(d->buffer_size, sizeof(float));

    delay_set_params(d, 0, 0.35f, 0.4f, 0.4f, d->sample_rate);
    return d;
}

void delay_destroy(DelayEffect* d) {
    if (!d) return;
    if (d->buffer_l) free(d->buffer_l);
    if (d->buffer_r) free(d->buffer_r);
    free(d);
}

void delay_reset(DelayEffect* d) {
    if (!d) return;
    d->write_pos = 0;
    d->active_time = 0.f;
    d->tap_remaining = 0;
    d->current_feedback = d->feedback;
    if (d->buffer_l) memset(d->buffer_l, 0, d->buffer_size * sizeof(float));
    if (d->buffer_r) memset(d->buffer_r, 0, d->buffer_size * sizeof(float));
}

void delay_set_params(DelayEffect* d, int enabled, float delay_time, float feedback, float mix, float sample_rate) {
    if (!d) return;
    if (sample_rate > 0.0f) d->sample_rate = sample_rate;

    int starting = !d->enabled;
    d->enabled = enabled;

    if (!isfinite(delay_time)) delay_time = d->delay_time;
    if (delay_time < 0.01f) delay_time = 0.01f;
    if (delay_time > 2.0f) delay_time = 2.0f;
    d->delay_time = delay_time;

    if (!isfinite(feedback)) feedback = 0.f;
    if (feedback < 0.0f) feedback = 0.0f;
    if (feedback > 0.85f) feedback = 0.85f;
    d->feedback = feedback;
    if (starting) d->current_feedback = feedback;

    if (!isfinite(mix)) mix = d->mix;
    if (mix < 0.0f) mix = 0.0f;
    if (mix > 1.0f) mix = 1.0f;
    d->mix = mix;

    // Rich stereo delay offset (20ms)
    d->stereo_offset = 0.020f;
}

// Third-order Lagrange at a fixed fractional delay. The four taps cover
// offsets -1, 0, 1, 2 relative to floor(delay). Compute weights per block.
typedef struct {
    int frames;
    float plus, centre, minus, second;
} DelayTap;

static inline DelayTap delay_tap(float samples) {
    // The user control is in seconds. Float conversion can leave an
    // integer tap one or two ulps away, especially on the offset channel.
    float nearest = roundf(samples);
    if (fabsf(samples-nearest) <= samples*1.8e-7f) samples = nearest;
    int n = (int)samples;
    float t = samples-n, u = 1.f-t;
    return (DelayTap){n, -t*u*(2.f-t)/6.f, u*(1.f+t)*(2.f-t)*.5f,
                      t*(1.f+t)*(2.f-t)*.5f, -t*u*(1.f+t)/6.f};
}

static inline float delay_sample(const float *ring, int size, int index, DelayTap tap) {
    if (!tap.minus) return ring[index];
    int next = index+1 == size ? 0 : index+1;
    int prev = index ? index-1 : size-1;
    int second = prev ? prev-1 : size-1;
    return ring[index]*tap.centre + ring[prev]*tap.minus +
           ring[next]*tap.plus + ring[second]*tap.second;
}

#if MM_DSP_NEON
static inline float32x4_t delay_vector(const float *x, DelayTap t) {
    float32x4_t y = vld1q_f32(x);
    if (!t.minus) return y;
    y = vmulq_n_f32(y,t.centre);
    y = vmlaq_n_f32(y,vld1q_f32(x-1),t.minus);
    y = vmlaq_n_f32(y,vld1q_f32(x+1),t.plus);
    return vmlaq_n_f32(y,vld1q_f32(x-2),t.second);
}

static inline void delay_store(float *pcm, float *ring, float32x4_t tap,
                               float feedback, float dry, float wet) {
    float32x4_t in = finite4(vld1q_f32(pcm));
    // Ring samples are bounded by 64 and the interpolation norm by 1.25.
    // Adding the bounded return to a finite input cannot overflow float.
    float32x4_t x = vmlaq_n_f32(in,tap,feedback);
    x = vbslq_f32(vcgeq_f32(vabsq_f32(x),vdupq_n_f32(1.e-15f)),x,vdupq_n_f32(0));
    vst1q_f32(ring,vmaxq_f32(vdupq_n_f32(-64.f),vminq_f32(vdupq_n_f32(64.f),x)));
    vst1q_f32(pcm,vmlaq_n_f32(vmulq_n_f32(in,dry),tap,wet));
}
#endif

static inline float delay_at(const float *ring, int size, int pos, DelayTap tap) {
    int index = pos-tap.frames;
    return delay_sample(ring,size,index<0 ? index+size : index,tap);
}

// The earliest tap is 10 ms behind the cursor. Probe only the 7.5 ms
// of history already available, using the same weights as the audio path.
static float delay_fade_duration(const DelayEffect *d, DelayTap ta, DelayTap tb,
                                 DelayTap tar, DelayTap tbr) {
    if (fabsf(d->next_time - d->active_time) > .005f) return .008f;
    const float rate = d->sample_rate;
    const int size = d->buffer_size;
    float energy = 0.f, dot = 0.f;
    for (int i = 0; i < 16; ++i) {
        int pos = d->write_pos + (int)(i * (.0005f * rate));
        if (pos >= size) pos -= size;
        float x = delay_at(d->buffer_l,size,pos,ta);
        float y = delay_at(d->buffer_l,size,pos,tb);
        float u = delay_at(d->buffer_r,size,pos,tar);
        float v = delay_at(d->buffer_r,size,pos,tbr);
        energy += x*x + y*y + u*u + v*v;
        dot += x*y + u*v;
    }
    if (energy < 1.e-12f) return .007f;
    return 2.f*dot < .15f*energy ? .008f : .005f;
}

void delay_process(DelayEffect* d, float* left, float* right, int count) {
    if (!d || !d->enabled || !left || !right || count <= 0) return;

    // A newer slider target may be queued behind an unfinished fade.
    // Consume exactly its remaining frames, independent of decoder block size.
    if (d->tap_remaining > 0 && d->tap_remaining < count && d->next_time != d->delay_time) {
        int prefix = d->tap_remaining;
        delay_process(d, left, right, prefix);
        left += prefix;
        right += prefix;
        count -= prefix;
    }

    float mix = d->mix;
    if (mix <= 0.001f) return;

    float dry = 1.0f - mix;
    float wet = mix;
    float feedback = d->current_feedback;
    const float target = d->feedback;
    const float step = 1.f / (.015f*d->sample_rate);

    // Finish the current crossfade before accepting the latest slider value.
    // Both taps share the same ring and feed a single bounded feedback path.
    // Mono aliases both outputs. Use the requested tap for both histories
    // and for the correlation estimate, without the stereo spread.
    const float offset = left == right ? 0.f : d->stereo_offset;
    if (!d->active_time) d->active_time = d->delay_time;
    const int starting = !d->tap_remaining && d->active_time != d->delay_time;
    float time = d->tap_remaining ? d->next_time : d->delay_time;
    float old_l = d->active_time*d->sample_rate;
    float old_r = (d->active_time+offset)*d->sample_rate;
    if (!(old_l >= 1 && old_r >= 1 && old_l < d->buffer_size && old_r < d->buffer_size)) return;
    // Split the constant taps before subtracting from the moving cursor.
    // This keeps fractional precision independent of the ring position.
    float samples_l = time * d->sample_rate;
    float samples_r = (time + offset) * d->sample_rate;
    if (!(samples_l >= 1.f && samples_r >= 1.f &&
          samples_l < d->buffer_size && samples_r < d->buffer_size)) return;
    DelayTap current_l=delay_tap(samples_l), current_r=delay_tap(samples_r);
    DelayTap prior_l=(starting || d->tap_remaining) ? delay_tap(old_l) : current_l;
    DelayTap prior_r=(starting || d->tap_remaining) ? delay_tap(old_r) : current_r;
    if (starting) {
        d->next_time = time;
        float seconds = delay_fade_duration(d,prior_l,current_l,prior_r,current_r);
        d->tap_remaining = d->tap_length = (int)fmaxf(1.f, seconds*d->sample_rate);
    }
    int tap_l=current_l.frames, tap_r=current_r.frames;

    int w_pos = d->write_pos;
    int b_size = d->buffer_size;
#if MM_DSP_NEON
    const float inv_length = d->tap_remaining ? 1.f/d->tap_length : 0.f;
#endif

    for (int i = 0; i < count; i++) {
        int l = w_pos - tap_l, r = w_pos - tap_r;
        if (l < 0) l += b_size;
        if (r < 0) r += b_size;
#if MM_DSP_NEON
        // Stop before either interpolation halo wraps. Read before writing
        // each vector, even when a run is longer than the shortest delay.
        if (left != right && feedback == target && tap_l >= 5 && tap_r >= 5 &&
            l >= 2 && r >= 2 && count-i >= 4) {
            int run = count-i;
            if (run > b_size-w_pos) run = b_size-w_pos;
            if (run > b_size-l-1) run = b_size-l-1;
            if (run > b_size-r-1) run = b_size-r-1;
            if (d->tap_remaining) {
                int a = w_pos-prior_l.frames, b = w_pos-prior_r.frames;
                if (a < 0) a += b_size;
                if (b < 0) b += b_size;
                if (a < 2 || b < 2 || prior_l.frames < 5 || prior_r.frames < 5) run = 0;
                if (run > b_size-a-1) run = b_size-a-1;
                if (run > b_size-b-1) run = b_size-b-1;
                if (run > d->tap_remaining) run = d->tap_remaining;
                run &= ~3;
                const float offsets[4] = {0.f,1.f,2.f,3.f};
                for (int k=0;k<run;k+=4) {
                    float32x4_t t = vmulq_n_f32(vsubq_f32(vdupq_n_f32(d->tap_remaining-k),
                                                           vld1q_f32(offsets)),inv_length);
                    float32x4_t blend = vmulq_f32(vmulq_f32(t,t),
                        vsubq_f32(vdupq_n_f32(3.f),vmulq_n_f32(t,2.f)));
                    float32x4_t x=delay_vector(d->buffer_l+l+k,current_l);
                    float32x4_t y=delay_vector(d->buffer_r+r+k,current_r);
                    float32x4_t u=delay_vector(d->buffer_l+a+k,prior_l);
                    float32x4_t v=delay_vector(d->buffer_r+b+k,prior_r);
                    delay_store(left+i+k,d->buffer_l+w_pos+k,vmlaq_f32(x,vsubq_f32(u,x),blend),feedback,dry,wet);
                    delay_store(right+i+k,d->buffer_r+w_pos+k,vmlaq_f32(y,vsubq_f32(v,y),blend),feedback,dry,wet);
                }
                d->tap_remaining -= run;
                if (!d->tap_remaining) d->active_time = time;
            } else {
                run &= ~3;
                int k=0;
                if (tap_l>=9 && tap_r>=9) {
                    for (;k+8<=run;k+=8) {
                        float32x4_t x=delay_vector(d->buffer_l+l+k,current_l);
                        float32x4_t y=delay_vector(d->buffer_r+r+k,current_r);
                        float32x4_t u=delay_vector(d->buffer_l+l+k+4,current_l);
                        float32x4_t v=delay_vector(d->buffer_r+r+k+4,current_r);
                        delay_store(left+i+k,d->buffer_l+w_pos+k,x,feedback,dry,wet);
                        delay_store(right+i+k,d->buffer_r+w_pos+k,y,feedback,dry,wet);
                        delay_store(left+i+k+4,d->buffer_l+w_pos+k+4,u,feedback,dry,wet);
                        delay_store(right+i+k+4,d->buffer_r+w_pos+k+4,v,feedback,dry,wet);
                    }
                }
                for (;k<run;k+=4) {
                    delay_store(left+i+k,d->buffer_l+w_pos+k,delay_vector(d->buffer_l+l+k,current_l),feedback,dry,wet);
                    delay_store(right+i+k,d->buffer_r+w_pos+k,delay_vector(d->buffer_r+r+k,current_r),feedback,dry,wet);
                }
            }
            if (run) {
                w_pos += run;
                if (w_pos == b_size) w_pos = 0;
                i += run-1;
                continue;
            }
        }
#endif
        float in_l = left[i];
        float in_r = right[i];
        if (isnan(in_l) || isinf(in_l)) in_l = 0.0f;
        if (isnan(in_r) || isinf(in_r)) in_r = 0.0f;

        float delayed_l = delay_sample(d->buffer_l,b_size,l,current_l);
        float delayed_r = delay_sample(d->buffer_r,b_size,r,current_r);

        if (d->tap_remaining) {
            float blend = (float)d->tap_remaining / d->tap_length;
            // Zero slope at both ends, with complementary weights in the feedback loop.
            blend = blend * blend * (3.f - 2.f * blend);
            delayed_l += blend*(delay_at(d->buffer_l,b_size,w_pos,prior_l)-delayed_l);
            delayed_r += blend*(delay_at(d->buffer_r,b_size,w_pos,prior_r)-delayed_r);
            if (!--d->tap_remaining) d->active_time = time;
        }

        // Use float headroom for coherent echoes
        if (feedback != target)
            feedback += fminf(step,fmaxf(-step,target-feedback));
        d->buffer_l[w_pos] = feedback_sample(in_l + delayed_l * feedback);
        d->buffer_r[w_pos] = feedback_sample(in_r + delayed_r * feedback);

        left[i] = in_l * dry + delayed_l * wet;
        if (right != left) right[i] = in_r * dry + delayed_r * wet;

        w_pos++;
        if (w_pos >= b_size) w_pos = 0;
    }

    d->current_feedback = feedback;
    d->write_pos = w_pos;
}

