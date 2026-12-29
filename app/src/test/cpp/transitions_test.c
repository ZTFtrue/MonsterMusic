#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>

#define RATE 48000
#define BLOCK 480
static const double tau = 6.283185307179586;

// Half a second of bass on the left. The right channel is a constant gain probe.
static void burst(int bands, int overlap) {
    BiquadEqualizer *e = biquad_equalizer_create(2, bands, RATE);
    for (int b = 0; b < bands; b++)
        biquad_equalizer_configure_band(e, -1, b, BIQUAD_PEAK,
            overlap ? (b ? 100 : 63) : (b ? 170 : 60), RATE, overlap ? 1 : 3.2f, 12);
    double peak = 0, attenuation = 0, reference = 0;
    for (int k = 0; k < 450; k++) {
        float x[2 * BLOCK];
        for (int i = 0; i < BLOCK; i++) {
            x[2*i] = k >= 100 && k < 150 ?
                .8 * sin(tau * (overlap ? 80 : 60) * (BLOCK*k+i) / RATE) : 0;
            x[2*i+1] = .02f;
        }
        int n = biquad_equalizer_process_pcm(e,x,x,BLOCK,2,1,1,0,NULL,0,NULL);
        for (int i = 0; i < 2*n; i++) {
            assert(isfinite(x[i]));
            peak = fmax(peak, fabs(x[i]));
        }
        if (k == 99) reference = x[2*n-1];
        if (k >= 100) attenuation = fmax(attenuation, 20*log10(e->limiter_envelope));
    }
    printf("bands=%d overlap=%d static=%.3f dB extra=%.3f dB peak=%.6f\n",
           bands, overlap, 20*log10(reference/.02), attenuation, peak);
    assert(peak <= 1.000001 && peak > .25);
#ifndef BASELINE
    assert(attenuation < .05);
#endif
    biquad_equalizer_destroy(e);
}

static void transition(int mode) {
    BiquadEqualizer *e = biquad_equalizer_create(2, 1, RATE);
    biquad_equalizer_configure_band(e,-1,0,BIQUAD_PEAK,60,RATE,3.2f,12);
    biquad_equalizer_set_echo_params(e,.01f,.7f,0,RATE);
    float prev = 0;
    double jump = 0, maxSlope = 0;
    int pos = 0;
    for (int k = 0; k < 111; k++) {
        float x[BLOCK];
        if (mode == 1 && (k == 0 || k == 100))
            biquad_equalizer_set_bass_boost_params(e,k==0,.8f);
        if ((mode == 2 || mode == 4) && k == 100)
            biquad_equalizer_configure_band(e,-1,0,BIQUAD_PEAK,60,RATE,1,mode == 2 ? -12 : 0);
        for (int i = 0; i < BLOCK; i++)
            x[i] = mode == 3 ? .1f : .1 * cos(tau * 60 * (BLOCK*k+i) / RATE);
        int n = biquad_equalizer_process_pcm(e,x,x,BLOCK,1,1,mode==2 || mode==4 || (mode==0 && k<100),
                                     mode==3 && k<100,NULL,0,NULL);
        for (int i = 0; i < n; i++,pos++) {
            if (pos == 100*BLOCK) jump = fabs(x[i]-prev);
            if (pos >= 100*BLOCK && pos < 110*BLOCK) maxSlope = fmax(maxSlope, fabs(x[i]-prev));
            prev = x[i];
        }
    }
    printf("switch=%d boundary=%.7f max_step_100ms=%.7f\n",mode,jump,maxSlope);
#ifndef BASELINE
    assert(maxSlope < .005);
#endif
    biquad_equalizer_destroy(e);
}

static void recovery(void) {
    BiquadEqualizer *e = biquad_equalizer_create(2,1,RATE);
    float x[BLOCK] = {0};
    for (int k = 0; k <= 100; k++) {
        for (int i = 0; i < BLOCK; i++) x[i] = .1f;
        if (!k) x[0] = 2;
        biquad_equalizer_process_pcm(e,x,x,BLOCK,1,1,0,1,NULL,0,NULL);
        if (k==9 || k==49 || k==99)
            printf("transient +%d ms: %.4f dB\n",(k+1)*10,20*log10(e->limiter_envelope));
    }
#ifndef BASELINE
    assert(e->limiter_envelope < 1.005);
#endif
    biquad_equalizer_destroy(e);
}

#ifndef BASELINE
// A warm-up ending exactly on a buffer boundary must not restart the FFT.
static void fft_switch(int block) {
    BiquadEqualizer *e = biquad_equalizer_create(2,10,RATE);
    e->fade_in_pos = e->fade_in_total; // Isolate mode changes from the startup ramp.
    float x[1024];
    for (int n = 0; n < 8192; n += block) {
        for (int j = 0; j < block; j++) x[j] = .125f;
        biquad_equalizer_set_type(e, n < 4096 ? EQ_TYPE_FFT : EQ_TYPE_IIR);
        int produced = biquad_equalizer_process_pcm(e,x,x,block,1,1,1,0,NULL,0,NULL);
        if (n >= 1024+e->lookahead) assert(produced == block);
        for (int j = 0; j < produced; j++) assert(fabsf(x[j]-.125f) < .0001f);
        if (n == 3072) assert(e->fft_mix == e->ramp_length);
    }
    assert(!e->fft_mix);
    biquad_equalizer_destroy(e);
}

static void rapid_switch(int rate) {
    BiquadEqualizer *e = biquad_equalizer_create(2,10,rate);
    float x[2*257];
    for (int k = 0; k < 150; k++) {
        int on = k < 80 && (k%5 < 3);
        int n = k%2 ? 257 : 127;
        biquad_equalizer_set_bass_boost_params(e,on,.6f);
        biquad_equalizer_set_virtualizer_params(e,on,.5f);
        biquad_equalizer_set_delay_params(e,on,.03f,.3f,.5f);
        biquad_equalizer_set_reverb_params(e,on,.5f,.5f,.25f);
        biquad_equalizer_set_flanger_params(e,on,1,.5f,.3f,.2f);
        biquad_equalizer_set_chorus_params(e,on,1,.5f,.3f);
        biquad_equalizer_set_polyphony_params(e,on,2,5,.25f);
        biquad_equalizer_configure_band(e,-1,0,BIQUAD_PEAK,60,rate,on?1:3,on?12:-12);
        for (int j = 0; j < 2*n; j++) x[j] = .1f;
        int produced = biquad_equalizer_process_pcm(e,x,x,n,2,1,on,on,NULL,0,NULL);
        for (int j = 0; j < 2*produced; j++) assert(isfinite(x[j]) && fabsf(x[j]) <= 1.000001f);
    }
    assert(!e->transitions_pending);
    for (int j = 0; j < 2*127; j++) assert(fabsf(x[j]-.1f) < .00001f);
    biquad_equalizer_destroy(e);
}
#endif
int main(void) {
#ifndef BASELINE
    fft_switch(256);
    fft_switch(1024);
    rapid_switch(44100);
    rapid_switch(48000);
    rapid_switch(96000);
    rapid_switch(192000);
#endif
    burst(1,0);
    burst(2,0);
    burst(2,1);
    for (int mode = 0; mode < 5; mode++) transition(mode);
    recovery();
}
