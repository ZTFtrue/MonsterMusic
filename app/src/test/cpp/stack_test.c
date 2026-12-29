#include "biquad_filter.h"
#include <math.h>
#include <assert.h>
#include <stdio.h>

// Steady-state residual includes all non-fundamental energy (THD+N).
// Keep the right channel in antiphase to stress the spatial stage.
static void probe(int mode,int channel) {
    BiquadEqualizer *e = biquad_equalizer_create(2,32,48000);
    e->force_limit=1;
#ifndef BASELINE
    e->safe_effects=1;
#endif
    biquad_equalizer_configure_band(e,-1,0,BIQUAD_PEAK,1000,48000,1,6);
    biquad_equalizer_set_preamp_params(e,1,3);
    biquad_equalizer_set_virtualizer_params(e,1,1);
    int extreme=mode==3 || mode==6;
    if (mode) {
        biquad_equalizer_set_bass_boost_params(e,1,.35);
        if (mode==6) biquad_equalizer_set_reverb_params(e,1,.5,.5,1);
        else if (mode!=5) biquad_equalizer_set_reverb_params(e,1,.75,.5,.25);
    }
    // A pair of moving notches can cancel a sustained tone even without
    // the rest of the time effects. Exercise the default harmony as well.
    if (mode==5) {
        biquad_equalizer_set_polyphony_params(e,1,-12,0,.35);
        biquad_equalizer_set_flanger_params(e,1,.5,.7,.5,.5);
        biquad_equalizer_set_chorus_params(e,1,1.5,.5,.5);
    }
    if (extreme) {
        biquad_equalizer_set_polyphony_params(e,1,7,4,1);
        biquad_equalizer_set_flanger_params(e,1,.6,1,.8,1);
        biquad_equalizer_set_chorus_params(e,1,1.4,1,1);
        biquad_equalizer_set_delay_params(e,1,.12,.8,1);
        biquad_equalizer_set_echo_params(e,.08,.8,1,48000);
    }
    double power=0, a=0,b=0,peak=0,step=0,last=0,lo=100,hi=-100;
    int n=0;
    for (int k=0;k<500;k++) {
        if (mode==4 && k%10==0) biquad_equalizer_set_bass_boost_params(e,1,(k/10)%2*.4f);
        if (mode==2 && k%10==0) {
            float v=(k/10)%2;
            biquad_equalizer_set_virtualizer_params(e,1,v);
            biquad_equalizer_set_reverb_params(e,1,.75,.5,v);
            biquad_equalizer_set_bass_boost_params(e,1,v*.35f);
        }
        float x[960];
        for (int i=0;i<480;i++) {
            int frame=k*480+i;
            x[i*2]=mode==4 ? .9*sin(2*M_PI*frame/800+.7) :
                (extreme || mode==5) ? .45*sin(2*M_PI*frame/800)+.45*sin(2*M_PI*i/48+.7) :
                .9*sin(2*M_PI*i/48+.7);
            x[i*2+1]=mode?x[i*2]:-x[i*2];
        }
        int count=biquad_equalizer_process_pcm(e,x,x,480,2,1,1,extreme,NULL,0,NULL);
        double sum=0;
        for (int i=0;i<count;i++) {
            double y=x[2*i+channel];
            assert(isfinite(y)&&isfinite(x[2*i+1]));
            peak=fmax(peak,fmax(fabs(y),fabs(x[2*i+1])));
            if (k>100) step=fmax(step,fabs(y-last));
            last=y;
            sum+=y*y;
            if (k>=400) {
                power+=y*y;
                a+=y*cos(2*M_PI*n/48);
                b+=y*sin(2*M_PI*n/48);
                n++;
            }
        }
        if (k>100) {
            double db=10*log10(sum/count+1e-20);
            lo=fmin(lo,db); hi=fmax(hi,db);
        }
    }
    double residual=10*log10(fmax(1e-16,1-2*(a*a+b*b)/(n*power)));
    printf("channel=%d stack=%d peak=%.6f rms=%.2f dBFS residual=%.2f dB maxStep=%.5f rmsRange=%.3f dB\n",channel,mode,peak,10*log10(power/n),residual,step,hi-lo);
    assert(peak<=.86 && power>0);
#ifndef BASELINE
    if (mode<2) assert(residual < -65);
    else if (mode==2) assert(step < .16 && hi-lo < 6);
    else if (extreme || mode==5) assert(step < .15 && hi-lo < 4);
    else if (mode==4) assert(step < .02);
#endif
    biquad_equalizer_destroy(e);
}
int main(void) {
    for(int i=0;i<7;i++) probe(i,0);
    probe(3,1);
    probe(6,1);
}
