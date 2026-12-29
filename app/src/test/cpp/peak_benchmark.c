// Standalone host benchmark, deliberately excluded from timing-sensitive CI.
// Compile alongside biquad_filter.c, effects_dsp.c and fft.c with -lm.
// With a filename argument, emit one second of stereo float PCM per case
// for byte-for-byte comparison instead of timing the five-second runs.
#include "biquad_filter.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

static float input[2*192000], output[2*8192];

static void generate(int mode, int rate) {
    unsigned seed = 7;
    for (int i = 0; i < 2*rate; i++) {
        double t = (i/2)/(double)rate;
        seed = seed*1664525u+1013904223u;
        float noise = seed/2147483648.-1;
        float mix = .35*sin(440*t*6.2831853)+.12*cos(1250*t*6.2831853)+.05*sin(5300*t*6.2831853);
        switch (mode) {
            case 0: input[i] = .42*sin(i%960*.1); break;
            case 1: input[i] = 0; break;
            case 2: input[i] = .12*noise; break;
            case 3: input[i] = mix + (i%8000 == 0 ? 1.7 : 0); break;
            case 4: input[i] = (i/2)%4 < 2 ? .95 : -.95; break;
            case 5: input[i] = 1.12*noise; break;
            case 9: input[i] = mix+.4*noise; break;
            default: input[i] = mix; break;
        }
    }
}

static void emit(FILE *file, int n) {
    if (file && fwrite(output,2*sizeof(float),n,file) != (size_t)n) abort();
}

int main(int argc, char **argv) {
    const char *names[] = {"preamp", "silence", "quiet noise", "bursts", "overload",
                           "loud noise", "mix 96k", "mix 192k", "short buffers", "noisy mix"};
    FILE *file = argc>1 ? fopen(argv[1],"wb") : NULL;
    if (argc>1 && !file) return 1;
    for (int m=0; m<10; m++) {
        int rate = m==6 ? 96000 : m==7 ? 192000 : m==8 ? 44100 : 48000;
        int block = m==8 ? 17 : m==9 ? 127 : rate/100;
        int seconds = file ? 1 : 5;
        generate(m,rate);
        BiquadEqualizer *eq = biquad_equalizer_create(2,10,rate);
        if (!eq) return 1;
        biquad_equalizer_set_preamp_params(eq,1,m==0 ? 2 : 0);
        clock_t start = clock();
        int written = 0;
        for (int j=0; j<seconds; j++) {
            for (int k=0; k<rate; k+=block) {
                int len = rate-k < block ? rate-k : block;
                int n = biquad_equalizer_process_pcm(eq,input+2*k,output,len,2,1,0,0,NULL,0,NULL);
                emit(file,n);
                written += n;
            }
        }
        int tail = biquad_equalizer_drain(eq,output,2,1,0,0);
        emit(file,tail);
        if (written+tail != rate*seconds) abort();
        if (!file) printf("%s: %.3f CPU ms / 10 s\n",names[m],
                          10000.*(clock()-start)/CLOCKS_PER_SEC/seconds);
        biquad_equalizer_destroy(eq);
    }
    return file && fclose(file) != 0;
}
