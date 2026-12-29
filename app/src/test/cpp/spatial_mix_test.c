#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>

// Neither stereo width nor adding other time effects should move the
// mix controls. Drive them while audio is running, across odd blocks.
static void verify(float mix, int channels) {
    BiquadEqualizer *e=biquad_equalizer_create(channels,32,48000);
    assert(e);
    e->safe_effects=e->force_limit=1;
    biquad_equalizer_set_chorus_params(e,1,1.5f,.5f,mix);
    biquad_equalizer_set_flanger_params(e,1,.5f,.7f,.5f,mix);
    biquad_equalizer_set_polyphony_params(e,1,-12,0,.35f);
    float peak=0;
    double reference_db=0;
    for (int pass=0;pass<5;pass++) {
        float width=pass==1 ? .45f : 1.f;
        biquad_equalizer_set_virtualizer_params(e,pass!=0 && pass!=4,width);
        biquad_equalizer_set_delay_params(e,pass>=3,.35f,.4f,mix);
        biquad_equalizer_set_reverb_params(e,pass>=3,.5f,.5f,mix==.5f ? .3f : mix);
        biquad_equalizer_set_echo_params(e,.2f,.5f,1,48000);
        double energy=0;
        int samples=0;
        for (int k=0;k<160;k++) {
            float x[254];
            for (int i=0;i<127;i++) {
                double time=((pass*160+k)*127+i)/48000.;
                for (int c=0;c<channels;c++)
                    x[i*channels+c]=.4*sin(2*M_PI*60*time)+.4*sin(2*M_PI*1000*time+.3*c);
            }
            int n=biquad_equalizer_process_pcm(e,x,x,127,channels,1,0,pass>=3,NULL,0,NULL);
            for (int i=0;i<n*channels;i++) {
                assert(isfinite(x[i]));
                peak=fmaxf(peak,fabsf(x[i]));
                if (k>=80) { energy+=x[i]*x[i]; ++samples; }
            }
        }
        if (channels==2 && mix==.5f) {
            printf("pass=%d C/F/P=%.3f/%.3f/%.3f delay=%.3f reverb=%.3f echo=%.3f peak=%.4f\n",
                   pass,e->wet[CHORUS],e->wet[FLANGER],e->wet[POLY],e->wet[DELAY],
                   e->wet[REVERB],e->channel_delays[0].return_gain,peak);
            assert(samples>0);
            double db=10*log10(energy/samples);
            if (pass==2) reference_db=db;
            if (pass==3) assert(fabs(db-reference_db)<2.0);
        }
        assert(fabsf(e->wet[CHORUS]-mix)<.001f);
        assert(fabsf(e->wet[FLANGER]-mix)<.001f);
        assert(fabsf(e->wet[POLY]-.35f)<.001f);
        if (pass>=3) {
            assert(fabsf(e->wet[DELAY]-mix)<.001f);
            assert(fabsf(e->channel_delays[0].return_gain-.5f)<.001f);
            float w=e->wet[REVERB];
            float r=mix==.5f ? .3f : mix;
            assert(fabsf(w-r/hypotf(r,1.f-r))<.001f);
        }
    }
    assert(peak>0 && peak<=.851f);
    biquad_equalizer_destroy(e);
}

static void tiny_blocks(void) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,192000);
    assert(e);
    e->safe_effects=e->force_limit=1;
    for (int on=1;on>=0;--on) {
        biquad_equalizer_set_reverb_params(e,on,.5f,.5f,1.f);
        for (int i=0;i<16000;i++) {
            float x[2]={.1f,.1f};
            biquad_equalizer_process_pcm(e,x,x,1,2,1,0,0,NULL,0,NULL);
            assert(isfinite(x[0]) && isfinite(x[1]));
        }
        assert(e->wet[REVERB]==(float)on);
    }
    biquad_equalizer_destroy(e);
}

// Makeup must taper at both ends, retain full-wet controls and clear
// its history on seek. Use an uneven block size and a charged delay.
static void program_level(void) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects=e->force_limit=1;
    biquad_equalizer_set_chorus_params(e,1,1.4f,1,1);
    biquad_equalizer_set_flanger_params(e,1,.6f,1,.8f,1);
    biquad_equalizer_set_delay_params(e,1,.12f,.8f,1);
    biquad_equalizer_set_reverb_params(e,1,.5f,.5f,1);
    const float levels[]={.08f,.3f,.85f,0.f};
    int frame=0;
    for (int k=0;k<4;k++) {
        for (int j=0;j<580;j++) {
            float x[514];
            for(int i=0;i<257;i++,frame++)
                x[2*i]=x[2*i+1]=levels[k]*sinf(frame*.07f);
            int n=biquad_equalizer_process_pcm(e,x,x,257,2,1,0,0,NULL,0,NULL);
            for(int i=0;i<2*n;i++) assert(isfinite(x[i]) && fabsf(x[i])<=.851f);
        }
        assert(e->wet[CHORUS]==1.f && e->wet[FLANGER]==1.f && e->wet[REVERB]==1.f);
        assert(e->stack_lift<=.576f);
        if (k==0) assert(e->stack_lift<=.301f);
        if (k==1) assert(e->stack_lift>.5f);
        if (k>=2) assert(e->stack_lift<.01f);
    }
    biquad_equalizer_reset(e);
    assert(e->stack_program==0.f && e->stack_lift==0.f);
    biquad_equalizer_destroy(e);
}

static void phase_check(int rate) {
    Virtualizer3D *v=virtualizer_create(rate);
    virtualizer_set_params(v,1,1,rate);
    float l[127],r[127];
    double diff=0, mid=0, side=0;
    for(int j=0;j<rate;j+=127) {
        for(int i=0;i<127;++i) {
            float m=.08f*sinf(2*M_PI*997*(i+j)/rate);
            float s=.06f*sinf(2*M_PI*2039*(i+j)/rate);
            l[i]=m+s;
            r[i]=m-s;
        }
        virtualizer_process(v,l,r,127);
        float old[127];
        for(int i=0;i<127;i++) old[i]=l[i]-r[i];
        virtualizer_protect(v,l,r,127);
        if (j>rate/2) for(int i=0;i<127;i++) {
            float a=l[i]+r[i], b=l[i]-r[i];
            diff+=(b-old[i])*(b-old[i]);
            mid+=a*a;
            side+=b*b;
        }
    }
    printf("phase %d mid/side %.3f dB residual %.2f dB\n",rate,10*log10(mid/side),10*log10(diff/side));
    assert(diff<1.e-11*side && mid>.9*side && v->lift>0.f);
    virtualizer_set_params(v,0,1,rate);
    for(int i=0;i<rate/30;i++) {
        float a=.1f,b=.1f;
        virtualizer_protect(v,&a,&b,1);
        assert(a==b);
    }
    assert(v->lift==0);
    virtualizer_reset(v);
    assert(v->mid_power==0 && v->side_power==0 && v->increment==0);
    virtualizer_set_params(v,1,1,rate);
    for (int j=0;j<rate/4;j++) {
        float a=.1f,b=-a;
        virtualizer_process(v,&a,&b,1);
        virtualizer_protect(v,&a,&b,1);
        assert(a==-b && !v->lift);
    }
    virtualizer_destroy(v);
}

// Single samples take the scalar path, including at the delay wrap.
static void spatial_blocks(int rate) {
    Virtualizer3D *a=virtualizer_create(rate), *b=virtualizer_create(rate);
    assert(a && b);
    virtualizer_set_params(a,1,1,rate);
    virtualizer_set_params(b,1,1,rate);
    double power=0, error=0;
    for (int t=0;t<rate;t+=127) {
        float x[127], y[127], l[127], r[127];
        for (int i=0;i<127;i++) {
            x[i]=l[i]=.15f*sinf(.07f*(t+i))+.1f*sinf(.003f*(t+i));
            y[i]=r[i]=.18f*cosf(.11f*(t+i));
            virtualizer_process(a,l+i,r+i,1);
        }
        virtualizer_process(b,x,y,127);
        for (int i=0;i<127;i++) {
            double dl=l[i]-x[i], dr=r[i]-y[i];
            power+=l[i]*l[i]+r[i]*r[i];
            error+=dl*dl+dr*dr;
        }
    }
    printf("spatial %d relative RMS error %.8g\n",rate,sqrt(error/power));
    assert(power>0 && error<1e-9*power);
    virtualizer_destroy(a);
    virtualizer_destroy(b);
}

int main(void) {
    spatial_blocks(44100); spatial_blocks(48000); spatial_blocks(96000); spatial_blocks(192000);
    phase_check(44100); phase_check(48000); phase_check(96000); phase_check(192000);
    program_level();
    tiny_blocks();
    for (int k=0;k<=4;k++) verify(k*.25f,2);
    verify(.5f,1);
}
