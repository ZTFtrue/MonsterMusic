// Host only. Link with -Wl,--wrap=malloc,--wrap=calloc,--wrap=realloc,--wrap=free
// and biquad_filter.c effects_dsp.c fft.c -lm. Pass an optional PCM dump path.
#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>
static struct { void *ptr; size_t bytes; } slots[512];
static size_t live, calls;
void *__real_malloc(size_t);
void *__real_calloc(size_t,size_t);
void *__real_realloc(void*,size_t);
void __real_free(void*);
static void *track(void *p,size_t bytes) {
    assert(p);
    for(int i=0;i<512;i++) if(!slots[i].ptr) {
        slots[i].ptr=p; slots[i].bytes=bytes; live+=bytes; ++calls;
        return p;
    }
    abort();
}
static void forget(void *p) {
    if(!p) return;
    for(int i=0;i<512;i++) if(slots[i].ptr==p) {
        live-=slots[i].bytes; slots[i].ptr=NULL; return;
    }
    abort();
}
void *__wrap_malloc(size_t n) { return track(__real_malloc(n),n); }
void *__wrap_calloc(size_t n,size_t s) { return track(__real_calloc(n,s),n*s); }
void *__wrap_realloc(void *p,size_t n) { forget(p); return track(__real_realloc(p,n),n); }
void __wrap_free(void *p) { forget(p); __real_free(p); }

static void run(int mode,int rate,FILE *dump) {
    BiquadEqualizer *e=biquad_equalizer_create(2,32,rate);
    e->force_limit=e->safe_effects=1;
    const int hz[]={60,170,310,600,1000,3000,6000,12000,14000,16000};
    const int db[]={4,0,-2,0,3,0,0,1,0,0};
    for(int i=0;i<32;i++) biquad_equalizer_configure_band(e,-1,i,BIQUAD_PEAK,
        i<10?hz[i]:0,rate,3.2f,i<10?db[i]:0);
    biquad_equalizer_set_echo_params(e,.08,.65,1,rate);
    if(mode) {
        biquad_equalizer_set_bass_boost_params(e,1,.4f);
        biquad_equalizer_set_reverb_params(e,1,.7,.4,.6);
        biquad_equalizer_set_virtualizer_params(e,1,.8);
    }
    if(mode==2) {
        biquad_equalizer_set_polyphony_params(e,1,7,4,.8);
        biquad_equalizer_set_flanger_params(e,1,.6,1,.8,1);
        biquad_equalizer_set_chorus_params(e,1,1.4,1,1);
        biquad_equalizer_set_delay_params(e,1,.12,.8,1);
    }
    if(mode==3) biquad_equalizer_set_type(e,EQ_TYPE_FFT);
    float in[960], out[960];
    for(int i=0;i<480;i++) {
        in[2*i]=.78*sin(2*M_PI*i/48+.7);
        in[2*i+1]=.78*sin(2*M_PI*i/48+.3);
    }
    size_t before=calls;
    double peak=0,lo=100,hi=-200,sum=0,a=0,b=0;
    int n=0;
    clock_t start=0;
    for(int block=0;block<300;block++) {
        if(block==100) start=clock();
        int frames=biquad_equalizer_process_pcm(e,in,out,480,2,1,1,mode==2,NULL,0,NULL);
        if(block<100 || !dump) continue;
        assert(frames==480);
        fwrite(out,8,frames,dump);
        double power=0;
        for(int i=0;i<frames;i++,n++) {
            double y=out[2*i];
            assert(isfinite(y)&&isfinite(out[2*i+1]));
            peak=fmax(peak,fmax(fabs(y),fabs(out[2*i+1])));
            power+=y*y;
            a+=y*cos(2*M_PI*i/48); b+=y*sin(2*M_PI*i/48);
        }
        sum+=power;
        double level=10*log10(power/frames);
        lo=fmin(lo,level); hi=fmax(hi,level);
    }
    double ns=(clock()-start)*1e9/CLOCKS_PER_SEC/96000;
    assert(calls==before);
    printf("%d %d %zu ",rate,mode,live);
    if(dump) printf("peak=%.6f rmsRange=%.5f residual=%.3f\n",peak,hi-lo,
        10*log10(fmax(1e-16,1-2*(a*a+b*b)/(sum*n))));
    else printf("%.3f\n",ns);
    biquad_equalizer_destroy(e);
    assert(!live);
}
int main(int argc,char **argv) {
    FILE *dump=argc>1?fopen(argv[1],"wb"):NULL;
    if(argc>1) assert(dump);
    for(int i=0;i<4;i++) run(i,48000,dump);
    run(2,96000,dump);
    if(dump) fclose(dump);
}
