#include "biquad_filter.h"
#include <assert.h>
#include <stddef.h>
#include <math.h>

// The other channel of the reference is a low-level alternating signal.
// Its second differences force full FIR detection, but its own reconstructed
// peaks are below the threshold. Both signal channels must remain identical.
static void compare_paths(int rate, int frames, int signal) {
    BiquadEqualizer *fast = biquad_equalizer_create(2,10,rate);
    BiquadEqualizer *full = biquad_equalizer_create(2,10,rate);
    fast->fade_in_pos = fast->fade_in_total;
    full->fade_in_pos = full->fade_in_total;
    float a[8192], b[8192];
    int written = 0, pos = 0;
    unsigned random=12345;
    while (pos < 24000) {
        int n = frames < 24000-pos ? frames : 24000-pos;
        for (int i=0; i<n; i++) {
            int t = pos+i;
            float v = .62f*sinf(.037f*t);
            if (t >= 3000 && t < 4200) v = .23f*cosf(2.2f*t);
            if (t >= 4200 && t < 4800) v = .84999f;
            if (t >= 6143 && t < 6160) v = (t%4 < 2 ? .7f : -.7f);
            if (t==12287 || t==23999) v = 1.7f;
            // Place isolated near-ceiling peaks on both sides of the
            // detector block edge, with other windows far below ceiling.
            if (signal && t>12500) {
                random=random*1664525u+1013904223u;
                v=((random>>8)/8388608.f-1.f)*.065f;
                if ((t&127)==127 || (t&127)==0) v+=.82f;
            }
            a[2*i+signal] = b[2*i+signal] = v;
            a[2*i+1-signal] = 0;
            b[2*i+1-signal] = t%2 ? .32f : -.32f;
        }
        int na = biquad_equalizer_process_pcm(fast,a,a,n,2,1,1,0,NULL,0,NULL);
        int nb = biquad_equalizer_process_pcm(full,b,b,n,2,1,1,0,NULL,0,NULL);
        assert(na == nb);
        for (int i=0; i<na; i++) assert(a[2*i+signal] == b[2*i+signal]);
        assert(fast->limiter_envelope == full->limiter_envelope);
        written += na;
        pos += n;
    }
    int na = biquad_equalizer_drain(fast,a,2,1,1,0);
    int nb = biquad_equalizer_drain(full,b,2,1,1,0);
    assert(na == nb && written+na == pos);
    for (int i=0; i<na; i++) assert(a[2*i+signal] == b[2*i+signal]);
    biquad_equalizer_destroy(full);
    biquad_equalizer_destroy(fast);
}

int main(void) {
    for(int ch=0;ch<2;ch++) {
        compare_paths(8000,1,ch);
        compare_paths(44100,127,ch);
        compare_paths(48000,128,ch);
        compare_paths(96000,257,ch);
        compare_paths(192000,4096,ch);
    }
}
