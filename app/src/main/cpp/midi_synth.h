#ifndef MONSTER_MIDI_SYNTH_H
#define MONSTER_MIDI_SYNTH_H

#include <stdint.h>
#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

#define MIDI_SAMPLE_RATE 44100
#define MIDI_CHANNELS 2

typedef struct MidiSynthContext MidiSynthContext;

/**
 * Create a MIDI synthesizer context from raw SMF bytes and an optional .sf2 file path.
 * Returns NULL if the MIDI data is invalid or cannot be parsed.
 */
MidiSynthContext* midi_synth_create(const uint8_t* midi_data, size_t midi_size, const char* sf2_path);

/**
 * Returns the total duration of the MIDI song in stereo frames (at 44100 Hz).
 */
int64_t midi_synth_get_total_frames(const MidiSynthContext* ctx);

/**
 * Seek to a specific frame position (at 44100 Hz).
 */
void midi_synth_seek(MidiSynthContext* ctx, int64_t target_frame);

/**
 * Render up to `num_frames` stereo 16-bit signed PCM frames into `out_pcm`.
 * `out_pcm` must hold at least `num_frames * 2` int16_t elements.
 * Returns the actual number of frames rendered (0 when EOF is reached).
 */
int midi_synth_render(MidiSynthContext* ctx, int16_t* out_pcm, int num_frames);

/**
 * Reload or clear the SoundFont (.sf2) at runtime.
 */
int midi_synth_reload_sf2(MidiSynthContext* ctx, const char* sf2_path);

/**
 * Free all resources associated with the MIDI synthesizer context.
 */
void midi_synth_destroy(MidiSynthContext* ctx);

#ifdef __cplusplus
}
#endif

#endif // MONSTER_MIDI_SYNTH_H
