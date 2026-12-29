#ifndef AAUDIO_OUTPUT_H
#define AAUDIO_OUTPUT_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct AAudioOutputStream AAudioOutputStream;

AAudioOutputStream* aaudio_output_create(int sample_rate, int channel_count, int low_latency, int ring_frames);
void aaudio_output_destroy(AAudioOutputStream* stream);
int aaudio_output_start(AAudioOutputStream* stream);
int aaudio_output_pause(AAudioOutputStream* stream);
int aaudio_output_flush(AAudioOutputStream* stream);
int aaudio_output_write_float(AAudioOutputStream* stream, const float* data, int frames);
int aaudio_output_get_sample_rate(const AAudioOutputStream* stream);
int aaudio_output_get_buffer_size_frames(const AAudioOutputStream* stream);
int64_t aaudio_output_get_xrun_count(const AAudioOutputStream* stream);
int64_t aaudio_output_get_frames_written(const AAudioOutputStream* stream);
double aaudio_output_get_latency_ms(const AAudioOutputStream* stream);
int aaudio_output_has_error(const AAudioOutputStream* stream);

#ifdef __cplusplus
}
#endif

#endif // AAUDIO_OUTPUT_H
