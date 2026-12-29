#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>

// Stereo RMS in 50 ms windows. Single tones expose moving cancellation
// notches while the four-tone probe spans multiple periods of each LFO.
static void sweep(int chorus, int harmony, float feedback, int multi) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects=e->force_limit=1;
    biquad_equalizer_set_chorus_params(e,chorus,1.5,.5,.5);
    biquad_equalizer_set_flanger_params(e,1,.5,.7,feedback,.5);
    biquad_equalizer_set_polyphony_params(e,harmony,-12,0,.35);
    double low=1e9, high=0, peak=0;
    for (int k=0;k<120;k++) {
        float x[4800];
        for (int i=0;i<2400;i++) {
            double t=2*M_PI*i/48000;
            x[2*i]=x[2*i+1]=multi ?
                .15*sin(t*60)+.12*sin(t*240)+.1*sin(t*1000)+.08*sin(t*3020) :
                .45*sin(t*1000);
        }
        int n=biquad_equalizer_process_pcm(e,x,x,2400,2,1,0,0,NULL,0,NULL);
        double power=0;
        for (int i=0;i<2*n;i++) {
            assert(isfinite(x[i]));
            power+=x[i]*x[i];
            peak=fmax(peak,fabs(x[i]));
        }
        if (k>=30) {
            low=fmin(low,power);
            high=fmax(high,power);
        }
    }
    double range=10*log10(high/low);
    printf("sweep chorus=%d harmony=%d feedback=%.2f multi=%d range=%.3f dB peak=%.4f\n",
           chorus,harmony,feedback,multi,range,peak);
    assert(low>0 && peak<=.851 && range<4);
    assert(fabsf(e->wet[FLANGER]-.5f)<.001f);
    if (chorus) assert(fabsf(e->wet[CHORUS]-.5f)<.001f);
    if (harmony) assert(fabsf(e->wet[POLY]-.35f)<.001f);
    biquad_equalizer_destroy(e);
}

int main(void) {
    for (int multi=0;multi<=1;multi++) {
        sweep(0,0,.5f,multi);
        sweep(1,0,.5f,multi);
        sweep(1,1,.5f,multi);
        sweep(0,1,.5f,multi);
        sweep(0,0,.85f,multi);
    }
}
