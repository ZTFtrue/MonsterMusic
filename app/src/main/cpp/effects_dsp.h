#ifndef EFFECTS_DSP_H
#define EFFECTS_DSP_H

#include <stdint.h>
#include <stdbool.h>
#include <math.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

#ifdef __cplusplus
extern "C" {
#endif

// =========================================================================
// Shared DSP Helpers
// =========================================================================

static inline float undenormalise(float x) {
    if (fabsf(x) < 1.0e-15f) return 0.0f;
    return x;
}

// A stable feedback loop may legitimately exceed digital full scale inside
// the float graph. Leave 36 dB of internal headroom; the output limiter is
// applied once after all stages. Reject corrupt state before it recirculates.
static inline float feedback_sample(float x) {
    if (!isfinite(x)) return 0.f;
    return undenormalise(fminf(64.f,fmaxf(-64.f,x)));
}

// =========================================================================
// 0. Bass Boost (Resonant Low-Shelf Filter)
// =========================================================================
typedef struct {
    float sample_rate;
    int enabled;
    float strength;           // 0.0f .. 1.0f (mapped from 0 .. 1000)
    float coeff[5];
    int ramp, primed;
    float gain_db;            // 0.0f .. +15.0f dB

    // Low-shelf biquad filter coefficients
    float b0, b1, b2;
    float a1, a2;

    // Stereo biquad delay lines
    float x1_l, x2_l, y1_l, y2_l;
    float x1_r, x2_r, y1_r, y2_r;
} BassBoostEffect;

BassBoostEffect* bass_boost_create(float sample_rate);
void bass_boost_destroy(BassBoostEffect* bb);
void bass_boost_reset(BassBoostEffect* bb);
void bass_boost_set_params(BassBoostEffect* bb, int enabled, float strength, float sample_rate);
void bass_boost_process(BassBoostEffect* bb, float* left, float* right, int count);

// =========================================================================
// 1. 3D Virtual Surround (Optimized Spatializer)
// =========================================================================
typedef struct {
    float sample_rate;
    int enabled;
    float strength;           // 0.0f .. 1.0f (mapped from 0 .. 1000)
    float current_strength;
    float headroom;

    // Bass anchor 1-pole filter state
    float side_lp;
    float bass_alpha;

    // Energy and gain state for 10 ms stereo windows.
    float mid_sum, side_sum, mid_power, side_power;
    float lift, increment, makeup;
    int window, remaining;

    // Binaural cross-feed delay & head-shadow lowpass
    float* cross_buf_mid;
    float* cross_buf_side;
    int cross_buf_size;
    int cross_head;
    int cross_delay_samples;
    float cross_mid;
    float cross_side;
    float cross_alpha;
} Virtualizer3D;

Virtualizer3D* virtualizer_create(float sample_rate);
void virtualizer_destroy(Virtualizer3D* v);
void virtualizer_reset(Virtualizer3D* v);
void virtualizer_set_params(Virtualizer3D* v, int enabled, float strength, float sample_rate);
void virtualizer_protect(Virtualizer3D *v, float *left, float *right, int count);
void virtualizer_process(Virtualizer3D* v, float* left, float* right, int count);

// =========================================================================
// 2. Reverb (Freeverb Algorithmic Reverb)
// =========================================================================
#define FREEVERB_NUM_COMBS 8
#define FREEVERB_NUM_ALLPASSES 4

typedef struct {
    float* buffer;
    int size;
    int index;
    float filter_store;
} CombFilter;

typedef struct {
    float* buffer;
    int size;
    int index;
    float feedback;
} AllpassFilter;

typedef struct {
    float sample_rate;
    int enabled;
    int preserve_dry;
    float room_size;          // 0.0f .. 1.0f
    float damping;            // 0.0f .. 1.0f
    float mix;                // 0.0f .. 1.0f
    float feedback;

    // DC Blocker filter state
    float dc_in;
    float dc_out;
    float dc_r;

    CombFilter combs_l[FREEVERB_NUM_COMBS];
    CombFilter combs_r[FREEVERB_NUM_COMBS];
    AllpassFilter allpasses_l[FREEVERB_NUM_ALLPASSES];
    AllpassFilter allpasses_r[FREEVERB_NUM_ALLPASSES];
} ReverbEffect;

ReverbEffect* reverb_create(float sample_rate);
void reverb_destroy(ReverbEffect* rev);
void reverb_reset(ReverbEffect* rev);
void reverb_set_params(ReverbEffect* rev, int enabled, float room_size, float damping, float mix, float sample_rate);
void reverb_process(ReverbEffect* rev, float* left, float* right, int count);

// =========================================================================
// 3. Chorus (Stereo Modulated Circular Delay)
// =========================================================================
typedef struct {
    float sample_rate;
    int enabled;
    float rate;               // 0.1f .. 5.0f Hz
    float depth;              // 0.0f .. 1.0f
    float mix;                // 0.0f .. 1.0f

    float* buffer_l;
    float* buffer_r;
    int buffer_size;
    int write_pos;
    float lfo_phase;
} ChorusEffect;

ChorusEffect* chorus_create(float sample_rate);
void chorus_destroy(ChorusEffect* c);
void chorus_reset(ChorusEffect* c);
void chorus_set_params(ChorusEffect* c, int enabled, float rate, float depth, float mix, float sample_rate);
void chorus_process(ChorusEffect* c, float* left, float* right, int count);

// =========================================================================
// 4. Flanger (Short Modulated Delay with Feedback)
// =========================================================================
typedef struct {
    float sample_rate;
    int enabled;
    float rate;               // 0.05f .. 3.0f Hz
    float current_feedback;
    float depth;              // 0.0f .. 1.0f
    float feedback;           // -0.85f .. 0.85f
    float mix;                // 0.0f .. 1.0f

    float* buffer_l;
    float* buffer_r;
    int buffer_size;
    int write_pos;
    float lfo_phase;
} FlangerEffect;

FlangerEffect* flanger_create(float sample_rate);
void flanger_destroy(FlangerEffect* f);
void flanger_reset(FlangerEffect* f);
void flanger_set_params(FlangerEffect* f, int enabled, float rate, float depth, float feedback, float mix, float sample_rate);
void flanger_process(FlangerEffect* f, float* left, float* right, int count);

// =========================================================================
// 5. Polyphony (Dual Crossfading Grain-Delay Pitch Shifter / Harmonizer)
// =========================================================================
typedef struct {
    float sample_rate;
    int enabled;
    int semitones;            // -12 .. +12
    float detune_cents;       // -50.0f .. +50.0f
    float mix;                // 0.0f .. 1.0f
    float pitch_ratio;

    float* buffer_l;
    float* buffer_r;
    int buffer_size;
    int write_pos;

    float window_size;
    float grain_pos1;
    float grain_pos2;
} PolyphonyEffect;

PolyphonyEffect* polyphony_create(float sample_rate);
void polyphony_destroy(PolyphonyEffect* p);
void polyphony_reset(PolyphonyEffect* p);
void polyphony_set_params(PolyphonyEffect* p, int enabled, int semitones, float detune_cents, float mix, float sample_rate);
void polyphony_process(PolyphonyEffect* p, float* left, float* right, int count);

// =========================================================================
// 6. Delay Effect (Stereo Delay with Feedback, Mix, and Stereo Spread)
// =========================================================================
typedef struct {
    float sample_rate;
    int enabled;
    float current_feedback;
    float active_time, next_time;
    int tap_remaining, tap_length;
    float delay_time;         // 0.01f .. 2.0f seconds (default 0.35s)
    float feedback;           // 0.0f .. 0.85f (default 0.4f)
    float mix;                // 0.0f .. 1.0f (default 0.4f)
    float stereo_offset;      // 0.0f .. 0.2f seconds for stereo spread

    float* buffer_l;
    float* buffer_r;
    int buffer_size;
    int write_pos;
} DelayEffect;

DelayEffect* delay_create(float sample_rate);
void delay_destroy(DelayEffect* d);
void delay_reset(DelayEffect* d);
void delay_set_params(DelayEffect* d, int enabled, float delay_time, float feedback, float mix, float sample_rate);
void delay_process(DelayEffect* d, float* left, float* right, int count);

#ifdef __cplusplus
}
#endif

#endif // EFFECTS_DSP_H
