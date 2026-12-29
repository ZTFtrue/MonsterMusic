#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>

// A fresh pulse cannot reach any of the three delayed paths immediately.
// Its direct amplitude therefore measures the actual dry coefficient.
static void ratio(int stage, float mix) {
    BiquadEqualizer *e = biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects = e->force_limit = 1;
    biquad_equalizer_set_chorus_params(e,stage==CHORUS,1.5,.5,mix);
    biquad_equalizer_set_flanger_params(e,stage==FLANGER,.5,.7,.5,mix);
    biquad_equalizer_set_polyphony_params(e,stage==POLY,-12,0,mix);
    int frame=0;
    double dry=-1;
    for (int pos=0;pos<12000;pos+=127) {
        float x[254]={0};
        if (pos<=9600 && pos+127>9600)
            x[2*(9600-pos)]=x[2*(9600-pos)+1]=.25f;
        int n=biquad_equalizer_process_pcm(e,x,x,127,2,1,0,0,NULL,0,NULL);
        for (int i=0;i<n;i++,frame++) {
            if (frame==9600) dry=4*x[2*i];
        }
    }
    assert(fabs(dry-(1-mix))<.001);
    assert(fabs(e->wet[stage]-mix)<.001);
    biquad_equalizer_destroy(e);
}

int main(void) {
    for (int k=0;k<=4;k++) {
        ratio(CHORUS,k*.25f);
        ratio(FLANGER,k*.25f);
        ratio(POLY,k*.25f);
    }
    puts("15 dry/wet positions passed");
}
