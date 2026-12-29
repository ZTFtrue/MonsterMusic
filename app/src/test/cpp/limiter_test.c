#include "biquad_filter.h"
#include <stdio.h>
#include <math.h>
#include <assert.h>
#include <string.h>

static void test_pcm(void) {
    BiquadEqualizer *eq = biquad_equalizer_create(1, 10, 48000);
    eq->fade_in_pos = eq->fade_in_total;
    int16_t input[1024], output[1024];
    for (int base = -32768; base < 32768; base += 1024) {
        for (int i = 0; i < 1024; i++) input[i] = base + i;
        biquad_equalizer_process_pcm(eq,input,output,1024,1,0,0,0,NULL,0,NULL);
        assert(memcmp(input, output, sizeof input) == 0);
    }
    float invalid[] = {NAN, INFINITY, -INFINITY, .25f};
    biquad_equalizer_process_pcm(eq,invalid,invalid,4,1,1,0,0,NULL,0,NULL);
    assert(!invalid[0] && !invalid[1] && !invalid[2] && invalid[3] == .25f);
    float silence[1024] = {0};
    eq->limiter_envelope = 2;
    eq->eq_headroom_current = .4f;
    eq->replay_gain_current = 2;
    for (int i = 0; i < 800; i++)
        biquad_equalizer_process_pcm(eq,silence,silence,1024,1,1,0,0,NULL,0,NULL);
    assert(eq->limiter_envelope == 1);
    assert(fabsf(eq->eq_headroom_current - 1) < 1e-4f);
    assert(fabsf(eq->replay_gain_current - 1) <= 1e-5f);
    biquad_equalizer_destroy(eq);
}

static void test_mono_bass(void) {
    BiquadEqualizer *mono = biquad_equalizer_create(1, 10, 48000);
    BiquadEqualizer *stereo = biquad_equalizer_create(2, 10, 48000);
    biquad_equalizer_set_bass_boost_params(mono, 1, .8f);
    biquad_equalizer_set_bass_boost_params(stereo, 1, .8f);
    float m[4096], s[8192];
    for (int i = 0; i < 4096; i++)
        m[i] = s[2*i] = s[2*i+1] = .02f * sinf(.01f * i);
    int nm = biquad_equalizer_process_pcm(mono,m,m,4096,1,1,0,0,NULL,0,NULL);
    int ns = biquad_equalizer_process_pcm(stereo,s,s,4096,2,1,0,0,NULL,0,NULL);
    assert(nm == ns && nm == 4096-mono->lookahead);
    for (int i = 0; i < nm; i++) assert(fabsf(m[i]-s[2*i]) < 1e-6f);
    biquad_equalizer_destroy(mono);
    biquad_equalizer_destroy(stereo);
}
int main(void) {
    test_mono_bass();
    test_pcm();
    BiquadEqualizer *eq = biquad_equalizer_create(2, 10, 48000);
    eq->fade_in_pos = eq->fade_in_total;
    biquad_equalizer_set_replay_gain(eq, 6);
    float in[] = {1, -.5f}, out[2];
    int written = 0;
    for (int i=0; i<30000; i++) {
        int n = biquad_equalizer_process_pcm(eq,in,out,1,2,1,0,0,NULL,0,NULL);
        if (!n) continue;
        written += n;
        assert(out[0] > .3f && out[0] <= .89126f);
        assert(fabsf(out[1]+.5f*out[0]) < .00001f);
    }
    assert(written == 30000-eq->lookahead);
    assert(fabsf(out[0]-.85f) < .001f);
    float tail[2*1024];
    written += biquad_equalizer_drain(eq,tail,2,1,0,0);
    assert(written == 30000);
    printf("ReplayGain frames %d, linked peak %.6f\n",written,out[0]);
    biquad_equalizer_destroy(eq);
    return 0;
}
