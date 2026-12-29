#include "resampler.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

static double now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double)ts.tv_sec * 1e9 + (double)ts.tv_nsec;
}

static int cmp_double(const void* a, const void* b) {
    double da = *(const double*)a;
    double db = *(const double*)b;
    return (da > db) - (da < db);
}

static void bench_pair(int from_rate, int to_rate, int block_size) {
    int in_frames = from_rate; // 1 second
    float* in_buf = (float*)malloc((size_t)in_frames * 2 * sizeof(float));
    int out_cap = to_rate + 4096;
    float* out_scalar = (float*)malloc((size_t)out_cap * 2 * sizeof(float));
    float* out_neon = (float*)malloc((size_t)out_cap * 2 * sizeof(float));

    for (int i = 0; i < in_frames; i++) {
        float s = (float)(0.8 * sin(2.0 * M_PI * 1000.0 * (double)i / (double)from_rate));
        in_buf[i * 2] = s;
        in_buf[i * 2 + 1] = -s;
    }

    Resampler* rs = resampler_create(from_rate, to_rate, 2, 0);
    double scalar_ns[5], neon_ns[5];
    int out_s_cnt = 0, out_n_cnt = 0;

    for (int mode = 0; mode < 2; mode++) {
        resampler_set_simd_enabled(rs, mode);
        // Warmup
        resampler_reset(rs);
        for (int pos = 0; pos < in_frames; pos += block_size) {
            int blk = (pos + block_size > in_frames) ? (in_frames - pos) : block_size;
            resampler_process(rs, in_buf + pos * 2, blk, 1, mode == 0 ? out_scalar : out_neon, out_cap, 0);
        }

        for (int rep = 0; rep < 5; rep++) {
            resampler_reset(rs);
            int out_pos = 0;
            double t0 = now_ns();
            for (int pos = 0; pos < in_frames; pos += block_size) {
                int blk = (pos + block_size > in_frames) ? (in_frames - pos) : block_size;
                out_pos += resampler_process(rs, in_buf + pos * 2, blk, 1,
                                             (mode == 0 ? out_scalar : out_neon) + out_pos * 2,
                                             out_cap - out_pos, 0);
            }
            out_pos += resampler_process(rs, NULL, 0, 1,
                                         (mode == 0 ? out_scalar : out_neon) + out_pos * 2,
                                         out_cap - out_pos, 1);
            double t1 = now_ns();
            if (mode == 0) {
                scalar_ns[rep] = (t1 - t0) / (double)in_frames;
                out_s_cnt = out_pos;
            } else {
                neon_ns[rep] = (t1 - t0) / (double)in_frames;
                out_n_cnt = out_pos;
            }
        }
    }

    qsort(scalar_ns, 5, sizeof(double), cmp_double);
    qsort(neon_ns, 5, sizeof(double), cmp_double);

    int cmp_cnt = out_s_cnt < out_n_cnt ? out_s_cnt : out_n_cnt;
    double max_abs = 0.0, sum_sq = 0.0;
    for (int i = 0; i < cmp_cnt * 2; i++) {
        double d = fabs((double)out_scalar[i] - (double)out_neon[i]);
        if (d > max_abs) max_abs = d;
        sum_sq += d * d;
    }
    double rms_err = sqrt(sum_sq / (double)(cmp_cnt * 2));
    double budget_ns = 1e9 / (double)from_rate;

    printf("%d->%d blk=%d | Scalar: %.1f ns/f (%.1fx RT) [%.1f..%.1f] | NEON: %.1f ns/f (%.1fx RT) [%.1f..%.1f] | speedup=%.2fx | max_err=%.2e rms=%.2e\n",
           from_rate, to_rate, block_size,
           scalar_ns[2], budget_ns / scalar_ns[2], scalar_ns[0], scalar_ns[4],
           neon_ns[2], budget_ns / neon_ns[2], neon_ns[0], neon_ns[4],
           scalar_ns[2] / neon_ns[2],
           max_abs, rms_err);

    resampler_destroy(rs);
    free(in_buf);
    free(out_scalar);
    free(out_neon);
}

int main(void) {
    printf("ARM64 NEON available = %d\n", resampler_is_neon_available());
    bench_pair(44100, 48000, 1024);
    bench_pair(48000, 44100, 1024);
    bench_pair(96000, 44100, 4096);
    bench_pair(192000, 48000, 4096);
    return 0;
}
