#include "aaudio_output.h"
#include <aaudio/AAudio.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

struct AAudioOutputStream {
    AAudioStream* stream;
    int requested_rate;
    int actual_rate;
    int channels;
    int buffer_frames;

    float* ring;
    size_t ring_capacity_frames;
    atomic_size_t read_pos;
    atomic_size_t write_pos;
    atomic_uint_fast64_t xrun_count;
    atomic_uint_fast64_t frames_consumed;
    atomic_int error_flag;
};

static aaudio_data_callback_result_t data_callback(
    AAudioStream* stream,
    void* user_data,
    void* audio_data,
    int32_t num_frames
) {
    (void)stream;
    AAudioOutputStream* s = (AAudioOutputStream*)user_data;
    float* out = (float*)audio_data;
    if (!s || !out || num_frames <= 0) {
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }

    size_t cap = s->ring_capacity_frames;
    size_t r = atomic_load_explicit(&s->read_pos, memory_order_relaxed);
    size_t w = atomic_load_explicit(&s->write_pos, memory_order_acquire);
    size_t avail = (w >= r) ? (w - r) : (cap - r + w);

    size_t to_copy = ((size_t)num_frames <= avail) ? (size_t)num_frames : avail;
    int ch = s->channels;

    if (to_copy > 0) {
        size_t first = cap - r;
        if (first > to_copy) first = to_copy;
        memcpy(out, s->ring + r * (size_t)ch, first * (size_t)ch * sizeof(float));
        if (to_copy > first) {
            memcpy(out + first * (size_t)ch, s->ring, (to_copy - first) * (size_t)ch * sizeof(float));
        }
        atomic_store_explicit(&s->read_pos, (r + to_copy) % cap, memory_order_release);
        atomic_fetch_add_explicit(&s->frames_consumed, (uint64_t)to_copy, memory_order_relaxed);
    }

    if (to_copy < (size_t)num_frames) {
        memset(out + to_copy * (size_t)ch, 0, ((size_t)num_frames - to_copy) * (size_t)ch * sizeof(float));
        atomic_fetch_add_explicit(&s->xrun_count, 1ULL, memory_order_relaxed);
    }

    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

static void error_callback(AAudioStream* stream, void* user_data, aaudio_result_t error) {
    (void)stream;
    (void)error;
    AAudioOutputStream* s = (AAudioOutputStream*)user_data;
    if (s) {
        atomic_store_explicit(&s->error_flag, 1, memory_order_release);
    }
}

AAudioOutputStream* aaudio_output_create(int sample_rate, int channel_count, int low_latency, int ring_frames) {
    if (sample_rate <= 0 || channel_count <= 0) return NULL;
    if (ring_frames < 4096) ring_frames = 32768;

    AAudioOutputStream* s = (AAudioOutputStream*)calloc(1, sizeof(AAudioOutputStream));
    if (!s) return NULL;

    s->requested_rate = sample_rate;
    s->channels = channel_count;
    s->ring_capacity_frames = (size_t)ring_frames;
    s->ring = (float*)calloc(s->ring_capacity_frames * (size_t)channel_count, sizeof(float));
    if (!s->ring) {
        free(s);
        return NULL;
    }

    atomic_init(&s->read_pos, 0);
    atomic_init(&s->write_pos, 0);
    atomic_init(&s->xrun_count, 0);
    atomic_init(&s->frames_consumed, 0);
    atomic_init(&s->error_flag, 0);

    AAudioStreamBuilder* builder = NULL;
    if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK || !builder) {
        free(s->ring);
        free(s);
        return NULL;
    }

    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setChannelCount(builder, channel_count);
    AAudioStreamBuilder_setSampleRate(builder, sample_rate);
    AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setPerformanceMode(
        builder,
        low_latency ? AAUDIO_PERFORMANCE_MODE_LOW_LATENCY : AAUDIO_PERFORMANCE_MODE_NONE
    );
    AAudioStreamBuilder_setUsage(builder, AAUDIO_USAGE_MEDIA);
    AAudioStreamBuilder_setContentType(builder, AAUDIO_CONTENT_TYPE_MUSIC);
    AAudioStreamBuilder_setDataCallback(builder, data_callback, s);
    AAudioStreamBuilder_setErrorCallback(builder, error_callback, s);

    aaudio_result_t res = AAudioStreamBuilder_openStream(builder, &s->stream);
    AAudioStreamBuilder_delete(builder);

    if (res != AAUDIO_OK || !s->stream) {
        free(s->ring);
        free(s);
        return NULL;
    }

    s->actual_rate = AAudioStream_getSampleRate(s->stream);
    s->buffer_frames = AAudioStream_getBufferSizeInFrames(s->stream);
    return s;
}

void aaudio_output_destroy(AAudioOutputStream* stream) {
    if (!stream) return;
    if (stream->stream) {
        AAudioStream_requestStop(stream->stream);
        AAudioStream_close(stream->stream);
        stream->stream = NULL;
    }
    free(stream->ring);
    free(stream);
}

int aaudio_output_start(AAudioOutputStream* stream) {
    if (!stream || !stream->stream) return -1;
    return (AAudioStream_requestStart(stream->stream) == AAUDIO_OK) ? 0 : -1;
}

int aaudio_output_pause(AAudioOutputStream* stream) {
    if (!stream || !stream->stream) return -1;
    return (AAudioStream_requestPause(stream->stream) == AAUDIO_OK) ? 0 : -1;
}

int aaudio_output_flush(AAudioOutputStream* stream) {
    if (!stream || !stream->stream) return -1;
    atomic_store_explicit(&stream->read_pos, 0, memory_order_release);
    atomic_store_explicit(&stream->write_pos, 0, memory_order_release);
    return (AAudioStream_requestFlush(stream->stream) == AAUDIO_OK) ? 0 : -1;
}

int aaudio_output_write_float(AAudioOutputStream* stream, const float* data, int frames) {
    if (!stream || !data || frames <= 0) return 0;
    size_t cap = stream->ring_capacity_frames;
    size_t r = atomic_load_explicit(&stream->read_pos, memory_order_acquire);
    size_t w = atomic_load_explicit(&stream->write_pos, memory_order_relaxed);
    size_t used = (w >= r) ? (w - r) : (cap - r + w);
    size_t free_space = (cap - 1) - used;
    size_t to_write = ((size_t)frames <= free_space) ? (size_t)frames : free_space;
    if (to_write == 0) return 0;

    int ch = stream->channels;
    size_t first = cap - w;
    if (first > to_write) first = to_write;
    memcpy(stream->ring + w * (size_t)ch, data, first * (size_t)ch * sizeof(float));
    if (to_write > first) {
        memcpy(stream->ring, data + first * (size_t)ch, (to_write - first) * (size_t)ch * sizeof(float));
    }
    atomic_store_explicit(&stream->write_pos, (w + to_write) % cap, memory_order_release);
    return (int)to_write;
}

int aaudio_output_get_sample_rate(const AAudioOutputStream* stream) {
    return stream ? stream->actual_rate : 0;
}

int aaudio_output_get_buffer_size_frames(const AAudioOutputStream* stream) {
    return stream ? stream->buffer_frames : 0;
}

int64_t aaudio_output_get_xrun_count(const AAudioOutputStream* stream) {
    if (!stream) return 0;
    int64_t cb_xruns = (int64_t)atomic_load_explicit(&stream->xrun_count, memory_order_relaxed);
    int64_t hw_xruns = stream->stream ? (int64_t)AAudioStream_getXRunCount(stream->stream) : 0;
    return cb_xruns > hw_xruns ? cb_xruns : hw_xruns;
}

int64_t aaudio_output_get_frames_written(const AAudioOutputStream* stream) {
    return stream ? (int64_t)atomic_load_explicit(&stream->frames_consumed, memory_order_relaxed) : 0;
}

double aaudio_output_get_latency_ms(const AAudioOutputStream* stream) {
    if (!stream || !stream->stream || stream->actual_rate <= 0) return -1.0;
    return (double)stream->buffer_frames * 1000.0 / (double)stream->actual_rate;
}

int aaudio_output_has_error(const AAudioOutputStream* stream) {
    return stream ? atomic_load_explicit(&stream->error_flag, memory_order_acquire) : 1;
}
