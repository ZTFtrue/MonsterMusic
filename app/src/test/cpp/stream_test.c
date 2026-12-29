#include "biquad_filter.h"
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>

#ifdef COUNT_ALLOCATIONS
static int allocations;
void *__real_malloc(size_t);
void *__real_calloc(size_t,size_t);
void *__real_realloc(void*,size_t);
void *__wrap_malloc(size_t n) { allocations++; return __real_malloc(n); }
void *__wrap_calloc(size_t n,size_t s) { allocations++; return __real_calloc(n,s); }
void *__wrap_realloc(void *p,size_t n) { allocations++; return __real_realloc(p,n); }
#endif

static void stream(int rate, int size, int block, int toggle) {
    BiquadEqualizer *e = biquad_equalizer_create(2,10,rate);
    biquad_equalizer_set_type(e, EQ_TYPE_FFT);
    e->fade_in_pos = e->fade_in_total;
    float *in = calloc(2*size,sizeof(float));
    float *out = calloc(2*(size+2048),sizeof(float));
    in[2*(size/2)] = .5f;
    in[2*size-1] = -.4f;
    if (toggle)
        for (int i = 0; i < size; i++) in[2*i] = .3f*sinf(i*.1f);
    int written = 0;
#ifdef COUNT_ALLOCATIONS
    allocations = 0;
#endif
    for (int pos = 0; pos < size; pos += block) {
        int n = size-pos < block ? size-pos : block;
        if (toggle) biquad_equalizer_set_type(e, (pos/2048)%2);
#ifdef BASELINE
        biquad_equalizer_process_pcm(e,in+2*pos,out+2*written,n,2,1,1,0,NULL,0,NULL);
        written += n;
#else
        written += biquad_equalizer_process_pcm(e,in+2*pos,out+2*written,n,2,1,1,0,NULL,0,NULL);
#endif
    }
#ifndef BASELINE
    written += biquad_equalizer_drain(e,out+2*written,2,1,1,0);
    assert(!biquad_equalizer_drain(e,out+2*written,2,1,1,0));
#endif
#ifdef COUNT_ALLOCATIONS
    int count = allocations;
    printf("allocations=%d ",count);
#ifndef BASELINE
    assert(!count);
#endif
#endif
    int peak = 0;
    double err = 0;
    for (int i=0; i<size; i++) {
        if (fabsf(out[2*i]) > fabsf(out[2*peak])) peak=i;
        for (int j=0;j<2;j++) {
            assert(isfinite(out[2*i+j]));
            err = fmax(err,fabs(in[2*i+j]-out[2*i+j]));
        }
    }
    printf("%d Hz %d/%d frames block=%d ",rate,written,size,block);
    if (!toggle) printf("offset=%d ",peak-size/2);
    printf("tail=%.6f max_error=%.8g\n",out[2*size-1],err);
#ifndef BASELINE
    assert(written == size && err < .00001);
#endif
    free(in);
    free(out);
    biquad_equalizer_destroy(e);
}

#ifndef BASELINE
static void continuous_pcm16(void) {
    BiquadEqualizer *e = biquad_equalizer_create(2,10,48000);
    biquad_equalizer_set_type(e, EQ_TYPE_FFT);
    e->fade_in_pos = e->fade_in_total;
    int16_t input[2*4097] = {0}, output[2*(4097+2048)];
    for (int track = 0; track < 3; track++) {
        memset(input,0,sizeof input);
        input[0] = (int16_t)(10000 + track);
        input[2*4097-1] = (int16_t)(-20000 - track);
        int n = biquad_equalizer_process_pcm(e,input,output,4097,2,0,1,0,NULL,0,NULL);
        assert(n == 4097-1024-e->lookahead);
        n += biquad_equalizer_drain(e,output+2*n,2,0,1,0);
        assert(n == 4097 && memcmp(input,output,sizeof input) == 0);
        assert(!biquad_equalizer_drain(e,output+2*n,2,0,1,0));
    }
    // A seek discards, rather than drains, the previous stream's pending samples.
    int n = biquad_equalizer_process_pcm(e,input,output,300,2,0,1,0,NULL,0,NULL);
    assert(n == 0);
    biquad_equalizer_reset(e);
    assert(!biquad_equalizer_drain(e,output,2,0,1,0));
    biquad_equalizer_destroy(e);
}
#endif

int main(void) {
#ifndef BASELINE
    continuous_pcm16();
#endif
    stream(48000,16384,16384,0);
    stream(44100,12001,127,0);
    stream(96000,89,17,0);
    stream(192000,1024,256,0);
    stream(48000,16384,256,1);
}
