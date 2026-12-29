#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>

// Keep the original 48/96 kHz probe (one cycle every 48 frames), but
// measure actual 10 ms windows per channel, independent of callback size.
static void probe(int rate, int block) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,rate);
    assert(e);
    e->safe_effects=e->force_limit=1;
    const int hz[]={60,170,310,600,1000,3000,6000,12000,14000,16000};
    const int db[]={4,0,-2,0,3,0,0,1,0,0};
    for (int i=0;i<10;i++)
        biquad_equalizer_configure_band(e,-1,i,BIQUAD_PEAK,hz[i],rate,3.2f,db[i]);
    biquad_equalizer_set_bass_boost_params(e,1,.4f);
    biquad_equalizer_set_polyphony_params(e,1,-12,0,.35f);
    biquad_equalizer_set_flanger_params(e,1,.5f,.7f,.5f,.5f);
    biquad_equalizer_set_chorus_params(e,1,1.5f,.5f,.5f);
    double lo[2]={1e9,1e9}, hi[2]={0}, power[2]={0};
    int window=rate/100, frame=0;
    for (int pos=0; pos<144000; pos+=block) {
        float x[960];
        for (int i=0;i<block;i++) {
            double phase=2*M_PI*((pos+i)%48)/48;
            x[2*i]=.78*sin(phase+.7);
            x[2*i+1]=.78*sin(phase+.3);
        }
        int n=biquad_equalizer_process_pcm(e,x,x,block,2,1,1,0,NULL,0,NULL);
        for (int i=0;i<n;i++,frame++) {
            for (int ch=0;ch<2;ch++) {
                double sample=x[2*i+ch];
                assert(isfinite(sample) && fabs(sample)<=.851);
                if (frame<48000) continue;
                power[ch]+=sample*sample;
                if ((frame+1)%window==0) {
                    lo[ch]=fmin(lo[ch],power[ch]);
                    hi[ch]=fmax(hi[ch],power[ch]);
                    power[ch]=0;
                }
            }
        }
    }
    assert(frame>140000 && e->wet[CHORUS]==.5f && e->wet[FLANGER]==.5f);
    assert(e->wet[POLY]==.35f);
    for (int ch=0;ch<2;ch++) {
        double range=10*log10(hi[ch]/lo[ch]);
        printf("10ms rate=%d block=%d ch=%d range=%.3f dB\n",rate,block,ch,range);
        assert(lo[ch]>0 && range<4);
    }
    biquad_equalizer_destroy(e);
}

int main(void) {
    probe(48000,480);
    probe(48000,127);
    probe(96000,480);
    probe(96000,127);
}
