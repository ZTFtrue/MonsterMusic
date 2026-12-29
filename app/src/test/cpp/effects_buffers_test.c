#include "effects_dsp.h"
#include <assert.h>
#include <stdio.h>

// Evaluate the Lagrange basis independently of the DSP coefficient formulas.
static double impulse(int frame, double samples) {
    int base = (int)floor(samples);
    int point = frame-base;
    if (point < -1 || point > 2) return 0;
    double weight = 1;
    for (int j=-1; j<=2; j++)
        if (point!=j) weight *= (samples-base-j)/(point-j);
    return weight;
}

// Inject once on either side of a ring wrap, verify both taps independently.
static void check_delay(int rate, float seconds, float offset) {
    DelayEffect *d = delay_create(rate);
    assert(d);
    delay_set_params(d,1,seconds,0,1,rate);
    d->stereo_offset = offset;
    const float taps[] = { seconds*rate,(seconds+offset)*rate };
    const int start = d->buffer_size-37;
    const int end = start+d->buffer_size+100;
    for (int i=0; i<end; i+=127) {
        float x[2][127] = {{0}};
        for (int j=0;j<127;j++) {
            int t=i+j-start;
            if (t==0 || t==83) x[0][j]=x[1][j]=.5f;
        }
        delay_process(d,x[0],x[1],127);
        for (int ch=0;ch<2;ch++) {
            for (int j=0;j<127;j++) {
                int t=i+j-start;
                // The two maximum-delay settings are integer sample counts.
                double time=seconds==2.f ? round(taps[ch]) : taps[ch];
                double expected=.5*(impulse(t,time)+impulse(t-83,time));
                assert(fabs(x[ch][j]-expected)<1e-6);
            }
        }
    }
    delay_destroy(d);
}
int main(void) {
    const int rates[] = {8000,44100,48000,96000,192000};
    for (int i=0;i<5;i++) {
        check_delay(rates[i],2.f,.02f);
        check_delay(rates[i],2.f,.2f);
        check_delay(rates[i],.123456f,.02f);
    }
    puts("delay wrap: 15 cases passed");
}
