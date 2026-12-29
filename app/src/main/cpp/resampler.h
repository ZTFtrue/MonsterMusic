#ifndef RESAMPLER_H
#define RESAMPLER_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define RESAMPLER_PHASES 1024

typedef struct {
    int from_rate;
    int to_rate;
    int in_channels;
    int out_channels;
    int mix_mode;

    int radius;
    int taps;
    int simd_enabled;

    float* kernels;      // [RESAMPLER_PHASES * taps]
    float* history;      // [2 * taps * out_channels]
    uint64_t seen;
    uint64_t phase;
} Resampler;

int resampler_is_neon_available(void);

Resampler* resampler_create(int from_rate, int to_rate, int in_channels, int mix_mode);
void resampler_destroy(Resampler* r);
void resampler_reset(Resampler* r);
void resampler_set_simd_enabled(Resampler* r, int enabled);

// Returns maximum output frames that could be produced for `in_frames` (or EOS if in_frames == 0 and flush == 1)
int resampler_max_output_frames(const Resampler* r, int in_frames, int flush);

// Processes interleaved PCM (`is_float == 1` -> float32, `0` -> int16) into interleaved float32 `out_buf`.
// When `flush != 0` and `in_buf == NULL` (or `in_frames == 0`), flushes EOS tail.
// Returns number of output frames written. Zero heap allocations during processing.
int resampler_process(
    Resampler* r,
    const void* in_buf,
    int in_frames,
    int is_float,
    float* out_buf,
    int out_capacity_frames,
    int flush
);

#ifdef __cplusplus
}
#endif

#endif // RESAMPLER_H
