#include "effects_dsp.h"
#include <assert.h>
#include <stdio.h>

// Single-frame calls always exercise the scalar path. Uneven blocks
// cross both delay rings, the LFO wrap and feedback ramps repeatedly.
static void check(int rate) {
    ChorusEffect *a=chorus_create(rate), *b=chorus_create(rate);
    FlangerEffect *c=flanger_create(rate), *d=flanger_create(rate);
    assert(a && b && c && d);
    chorus_set_params(a,1,5,1,1,rate);
    chorus_set_params(b,1,5,1,1,rate);
    flanger_set_params(c,1,3,1,.8f,.7f,rate);
    flanger_set_params(d,1,3,1,.8f,.7f,rate);
    double power=0,err=0;
    const int sizes[]={4,7,127,128,479,480,1};
    unsigned state=3;
    for (int frame=0,k=0;frame<rate;k++) {
        int n=sizes[k%7];
        float l[480],r[480],x[480],y[480];
        if (k==14) {
            flanger_set_params(c,1,3,1,-.7f,.7f,rate);
            flanger_set_params(d,1,3,1,-.7f,.7f,rate);
        }
        for (int i=0;i<n;i++,frame++) {
            state=state*1664525u+1013904223u;
            x[i]=l[i]=(state>>8)/16777216.f-.5f;
            y[i]=r[i]=.25f*sinf(.12f*frame);
            chorus_process(b,x+i,y+i,1);
            flanger_process(d,x+i,y+i,1);
        }
        chorus_process(a,l,r,n);
        flanger_process(c,l,r,n);
        assert(a->write_pos==b->write_pos && c->write_pos==d->write_pos);
        assert(a->lfo_phase==b->lfo_phase && c->lfo_phase==d->lfo_phase);
        for(int i=0;i<n;i++) {
            assert(isfinite(l[i]) && isfinite(r[i]));
            double dl=l[i]-x[i],dr=r[i]-y[i];
            err+=dl*dl+dr*dr;
            power+=x[i]*x[i]+y[i]*y[i];
        }
    }
    printf("modulation %d Hz relative error %.2f dB\n",rate,10*log10(fmax(err/power,1e-20)));
    assert(power>0 && err<power*1e-6);
    chorus_destroy(a); chorus_destroy(b);
    flanger_destroy(c); flanger_destroy(d);
}

// Mono is passed in place. The quadrature channel must not overwrite
// the primary tap. One-frame stereo calls provide the scalar reference.
static void mono(int sr, int effect) {
    ChorusEffect *c[2];
    FlangerEffect *f[2];
    PolyphonyEffect *p[2];
    for (int j=0;j<2;j++) {
        c[j]=chorus_create(sr); f[j]=flanger_create(sr); p[j]=polyphony_create(sr);
        chorus_set_params(c[j],1,1.5f,.8f,1,sr);
        flanger_set_params(f[j],1,.6f,1,.8f,1,sr);
        polyphony_set_params(p[j],1,7,4,1,sr);
    }
    double err=0, power=0;
    for (int i=0;i<sr;i++) {
        float x=.2f*sinf(2*M_PI*997*i/sr), l=x, r=x;
        if (effect==0) {
            chorus_process(c[0],&x,&x,1);
            chorus_process(c[1],&l,&r,1);
        } else if (effect==1) {
            flanger_process(f[0],&x,&x,1);
            flanger_process(f[1],&l,&r,1);
        } else {
            polyphony_process(p[0],&x,&x,1);
            polyphony_process(p[1],&l,&r,1);
        }
        err+=(x-l)*(x-l);
        power+=l*l;
    }
    printf("mono %d %d relative RMS error %.9g\n",sr,effect,sqrt(err/power));
    assert(power>0 && err<power*1.e-10);
    for (int j=0;j<2;j++) {
        chorus_destroy(c[j]); flanger_destroy(f[j]); polyphony_destroy(p[j]);
    }
}

static void invalid_controls(void) {
    ChorusEffect *c=chorus_create(48000);
    FlangerEffect *f=flanger_create(48000);
    PolyphonyEffect *p=polyphony_create(48000);
    chorus_set_params(c,1,2,.25f,.5f,48000);
    flanger_set_params(f,1,2,.25f,.4f,.5f,48000);
    polyphony_set_params(p,1,7,4,.5f,48000);
    chorus_set_params(c,1,NAN,NAN,NAN,INFINITY);
    flanger_set_params(f,1,NAN,NAN,.4f,NAN,INFINITY);
    polyphony_set_params(p,1,7,NAN,NAN,INFINITY);
    assert(c->rate==2 && c->depth==.25f && c->mix==.5f && c->sample_rate==48000);
    assert(f->rate==2 && f->depth==.25f && f->mix==.5f && f->sample_rate==48000);
    assert(p->detune_cents==4 && p->mix==.5f && p->sample_rate==48000);
    chorus_destroy(c); flanger_destroy(f); polyphony_destroy(p);
}

int main(void) {
    invalid_controls();
    int rates[]={44100,48000,96000,192000};
    for (int i=0;i<4;i++) for (int j=0;j<3;j++) mono(rates[i],j);

    check(8000); check(44100); check(48000); check(96000); check(192000);
}
