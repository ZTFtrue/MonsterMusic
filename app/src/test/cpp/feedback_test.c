#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>

// A coherent 1 kHz tone excites the feedback loop at both delay taps.
// Separate settled distortion from the intended build-up of the repeats.
static void tone(int mode) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects=e->force_limit=1;
    int echo=mode!=1;
    if(echo) biquad_equalizer_set_echo_params(e,.08f,.85f,1,48000);
    if(mode) biquad_equalizer_set_delay_params(e,1,.12f,.85f,1);
    double power=0,a=0,b=0,peak=0,lo=100,hi=-200,step=0,prev=0;
    static float settled[48000];
    int n=0;
    for(int k=0;k<1000;++k) {
        float x[960];
        for(int i=0;i<480;i++) x[2*i]=x[2*i+1]=.65f*sin(2*M_PI*i/48+.4);
        int count=biquad_equalizer_process_pcm(e,x,x,480,2,1,0,echo,NULL,0,NULL);
        double energy=0;
        for(int i=0;i<count;i++) {
            double y=x[2*i];
            assert(isfinite(y)&&isfinite(x[2*i+1]));
            peak=fmax(peak,fmax(fabs(y),fabs(x[2*i+1])));
            step=fmax(step,fabs(y-prev)); prev=y;
            energy+=y*y;
            if(k>=900) {
                settled[n]=y;
                power+=y*y;
                a+=y*cos(2*M_PI*n/48); b+=y*sin(2*M_PI*n/48);
                n++;
            }
        }
        if(k>=5) {
            double level=10*log10(energy/count);
            lo=fmin(lo,level); hi=fmax(hi,level);
        }
    }
    assert(n==48000 && power>0);
    double error=0;
    for(int i=0;i<n;i++) {
        double delta=settled[i]-2*(a*cos(2*M_PI*i/48)+b*sin(2*M_PI*i/48))/n;
        error+=delta*delta;
    }
    double residual=10*log10(error/power);
    printf("feedback=%d peak=%.6f residual=%.3f dB range=%.4f dB step=%.5f\n",mode,peak,residual,hi-lo,step);
    assert(peak<=.851 && power>0);
#ifndef BASELINE
    assert(residual < -95 && hi-lo < 2 && step < .13);
#endif
    biquad_equalizer_destroy(e);
}
// After the startup ramp, send one pulse and measure eight repeats.
// The limiter adds the same latency to dry and wet samples.
static void repeats(int rate, int echo, int safe) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,rate);
    assert(e);
    e->safe_effects=safe;
    e->force_limit=1;
    if(echo) biquad_equalizer_set_echo_params(e,.125f,.85f,1,rate);
    else biquad_equalizer_set_delay_params(e,1,.125f,.85f,.5f);
    const int period=rate/8, start=rate/4;
    int pulses=0, frame=0;
    float previous=0;
    for(int pos=0;pos<start+period*9;pos+=127) {
        float x[254]={0};
        if(start>=pos && start<pos+127) x[2*(start-pos)]=.25f;
        int count=biquad_equalizer_process_pcm(e,x,x,127,2,1,0,echo,NULL,0,NULL);
        for(int i=0;i<count;i++,frame++) {
            float y=x[2*i];
            if(fabsf(y)<1e-7f) continue;
            assert(frame==start+pulses*period);
            if (!echo && safe && pulses==1) {
                printf("delay rate=%d isolated first/dry=%.4f dB\n",rate,20*log10f(y/previous));
                assert(fabsf(y/previous-1.f)<.001f);
            }
            if (echo && pulses==1) assert(fabsf(y/previous-.85f)<1e-5f);
            if(pulses>1) assert(fabsf(y/previous-.85f)<1e-5f);
            previous=y;
            ++pulses;
        }
    }
    assert(pulses==9);
    biquad_equalizer_destroy(e);
}

// A constant probe isolates discontinuities from the input waveform.
static void feedback_changes(int echo) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects=e->force_limit=1;
    float last=0,step=0;
    for(int k=0;k<400;k++) {
        if(k%50==0) {
            float value=(k/50)%2 ? 0.f : .85f;
            if(echo) biquad_equalizer_set_echo_params(e,.02f,value,1,48000);
            else biquad_equalizer_set_delay_params(e,1,.02f,value,1.f);
        }
        float x[960];
        for(int i=0;i<960;i++) x[i]=.2f;
        int count=biquad_equalizer_process_pcm(e,x,x,480,2,1,0,echo,NULL,0,NULL);
        for(int i=0;i<count;i++) {
            if(k>25) step=fmaxf(step,fabsf(x[2*i]-last));
            last=x[2*i];
        }
    }
    printf("echo=%d feedback slider step=%.8f\n",echo,step);
#ifndef BASELINE
    assert(step<.002f);
#endif
    biquad_equalizer_destroy(e);
}

// A charged feedback line must not get louder when its source stops.
static void feedback_tail(int mode) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects=e->force_limit=1;
    if(mode!=1) biquad_equalizer_set_echo_params(e,.08f,.85f,1,48000);
    if(mode) biquad_equalizer_set_delay_params(e,1,.12f,.85f,.5f);
    float steady=0, tail=0;
    for (int k=0;k<800;k++) {
        float x[960]={0};
        if (k<400) for (int i=0;i<480;i++)
            x[2*i]=x[2*i+1]=.24*sin(2*M_PI*i/48);
        int n=biquad_equalizer_process_pcm(e,x,x,480,2,1,0,mode!=1,NULL,0,NULL);
        for (int i=0;i<2*n;i++) {
            assert(isfinite(x[i]));
            if (k==399) steady=fmaxf(steady,fabsf(x[i]));
            if (k>400) tail=fmaxf(tail,fabsf(x[i]));
        }
    }
    assert(steady>0 && tail>0 && tail<steady);
    biquad_equalizer_destroy(e);
}

// Isolate the first return of each loop before their taps coincide.
static void dual_pulse(void) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,48000);
    assert(e);
    e->safe_effects=e->force_limit=1;
    biquad_equalizer_set_delay_params(e,1,.125f,.85f,.5f);
    biquad_equalizer_set_echo_params(e,.08f,.85f,1,48000);
    float dry=0, echo=0, delay=0;
    int frame=0;
    for (int pos=0;pos<20000;pos+=127) {
        float x[254]={0};
        if (pos<=12000 && pos+127>12000) x[2*(12000-pos)]=.25f;
        int n=biquad_equalizer_process_pcm(e,x,x,127,2,1,0,1,NULL,0,NULL);
        for (int i=0;i<n;i++,frame++) {
            assert(isfinite(x[2*i]) && fabsf(x[2*i])<=.851f);
            if (frame==12000) dry=x[2*i];
            if (frame==15840) echo=x[2*i];
            if (frame==18000) delay=x[2*i];
        }
    }
    printf("dual pulse dry=%.5f echo=%.5f delay=%.5f\n",dry,echo,delay);
    assert(dry>0 && fabsf(echo/dry-.85f)<.001f && fabsf(delay/dry-1.f)<.001f);
    biquad_equalizer_destroy(e);
}

int main(void) {
    dual_pulse();
    for(int i=0;i<3;i++) feedback_tail(i);
    feedback_changes(1);
    feedback_changes(0);
    for(int m=0;m<3;m++) tone(m);
    const int rates[]={8000,48000,96000,192000};
    for(int i=0;i<4;i++) for(int echo=0;echo<2;echo++)
        for(int safe=0;safe<2;safe++) repeats(rates[i],echo,safe);
    puts("echo/delay: 16 timing and decay cases passed");
}
