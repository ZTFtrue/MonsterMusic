#include "biquad_filter.h"
#include <math.h>
#include <stdio.h>

#include <time.h>
#include <stdlib.h>
#include <unistd.h>
#include <fcntl.h>

// Optional Linux/Android frequency trace. Pin to the core named by the
// supplied scaling_cur_freq file. Reads and printing stay outside timing.
static int frequency_fd = -1;
static int frequency(void) {
    char buf[64]={0};
    if (pread(frequency_fd,buf,sizeof(buf)-1,0)<=0 || atoi(buf)<=0) abort();
    return atoi(buf);
}
#include <string.h>

// Pin the process to one core. Measure only DSP thread time, excluding
// input synthesis, warm-up, and output checks. No playback or device I/O.
static long long nanos(void) {
    struct timespec ts;
    clock_gettime(CLOCK_THREAD_CPUTIME_ID,&ts);
    return (long long)ts.tv_sec*1000000000+ts.tv_nsec;
}

static void probe(int mode, const float *pcm, int render) {
    BiquadEqualizer *e = biquad_equalizer_create(2,32,48000);
    if (!e) abort();
    e->force_limit=1;
    e->safe_effects=1;
    biquad_equalizer_configure_band(e,-1,0,BIQUAD_PEAK,1000,48000,1,6);
    biquad_equalizer_set_preamp_params(e,1,3);
    biquad_equalizer_set_virtualizer_params(e,1,1);
    int extreme=mode==3 || mode==6;
    if (mode) {
        biquad_equalizer_set_bass_boost_params(e,1,.35);
        if (mode==6) biquad_equalizer_set_reverb_params(e,1,.5,.5,1);
        else if (mode!=5) biquad_equalizer_set_reverb_params(e,1,.75,.5,.25);
    }
    // A pair of moving notches can cancel a sustained tone even without
    // the rest of the time effects. Exercise the default harmony as well.
    if (mode==5) {
        biquad_equalizer_set_polyphony_params(e,1,-12,0,.35);
        biquad_equalizer_set_flanger_params(e,1,.5,.7,.5,.5);
        biquad_equalizer_set_chorus_params(e,1,1.5,.5,.5);
    }
    if (extreme) {
        biquad_equalizer_set_polyphony_params(e,1,7,4,1);
        biquad_equalizer_set_flanger_params(e,1,.6,1,.8,1);
        biquad_equalizer_set_chorus_params(e,1,1.4,1,1);
        biquad_equalizer_set_delay_params(e,1,.12,.8,1);
        biquad_equalizer_set_echo_params(e,.08,.8,1,48000);
    }
    float input[5][960], out[960];
    for (int k=0;k<5;k++) for (int i=0;i<480;i++) {
        double v=.45*sin(2*M_PI*(k*480+i)/800)+.45*sin(2*M_PI*i/48+.7);
        input[k][2*i]=input[k][2*i+1]=v;
    }
    // Use 12 seconds per excerpt, with 2 seconds of warm-up. Rendering
    // and timing are separate passes so file I/O never enters CPU results.
    int blocks=pcm ? 1200 : 600;
    int warmup=pcm ? 200 : 100;
    long long start=0;
    int khz=0;
    for (int k=0;k<blocks;k++) {
        if (frequency_fd >= 0 && k>=warmup && k%20==0) {
            khz=frequency();
            start=nanos();
        } else if(k==warmup) start=nanos();
        int n=biquad_equalizer_process_pcm(e,pcm ? pcm+960*k : input[k%5],out,480,2,1,1,extreme,NULL,0,NULL);
        if(k>=warmup) {
            if(n!=480) abort();
            if (frequency_fd >= 0 && k%20==19) {
                long long dt=nanos()-start;
                printf("%d %d %d %d %lld\n",mode,k/20,khz,frequency(),dt);
            }
            if(render && fwrite(out,sizeof(float),960,stdout)!=960) abort();
        }
    }
    long long elapsed=nanos()-start;
    if (!isfinite(out[0])) abort();
    // Mode and thread CPU nanoseconds per stereo frame.
    if(!render && frequency_fd<0) printf("%d %.3f\n",mode,elapsed/(480.*(blocks-warmup)));
    biquad_equalizer_destroy(e);
}

// No arguments: synthetic benchmark. With "pcm" or "render", read
// concatenated stereo 48 kHz float32 excerpts from stdin. Render emits
// the last 10 seconds for each mode, in the order 3, 6, 5.
int main(int argc,char **argv) {
    int render=argc==2 && !strcmp(argv[1],"render");
    if(argc==3 && !strcmp(argv[1],"trace")) {
        frequency_fd=open(argv[2],O_RDONLY);
        if(frequency_fd<0) { perror(argv[2]); return 1; }
    } else if(argc>2 || (argc==2 && !render && strcmp(argv[1],"pcm"))) return 2;
    size_t count=1200*960;
    float *pcm=argc>=2 ? malloc(count*sizeof(float)) : NULL;
    if(argc>=2 && !pcm) return 1;
    do {
        if(pcm) {
            size_t n=fread(pcm,sizeof(float),count,stdin);
            if(!n && feof(stdin)) break;
            if(n!=count) { free(pcm); return 1; }
        }
        probe(3,pcm,render);
        probe(6,pcm,render);
        probe(5,pcm,render);
    } while(pcm);
    if(frequency_fd>=0) close(frequency_fd);
    free(pcm);
    return 0;
}
