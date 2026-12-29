#include "biquad_filter.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <string.h>

enum { N = 8192 };
static float input[2*N], output[2*(N+4096)];
static const double pi = 3.141592653589793;

// Independent 32x, 128-tap Lanczos reconstruction, including both edges.
static double reconstructed_peak(void) {
    double peak = 0;
    for (int phase = 0; phase < 32; phase++) {
        double taps[128], sum = 0;
        for (int j = 0; j < 128; j++) {
            double x = pi*(j-63-phase/32.);
            taps[j] = x == 0 ? 1 : sin(x)/x * sin(x/64)/(x/64);
            sum += taps[j];
        }
        for (int i = -64; i < N+64; i++) {
            double v = 0;
            for (int j = 0; j < 128; j++) {
                int k = i+j-63;
                if (k >= 0 && k < N) v += taps[j]*output[2*k];
            }
            peak = fmax(peak,fabs(v/sum));
        }
    }
    return peak;
}

static void run(int rate, int block, int mode) {
    BiquadEqualizer *e = biquad_equalizer_create(2,10,rate);
    e->fade_in_pos = e->fade_in_total;
    unsigned seed = 13091;
    for (int i=0; i<N; i++) {
        double window = fmin(1.,fmin(i,N-1-i)/512.);
        double tone = (i%4 < 2 ? .95 : -.95)*window;
        input[2*i] = mode == 0 ? tone : mode == 1 ? (i==N/2 ? 2 : 0) :
                     mode == 2 ? .4*sin(i*.12)*window : (i==N-1 ? 1.8 : 0);
        if (mode==4) input[2*i] = window*1.1*sin(2*pi*.45*i + pi/20);
        if (mode==5) input[2*i] = window*1.1*sin(2*pi*.475*i + pi/40);
        if (mode==6) input[2*i] = window*.96*(sin(.3*i)+sin(1.32*i)+sin(2.73*i));
        if (mode==7) input[2*i] = (i%7==0 || i%11==0) ? -.96f : .96f;
        if (mode==8) {
            seed = seed*1664525u+1013904223u;
            input[2*i] = seed & 0x80000000u ? -.98f : .98f;
        }
        input[2*i+1] = .25f;
    }
    // Mode 0 is a quarter-rate tone whose maxima fall between samples.
    // Modes 1 and 3 put a single overload in the middle and at EOS.
    int written = 0;
    for (int i=0; i<N; i+=block) {
        int n = block < N-i ? block : N-i;
        written += biquad_equalizer_process_pcm(e,input+2*i,output+2*written,n,2,1,1,0,NULL,0,NULL);
    }
    written += biquad_equalizer_drain(e,output+2*written,2,1,1,0);
    assert(written==N);
    double peak = reconstructed_peak(), step=0, sample=0;
    for (int i=1; i<N; i++) {
        sample = fmax(sample,fabs(output[2*i]));
        step = fmax(step,fabs(output[2*i+1]-output[2*i-1])/.25);
    }
    printf("rate=%d mode=%d block=%d sample=%.6f reconstructed=%.4f dBTP gain_step=%.7f\n",
           rate,mode,block,sample,20*log10(peak),step);
#ifndef BASELINE
    assert(peak <= .89126 && peak > .35);
    if (mode == 1) assert(step < .025 && output[N-1] < .15);
    if (mode == 2) assert(!memcmp(input,output,sizeof input));
    if (mode == 3) assert(output[2*N-2] > .8);
#endif
    biquad_equalizer_destroy(e);
}

#ifndef BASELINE
static void short_stream(void) {
    BiquadEqualizer *e = biquad_equalizer_create(2,10,48000);
    assert(e->lookahead == 240);
    e->fade_in_pos = e->fade_in_total;
    float in[2*240] = {0}, out[2*240];
    in[0] = .2f;
    in[478] = 2;
    int n = biquad_equalizer_process_pcm(e,in,out,240,2,1,1,0,NULL,0,NULL);
    assert(!n);
    biquad_equalizer_reset_limiter(e); // A live reset cannot drop pending audio.
    n = biquad_equalizer_drain(e,out,2,1,0,0);
    assert(n==240 && fabsf(out[0]-.2f)<.0001f && out[478]>.8f && out[478]<.89126f);
    assert(!biquad_equalizer_drain(e,out,2,1,0,0));
    biquad_equalizer_reset(e);
    assert(!biquad_equalizer_process_pcm(e,in,out,40,2,1,1,0,NULL,0,NULL));
    biquad_equalizer_reset(e);
    assert(!biquad_equalizer_drain(e,out,2,1,1,0));
    biquad_equalizer_destroy(e);
}
#endif

int main(void) {
#ifndef BASELINE
    short_stream();
    BiquadEqualizer *custom = biquad_equalizer_create(2,10,48000);
    custom->ceiling = .85 * pow(10.,-5./20.);
    for (int i=0;i<N;i++) input[2*i]=input[2*i+1]=(i%4<2 ? .95f : -.95f);
    int written = biquad_equalizer_process_pcm(custom,input,output,N,2,1,0,0,NULL,0,NULL);
    written += biquad_equalizer_drain(custom,output+2*written,2,1,0,0);
    assert(written==N);
    double dbtp = 20*log10(reconstructed_peak());
    printf("custom ceiling -6: %.4f dBTP, %d frames\n",dbtp,written);
    assert(dbtp <= -6 && dbtp > -7);
    biquad_equalizer_destroy(custom);
#endif
    for (int m=0;m<9;m++) run(48000,127,m);
    run(44100,1,0);
    run(96000,1024,1);
    run(192000,8192,3);
}
