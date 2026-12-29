#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>

// Estimate tap levels during continuous playback, across arbitrary blocks.
// The limiter withholds its initial frames, so output indices align with input.
static void probe(int stacked, float level, float mix, float feedback) {
    BiquadEqualizer *e = biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects = e->force_limit = 1;
    biquad_equalizer_set_delay_params(e,1,.35f,feedback,mix);
    if (stacked) biquad_equalizer_set_polyphony_params(e,1,-12,0,.35f);
    static float source[240000];
    unsigned seed = 17;
    double direct=0, first=0, second=0, peak=0;
    int frame=0;
    for (int pos=0;pos<240000;) {
        float block[514];
        int count=240000-pos;
        if (count>257) count=257;
        for (int i=0;i<count;i++) {
            seed=1664525u*seed+1013904223u;
            float v=level*((seed>>8)/8388608.f-1.f);
            block[2*i]=block[2*i+1]=source[pos+i]=v;
        }
        pos+=count;
        int n=biquad_equalizer_process_pcm(e,block,block,count,2,1,0,0,NULL,0,NULL);
        for (int i=0;i<n;i++,frame++) {
            double y=block[2*i];
            assert(isfinite(y) && isfinite(block[2*i+1]));
            peak=fmax(peak,fmax(fabs(y),fabs(block[2*i+1])));
            if (frame<96000) continue;
            direct+=y*source[frame];
            first+=y*source[frame-16800];
            second+=y*source[frame-33600];
        }
    }
    printf("continuous stack=%d level=%.2f first/dry=%.2f dB decay=%.3f peak=%.6f\n",
           stacked,level,20*log10(first/direct),second/first,peak);
    assert(direct>0 && peak<=.851);
    assert(fabs(second/first-feedback)<.04);
    if (feedback>.5f) assert(fabs(first/direct-1.)<.04);
    else assert(fabs(first/direct-mix/(1.-mix))<.025);
    biquad_equalizer_destroy(e);
}
int main(void) {
    probe(0,.2f,.4f,.4f); probe(0,.2f,.5f,.4f);
    probe(1,.2f,.4f,.4f); probe(1,.2f,.5f,.4f);
    probe(0,.98f,.4f,.4f); probe(0,.98f,.5f,.4f);
    probe(1,.98f,.4f,.4f); probe(1,.98f,.5f,.4f);
    probe(0,.2f,.5f,.85f); probe(0,.98f,.5f,.85f);
}
