#ifndef BIQUAD_FILTER_H
#define BIQUAD_FILTER_H

#include <stdint.h>
#include "fft.h"
#include "effects_dsp.h"

#ifdef __cplusplus
extern "C" {
#endif

// Filter types
enum BiquadFilterType {
    BIQUAD_LOWPASS = 0,
    BIQUAD_HIGHPASS = 1,
    BIQUAD_BANDPASS = 2,
    BIQUAD_PEAK = 3,
    BIQUAD_NOTCH = 4,
    BIQUAD_LOWSHELF = 5,
    BIQUAD_HIGHSHELF = 6,
    BIQUAD_GAIN = 7
};

enum EqualizerType {
    EQ_TYPE_IIR = 0,
    EQ_TYPE_FFT = 1
};

typedef struct {
    float b0, b1, b2;
    float a1, a2;
    float x1, x2;
    float y1, y2;
} BiquadFilter;

typedef struct {
    BiquadFilter current, next, target;
    int remaining, pending;
} FilterStage;

enum DspStage { POLY, DELAY, CHORUS, FLANGER, ECHO, REVERB, BASS, SPATIAL, STAGES };

typedef struct {
    float* buffer;
    int size;
    int position;
    float decay;
    float loop_gain, return_gain;
    float source_power, tap_power, cross_power, reserve;
    int power_count, hold;
    int feedback;
    float sample_rate;
} EchoDelay;

typedef struct {
    int channel_count;
    int band_count;
    float sample_rate;
    int eq_type;              // 0 = IIR, 1 = FFT
    FilterStage* filters;    // channel_count * band_count
    float* channel_maxs;      // [channel_count]
    double ceiling, release_scale;
    int force_limit;
    double limiter_envelope;   // Stereo-linked peak limiter envelope with hold + slow release
    int limiter_hold_counter; // Remaining hold frames before limiter release begins
    float eq_headroom_current;// Smoothed automatic EQ headroom gain
    float headroom_target;
    int response_dirty, last_eq_active;
    int safe_effects;
    int ramp_length, eq_wet, fft_mix, fft_warmup;
    struct SweepState {
        float input, output, tap, gain, step;
        float xx, yy, tt, zz;  // Partial eight-frame power sums.
        float reference, actual, trim, trimstep;
        int count;
    } sweep[2][2];
    struct StackLevel { float reference, power, gain, last, avg; } level[2];
    float balance_amount, stack_wet, stack_lift, stack_program;
    float wet[STAGES]; // Fractional levels preserve quiet returns at low sample rates.
    struct DelayMeter {
        float input, tap, cross_l, cross_r, reserve;
        int count, hold;
    } delay_meter;
    float reverb_position; // Retain slider precision near full wet across short blocks.
    int transitions_pending;
    // Align bypass/IIR with the overlap-add output once FFT is engaged.
    float *dry_delay;
    int delay_pos, delay_fill, delayed;
    double limiter_activity;
    struct PeakLimiter *peak;
    int lookahead, lookahead_fill;
    float** channel_buffers;  // [channel_count][buffer_capacity]
    int buffer_capacity;
    EchoDelay* channel_delays;// [channel_count]

    // FFT Equalizer
    float* band_gains_db;
    float* band_center_freqs;
    int fft_size;
    int hop_size;
    float* fft_eq_gains;
    FftContext* fft_ctx;
    float** fft_in_fifo;
    int* fft_in_fifo_count;
    float** fft_history;
    float** fft_overlap;
    float** fft_out_fifo;
    int* fft_out_fifo_head;
    int* fft_out_fifo_count;
    int fft_out_fifo_capacity;

    // Advanced Audio Effects
    BassBoostEffect* bass_boost;
    Virtualizer3D* virtualizer;
    ReverbEffect* reverb;
    ChorusEffect* chorus;
    FlangerEffect* flanger;
    PolyphonyEffect* polyphony;
    DelayEffect* delay;

    // Preamp
    int preamp_enabled;
    float preamp_gain_db;
    float preamp_target_gain;
    float preamp_current_gain;

    // ReplayGain
    int replay_gain_enabled;
    float replay_gain_db;
    float replay_gain_target;
    float replay_gain_current;

    // Short fade-in ramp after create/reset to suppress DAC/HAL startup pops
    int fade_in_total;
    int fade_in_pos;
} BiquadEqualizer;

void biquad_reset(BiquadFilter* filter);
void biquad_configure(BiquadFilter* filter, int type, float center_freq, float sample_rate, float Q, float gainDB);
float biquad_filter_sample(BiquadFilter* filter, float x);

BiquadEqualizer* biquad_equalizer_create(int channel_count, int band_count, float sample_rate);
void biquad_equalizer_destroy(BiquadEqualizer* eq);
void biquad_equalizer_reset(BiquadEqualizer* eq);
void biquad_equalizer_reset_limiter(BiquadEqualizer* eq);
void biquad_equalizer_configure_band(BiquadEqualizer* eq, int channel, int band, int type, float center_freq, float sample_rate, float Q, float gainDB);
void biquad_equalizer_set_echo_params(BiquadEqualizer* eq, float delay_time, float decay, int feedback, float sample_rate);
void biquad_equalizer_set_type(BiquadEqualizer* eq, int type);

void biquad_equalizer_set_bass_boost_params(BiquadEqualizer* eq, int enabled, float strength);
void biquad_equalizer_set_virtualizer_params(BiquadEqualizer* eq, int enabled, float strength);
void biquad_equalizer_set_reverb_params(BiquadEqualizer* eq, int enabled, float room_size, float damping, float mix);
void biquad_equalizer_set_chorus_params(BiquadEqualizer* eq, int enabled, float rate, float depth, float mix);
void biquad_equalizer_set_flanger_params(BiquadEqualizer* eq, int enabled, float rate, float depth, float feedback, float mix);
void biquad_equalizer_set_polyphony_params(BiquadEqualizer* eq, int enabled, int semitones, float detune_cents, float mix);
void biquad_equalizer_set_delay_params(BiquadEqualizer* eq, int enabled, float delay_time, float feedback, float mix);
void biquad_equalizer_set_preamp_params(BiquadEqualizer* eq, int enabled, float gain_db);
void biquad_equalizer_set_replay_gain(BiquadEqualizer* eq, float gain_db);


// Processes interleaved PCM directly:
// input: input PCM byte buffer
// output: output PCM byte buffer
// frames_count: number of frames
// channel_count: channels
// encoding: 0 for 16-bit PCM, 1 for 32-bit Float PCM
// eq_active: 1 if equalizer cascade should be applied, 0 if bypass
// echo_active: 1 if echo delay should be applied, 0 if bypass
// vis_out: optional float buffer for mixed output samples for FFT visualization
// max_vis_count: max samples to write to vis_out
// actual_vis_count: receives number of samples written to vis_out
// Returns produced frames. At EOS, drain once into fft_size + lookahead frames of storage.
int biquad_equalizer_drain_stream(BiquadEqualizer *eq, void *output, int channels,
                                  int encoding, int active, int echo, int gapless);
int biquad_equalizer_drain(BiquadEqualizer *eq, void *output, int channels,
                           int encoding, int eq_active, int echo_active);
int biquad_equalizer_process_pcm(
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
);

#ifdef __cplusplus
}
#endif

#endif // BIQUAD_FILTER_H
