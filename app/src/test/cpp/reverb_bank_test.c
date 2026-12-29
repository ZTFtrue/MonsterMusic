#include "effects_dsp.h"
#include <assert.h>
#include <stdio.h>

// Compare tiled stereo processing against one frame at a time. Vary
// callback sizes so both paths share filter state across ring wraps.
static void check(int rate) {
    ReverbEffect *a=reverb_create(rate), *b=reverb_create(rate);
    assert(a && b);
    reverb_set_params(a,1,.94f,.6f,1.f,rate);
    reverb_set_params(b,1,.94f,.6f,1.f,rate);
    const int sizes[]={1,16,127,128,129,255,480,7};
    double signal=0, error=0, peak=0;
    unsigned state=1234;
    int frame=0;
    for (int block=0;frame<rate*2;block++) {
        int n=sizes[block%8];
        float l[480],r[480],x[480],y[480];
        for (int i=0;i<n;i++,frame++) {
            state=state*1664525u+1013904223u;
            l[i]=x[i]=frame<rate ? (state>>8)/16777216.f-.5f : 0.f;
            r[i]=y[i]=frame<rate ? .35f*sinf(frame*.07f) : 0.f;
            reverb_process(b,x+i,y+i,1);
        }
        reverb_process(a,l,r,n);
        for (int i=0;i<n;i++) {
            assert(isfinite(l[i]) && isfinite(r[i]));
            double dl=l[i]-x[i], dr=r[i]-y[i];
            signal+=x[i]*x[i]+y[i]*y[i];
            error+=dl*dl+dr*dr;
            peak=fmax(peak,fmax(fabs(dl),fabs(dr)));
        }
    }
    printf("reverb %d Hz peak error %.8g relative error %.2f dB\n",
           rate,peak,10*log10(fmax(error/signal,1e-20)));
    assert(signal>0 && error<signal*1e-9 && peak<1e-4);
    reverb_destroy(a);
    reverb_destroy(b);
}

int main(void) {
    check(8000);
    check(44100);
    check(48000);
    check(96000);
    check(192000);
}
