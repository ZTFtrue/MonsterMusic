#include "resampler.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

static double measure_tone_rms(const float* buf, int ch_count, int ch, int start, int len, int rate, double freq, double* out_thd_db) {
    double cos_acc = 0.0, sin_acc = 0.0;
    double total_sq = 0.0;
    for (int i = 0; i < len; i++) {
        double s = buf[(start + i) * ch_count + ch];
        total_sq += s * s;
        double ang = 2.0 * M_PI * freq * (double)(start + i) / (double)rate;
        cos_acc += s * cos(ang);
        sin_acc += s * sin(ang);
    }
    double mag = 2.0 * sqrt(cos_acc * cos_acc + sin_acc * sin_acc) / (double)len;
    double fund_sq = 0.5 * mag * mag * (double)len;
    double noise_sq = total_sq - fund_sq;
    if (noise_sq < 1e-18) noise_sq = 1e-18;
    if (out_thd_db) {
        *out_thd_db = 10.0 * log10(noise_sq / (fund_sq > 1e-18 ? fund_sq : 1e-18));
    }
    return mag / sqrt(2.0);
}

static void test_conversion(int from_rate, int to_rate) {
    Resampler* r = resampler_create(from_rate, to_rate, 2, 0);
    assert(r != NULL);

    // 1 second of 1 kHz stereo sine
    int in_frames = from_rate;
    int expected_out = to_rate;
    float* in_buf = (float*)malloc((size_t)in_frames * 2 * sizeof(float));
    float* out_buf = (float*)malloc((size_t)(expected_out + 4096) * 2 * sizeof(float));
    assert(in_buf && out_buf);

    for (int i = 0; i < in_frames; i++) {
        float s = (float)(0.8 * sin(2.0 * M_PI * 1000.0 * (double)i / (double)from_rate));
        in_buf[i * 2] = s;
        in_buf[i * 2 + 1] = -s;
    }

    int out_pos = 0;
    int block_sizes[] = {17, 127, 256, 1024, 4096};
    int b_idx = 0;
    int in_pos = 0;
    while (in_pos < in_frames) {
        int blk = block_sizes[b_idx % 5];
        b_idx++;
        if (in_pos + blk > in_frames) blk = in_frames - in_pos;
        int produced = resampler_process(r, in_buf + in_pos * 2, blk, 1,
                                         out_buf + out_pos * 2, expected_out + 4096 - out_pos, 0);
        out_pos += produced;
        in_pos += blk;
    }
    out_pos += resampler_process(r, NULL, 0, 1, out_buf + out_pos * 2, expected_out + 4096 - out_pos, 1);

    int frame_err = abs(out_pos - expected_out);
    assert(frame_err <= 2);

    // Measure 1 kHz passband ripple & THD+N in steady interior
    int start = to_rate / 10;
    int len = to_rate / 2;
    double thd_db = 0.0;
    double rms_out = measure_tone_rms(out_buf, 2, 0, start, len, to_rate, 1000.0, &thd_db);
    double rms_in = 0.8 / sqrt(2.0);
    double ripple_db = 20.0 * log10(rms_out / rms_in);
    assert(fabs(ripple_db) < 0.05);
    assert(thd_db < -75.0);

    // Stopband / aliasing check when downsampling
    double stop_db = 0.0;
    if (to_rate < from_rate) {
        resampler_reset(r);
        double stop_freq = (to_rate * 1.12 < from_rate * 0.49) ? (to_rate * 0.60) : (from_rate * 0.49);
        for (int i = 0; i < in_frames; i++) {
            float s = (float)(0.8 * sin(2.0 * M_PI * stop_freq * (double)i / (double)from_rate));
            in_buf[i * 2] = s;
            in_buf[i * 2 + 1] = s;
        }
        int sp = resampler_process(r, in_buf, in_frames, 1, out_buf, expected_out + 4096, 0);
        sp += resampler_process(r, NULL, 0, 1, out_buf + sp * 2, expected_out + 4096 - sp, 1);
        double max_out = 0.0;
        for (int i = start; i < sp - start; i++) {
            double v = fabs(out_buf[i * 2]);
            if (v > max_out) max_out = v;
        }
        stop_db = 20.0 * log10((max_out > 1e-9 ? max_out : 1e-9) / 0.8);
    }

    printf("resample %d->%d: frames=%d (err=%d) ripple=%.5f dB THD+N=%.2f dB stopband=%.2f dB\n",
           from_rate, to_rate, out_pos, frame_err, ripple_db, thd_db, stop_db);
    if (to_rate < from_rate) {
        assert(stop_db < -65.0);
    }

    free(in_buf);
    free(out_buf);
    resampler_destroy(r);
}

static void test_nan_and_bypass(void) {
    Resampler* r = resampler_create(48000, 48000, 2, 0);
    assert(r != NULL);
    float in_buf[8] = {0.25f, -0.25f, NAN, INFINITY, -INFINITY, 0.5f, 0.0f, -0.5f};
    float out_buf[16] = {0};
    int n = resampler_process(r, in_buf, 4, 1, out_buf, 16, 1);
    assert(n == 4);
    assert(fabsf(out_buf[0] - 0.25f) < 1e-6f);
    assert(out_buf[2] == 0.0f && out_buf[3] == 0.0f && out_buf[4] == 0.0f);
    resampler_destroy(r);
}

int main(void) {
    int pairs[][2] = {
        {44100, 48000},
        {48000, 44100},
        {44100, 96000},
        {48000, 96000},
        {96000, 44100},
        {192000, 48000},
        {192000, 44100},
        {44100, 192000},
    };
    for (size_t i = 0; i < sizeof(pairs) / sizeof(pairs[0]); i++) {
        test_conversion(pairs[i][0], pairs[i][1]);
    }
    test_nan_and_bypass();
    printf("resampler_test PASS (neon=%d)\n", resampler_is_neon_available());
    return 0;
}
