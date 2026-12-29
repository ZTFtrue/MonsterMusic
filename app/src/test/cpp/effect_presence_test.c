#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>

// Project the output onto the aligned dry noise. The remainder includes
// the intended modulation and tails, so this measures presence, not THD.
static double measure(int stage, int neutral) {
    BiquadEqualizer *e = biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects = e->force_limit = 1;
    biquad_equalizer_set_echo_params(e,.2f,neutral ? 0 : .5f,1,48000);
    biquad_equalizer_set_reverb_params(e,stage==REVERB,.5,.5,.3);
    biquad_equalizer_set_chorus_params(e,stage==CHORUS,1.5,.5,.5);
    biquad_equalizer_set_flanger_params(e,stage==FLANGER,.5,.7,.5,.5);
    biquad_equalizer_set_polyphony_params(e,stage==POLY || neutral,neutral ? 0 : 7,0,.5);
    static float dry[96000];
    unsigned seed = 42;
    double xx=0, xy=0, yy=0;
    int frame=0;
    for (int pos=0; pos<96000; pos+=480) {
        float x[960];
        for (int i=0; i<480; i++) {
            seed = seed*1664525u + 1013904223u;
            x[2*i]=x[2*i+1]=dry[pos+i]=.2f*((seed>>8)/16777216.f-.5f);
        }
        int n=biquad_equalizer_process_pcm(e,x,x,480,2,1,0,stage==ECHO || neutral,NULL,0,NULL);
        for (int i=0; i<n; i++,frame++) {
            assert(isfinite(x[2*i]) && fabsf(x[2*i])<=.851f);
            if (frame<48000) continue;
            double a=dry[frame], b=x[2*i];
            xx+=a*a;
            xy+=a*b;
            yy+=b*b;
        }
    }
    biquad_equalizer_destroy(e);
    assert(xx>0 && xy>.45*xx);
    return 10*log10((yy*xx-xy*xy)/(xy*xy));
}

int main(void) {
    double chorus=measure(CHORUS,0), neutral=measure(CHORUS,1);
    double flange=measure(FLANGER,0), room=measure(REVERB,0);
    double echo=measure(ECHO,0), harmony=measure(POLY,0);
    printf("return/dry dB chorus %.2f neutral %.2f flange %.2f room %.2f echo %.2f harmony %.2f\n",
           chorus,neutral,flange,room,echo,harmony);
    assert(fabs(chorus-neutral)<.01);
    // Golden levels from the original c0fdef6 processors, same noise seed.
    assert(fabs(chorus+1.76)<.15 && fabs(flange+.78)<.15);
    assert(fabs(room+12.91)<.15 && fabs(echo+4.75)<.15 && fabs(harmony+3.57)<.15);
}
