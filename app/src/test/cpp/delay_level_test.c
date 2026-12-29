#include "biquad_filter.h"
#include <assert.h>
#include <stdio.h>
#include <math.h>

static void check(int safe, int stacked, float mix, float feedback) {
    BiquadEqualizer *eq = biquad_equalizer_create(2,32,48000);
    eq->safe_effects = safe;
    eq->force_limit = 1;
    biquad_equalizer_set_delay_params(eq,1,.35f,feedback,mix);
    // Keep the other stages enabled with small returns so their tails
    // cannot be mistaken for the delay tap.
    if (stacked) {
        biquad_equalizer_set_reverb_params(eq,1,.3,.5,.02);
        biquad_equalizer_set_chorus_params(eq,1,.5,.2,.02);
    }
    int frame=0;
    float dry=0, first=0, repeat=0, right=0;
    for (int pos=0;pos<42000;pos+=127) {
        float block[254]={0};
        if (pos<=4800 && pos+127>4800)
            block[2*(4800-pos)]=block[2*(4800-pos)+1]=.25f;
        int n=biquad_equalizer_process_pcm(eq,block,block,127,2,1,0,0,NULL,0,NULL);
        for(int i=0;i<n;i++,frame++) {
            int t=frame-4800;
            if(t==0) dry=block[2*i];
            if(t==16800) first=block[2*i];
            if(t==17760) right=block[2*i+1];
            if(t==33600) repeat=block[2*i];
        }
    }
    printf("safe=%d stacked=%d mix=%.2f fb=%.2f dry=%.6f first=%.6f right=%.6f first/dry=%.2f dB\n",
           safe,stacked,mix,feedback,dry,first,right,20*log10f(fmaxf(first,1e-12f)/dry));
    if (mix==.5f) {
        assert(fabsf(first/dry-1.f)<.001f);
        assert(fabsf(right/dry-1.f)<.001f);
    }
    if(safe && mix==.4f) {
        assert(first/dry > (stacked ? .55f : .65f));
        assert(fabsf(right-first)<.0001f);
    }
    if(!stacked && first>0) assert(fabsf(repeat/first-feedback)<.0001f);
    if(!safe) assert(fabsf(first-.25f*mix)<.00001f);
    if(mix==0) assert(first==0 && right==0);
    biquad_equalizer_destroy(eq);
}
int main(void) {
    check(1,0,.4,.4); check(1,1,.4,.4); check(1,0,1,.85);
    check(1,0,.5,.4); check(1,1,.5,.5);
    check(1,0,0,.4); check(0,0,.4,.4);
}
