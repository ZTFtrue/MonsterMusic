#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>

static void drag(int rate) {
    DelayEffect *d = delay_create(rate);
    assert(d);
    float prev = 0, jump = 0;
    for (int i=0; i<rate; i+=37) {
        float l[37],r[37];
        // Reverse phase every 37 frames, faster than the crossfade.
        float time = i < rate/2 || i > 3*rate/4 ? .1f : (i/37)%2 ? .105f : .1f;
        delay_set_params(d,1,time,0,1,rate);
        for (int j=0;j<37;j++) l[j]=r[j]=.5f*sinf(2*M_PI*100*(i+j)/rate);
        delay_process(d,l,r,37);
        for (int j=0;j<37;j++) {
            if (i>rate/3) jump=fmaxf(jump,fabsf(l[j]-prev));
            prev=l[j];
            if (i>.8f*rate) assert(fabsf(l[j]-.5f*sinf(2*M_PI*100*(i+j)/rate)) < .0002f);
        }
    }
    printf("drag rate=%d jump=%g\n",rate,jump);
    assert(jump < 470.f/rate);
    delay_destroy(d);
}

static void tail(int encoding, int gapless) {
    BiquadEqualizer *eq=biquad_equalizer_create(2,1,48000);
    biquad_equalizer_set_delay_params(eq,1,.01f,0,1);
    float f[960];
    int16_t s[960];
    void *pcm=encoding ? (void*)f : (void*)s;
    int frames=0;
    for (int k=0;k<20;k++) {
        for (int i=0;i<960;i++) { f[i]=.25f; s[i]=8192; }
        frames+=biquad_equalizer_process_pcm(eq,pcm,pcm,480,2,encoding,1,0,NULL,0,NULL);
    }
    int n=biquad_equalizer_drain_stream(eq,pcm,2,encoding,1,0,gapless);
    assert(n>1 && n+frames==9600);
    for(int ch=0;ch<2;ch++){
        assert(encoding ? f[ch]>.2f : s[ch]>6500);
        if (gapless) assert(encoding ? f[2*n-2+ch]>.2f : s[2*n-2+ch]>6500);
        else assert(encoding ? f[2*n-2+ch]==0.f : s[2*n-2+ch]==0);
    }
    biquad_equalizer_destroy(eq);
}

static void endpoints(void) {
    DelayEffect *d = delay_create(48000);
    assert(d);
    float l[480] = {0}, r[480] = {0};
    delay_set_params(d,1,.1f,0,1,48000);
    delay_process(d,l,r,1);
    // Old and new taps are well separated and have opposite polarity.
    for (int i=0; i<d->buffer_size; ++i)
        d->buffer_l[i] = d->buffer_r[i] = i < d->buffer_size-7200 ? -.5f : .5f;
    delay_set_params(d,1,.2f,0,1,48000);
    delay_process(d,l,r,480);
    for (int i=0;i<480;i++) {
        assert(l[i] == r[i] && fabsf(l[i]) <= .5f);
        if (i) assert(l[i] <= l[i-1]);
    }
    assert(l[0] == .5f && l[384] == -.5f);
    assert(l[0]-l[1] < .00003f && l[383]-l[384] < .00003f);
    delay_destroy(d);
}

// The next target arrives during a fade. Splitting at the fade boundary
// must give the same output as rendering the entire remainder in one call.
static void queued_target(int split) {
    DelayEffect *d = delay_create(48000);
    assert(d);
    float l[1024] = {0}, r[1024] = {0};
    delay_set_params(d,1,.1f,0,1,48000);
    delay_process(d,l,r,1);
    for (int i=0;i<d->buffer_size;i++)
        d->buffer_l[i] = d->buffer_r[i] = i < d->buffer_size-12000 ? -.5f : .5f;
    delay_set_params(d,1,.2f,0,1,48000);
    delay_process(d,l,r,100);
    delay_set_params(d,1,.3f,0,1,48000);
    if (split) delay_process(d,l,r,split);
    delay_process(d,l+split,r+split,1024-split);
    assert(d->active_time == .3f && !d->tap_remaining);
    for (int i=0;i<1024;i++) {
        float t = fminf(1.f,fmaxf(0.f,(i-284)/384.f));
        float expected = .5f - t*t*(3.f-2.f*t);
        assert(fabsf(l[i]-expected)<1e-6f && fabsf(r[i]-expected)<1e-6f);
    }
    delay_destroy(d);
}

// A 3 ms step moves one half cycle on a 144-frame alternating signal.
// Choose a shared duration for both channels, including across ring wrap.
static void adaptive_drag(int opposite, int wrap) {
    DelayEffect *d = delay_create(48000);
    assert(d);
    float l[512] = {0}, r[512] = {0};
    delay_set_params(d,1,.1f,0,1,48000);
    delay_process(d,l,r,1);
    d->write_pos = wrap ? d->buffer_size-73 : 12000;
    for (int i=0; i<d->buffer_size; ++i) {
        float x = opposite && (i/144)%2 ? -.5f : .5f;
        d->buffer_l[i] = x;
        d->buffer_r[i] = -x;
    }
    delay_set_params(d,1,.103f,0,1,48000);
    delay_process(d,l,r,37);
    assert(d->tap_length == (opposite ? 384 : 240));
    delay_process(d,l+37,r+37,475);
    assert(!d->tap_remaining && d->active_time == .103f);
    for (int i=0; i<512; ++i) {
        assert(fabsf(l[i]) <= .500001f && fabsf(r[i]) <= .500001f);
        if (!opposite) assert(l[i] == .5f && r[i] == -.5f);
    }
    delay_destroy(d);
}

// Single-frame calls force scalar interpolation. Compare contiguous NEON
// runs at the minimum delay, through ring wrap and queued slider changes.
static void delay_blocks(int rate) {
    DelayEffect *a=delay_create(rate), *b=delay_create(rate);
    assert(a && b);
    float l[1024], r[1024], x[1024], y[1024];
    const int sizes[] = {1024, 13, 127, 480, 1, 63, 512};
    unsigned seed = 123;
    for (int frame=0,k=0; frame<3*rate; ++k) {
        int n=sizes[k%7];
        float time = .01f + (k%5)*.001f + .25f*(k%4)/rate;
        delay_set_params(a,1,time,.8f,.65f,rate);
        delay_set_params(b,1,time,.8f,.65f,rate);
        for (int i=0;i<n;++i) {
            seed=1664525u*seed+1013904223u;
            x[i]=l[i]=(seed>>8)/16777216.f-.5f;
            y[i]=r[i]=.3f*sinf(.03f*(frame+i));
            delay_process(b,x+i,y+i,1);
        }
        delay_process(a,l,r,n);
        for (int i=0;i<n;++i) {
            assert(fabsf(x[i]-l[i]) < 2.e-5f);
            assert(fabsf(y[i]-r[i]) < 2.e-5f);
        }
        frame+=n;
    }
    delay_destroy(a);
    delay_destroy(b);
}

static void mono_delay(int safe) {
    BiquadEqualizer *eq = biquad_equalizer_create(1,32,48000);
    assert(eq);
    eq->safe_effects = safe;
    eq->force_limit = 1;
    biquad_equalizer_set_delay_params(eq,1,.125f,.5f,.5f);
    int frame = 0;
    for (int pos=0; pos<20000; pos+=127) {
        float pcm[127] = {0};
        if (pos<=4800 && pos+127>4800) pcm[4800-pos] = .25f;
        int n = biquad_equalizer_process_pcm(eq,pcm,pcm,127,1,1,0,0,NULL,0,NULL);
        for (int i=0; i<n; ++i,++frame) {
            int t = frame-4800;
            float expected = (t==0 || t==6000) ? .125f : t==12000 ? .0625f : 0.f;
            assert(fabsf(pcm[i]-expected)<.0001f);
        }
    }
    assert(frame>18720);
    biquad_equalizer_destroy(eq);
}

static void invalid_delay_mix(void) {
    DelayEffect *d = delay_create(48000);
    assert(d);
    delay_set_params(d,1,.125f,.5f,.25f,48000);
    delay_set_params(d,1,.125f,.5f,NAN,48000);
    float x = .5f;
    delay_process(d,&x,&x,1);
    assert(x == .375f);
    delay_destroy(d);
}

// Check both the delay centroid and the spectrum of repeated fractional
// echoes. Subtract the intended feedback decay from the measurement.
static void fractional_echo(int rate, float fraction) {
    const int base = rate/10;
    DelayEffect *d = delay_create(rate);
    assert(d);
    delay_set_params(d,1,(base+fraction)/rate,.8f,1.f,rate);
    float l[257],r[257];
    double sum[5]={0}, moment[5]={0}, real[5]={0}, imag[5]={0};
    for (int pos=0; pos<5*base+32; pos+=257) {
        for (int i=0;i<257;i++) l[i]=r[i]=pos+i==0 ? .25f : 0.f;
        delay_process(d,l,r,257);
        for (int i=0;i<257;i++) {
            int frame=pos+i, k=(frame+base/2)/base;
            if (k<1 || k>5) continue;
            int t=frame-k*base;
            assert(isfinite(l[i]));
            if (abs(t)>20) { assert(fabsf(l[i])<1.e-6f); continue; }
            sum[k-1]+=l[i];
            moment[k-1]+=t*l[i];
            real[k-1]+=l[i]*cos(2*M_PI*t/3);
            imag[k-1]+=l[i]*sin(2*M_PI*t/3);
        }
    }
    for (int k=0;k<5;k++) {
        double expected=.25*pow(.8,k);
        assert(fabs(sum[k]-expected)<1.e-5);
        assert(fabs(moment[k]/sum[k]-(k+1)*fraction)<.015);
        double rel=hypot(real[k],imag[k])/expected;
        assert(rel>=pow(.687,k+1) && rel<1.0001);
    }
    delay_destroy(d);
}

int main(void) {
    const int rates[]={44100,48000,96000,192000};
    for (int i=0;i<4;i++) for (int j=0;j<4;j++)
        fractional_echo(rates[i],.25f*j);
    mono_delay(0); mono_delay(1);
    invalid_delay_mix();
    delay_blocks(8000); delay_blocks(44100); delay_blocks(48000); delay_blocks(192000);
    adaptive_drag(0,0); adaptive_drag(1,0);
    adaptive_drag(0,1); adaptive_drag(1,1);
    queued_target(0);
    queued_target(284);
    queued_target(320);
    endpoints();
    drag(8000); drag(44100); drag(48000); drag(192000);
    tail(0,0); tail(1,0); tail(0,1); tail(1,1);
}
