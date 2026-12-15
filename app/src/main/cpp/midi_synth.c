#include "midi_synth.h"

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

#define MAX_VOICES 64
#define MAX_CHANNELS 16
#define MAX_MIDI_EVENTS 262144

// ============================================================================
// Endian Helpers
// ============================================================================

static inline uint16_t read_u16_be(const uint8_t* p) {
    return (uint16_t)(((uint16_t)p[0] << 8) | (uint16_t)p[1]);
}

static inline uint32_t read_u32_be(const uint8_t* p) {
    return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) |
           ((uint32_t)p[2] << 8) | (uint32_t)p[3];
}

static inline uint16_t read_u16_le(const uint8_t* p) {
    return (uint16_t)((uint16_t)p[0] | ((uint16_t)p[1] << 8));
}

static inline int16_t read_i16_le(const uint8_t* p) {
    return (int16_t)read_u16_le(p);
}

static inline uint32_t read_u32_le(const uint8_t* p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) |
           ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

// ============================================================================
// SoundFont 2.0 (SF2) Data Structures & Loader
// ============================================================================

typedef struct {
    uint16_t preset;
    uint16_t bank;
    uint16_t bag_idx;
} Sf2Preset;

typedef struct {
    uint16_t gen_idx;
} Sf2Bag;

typedef struct {
    uint16_t oper;
    int16_t amount;
} Sf2Gen;

typedef struct {
    uint16_t bag_idx;
} Sf2Inst;

typedef struct {
    uint32_t start;
    uint32_t end;
    uint32_t start_loop;
    uint32_t end_loop;
    uint32_t sample_rate;
    uint8_t original_pitch;
    int8_t correction;
    uint16_t sample_type;
} Sf2SampleHdr;

typedef struct {
    int16_t* smpl_data;
    uint32_t smpl_count;

    Sf2Preset* phdr;
    uint32_t phdr_count;

    Sf2Bag* pbag;
    uint32_t pbag_count;

    Sf2Gen* pgen;
    uint32_t pgen_count;

    Sf2Inst* inst;
    uint32_t inst_count;

    Sf2Bag* ibag;
    uint32_t ibag_count;

    Sf2Gen* igen;
    uint32_t igen_count;

    Sf2SampleHdr* shdr;
    uint32_t shdr_count;
} Sf2Bank;

enum {
    GEN_START_ADDRS_OFFSET = 0,
    GEN_END_ADDRS_OFFSET = 1,
    GEN_STARTLOOP_ADDRS_OFFSET = 2,
    GEN_ENDLOOP_ADDRS_OFFSET = 3,
    GEN_START_ADDRS_COARSE = 4,
    GEN_END_ADDRS_COARSE = 12,
    GEN_PAN = 17,
    GEN_ATTACK_VOL_ENV = 34,
    GEN_DECAY_VOL_ENV = 36,
    GEN_SUSTAIN_VOL_ENV = 37,
    GEN_RELEASE_VOL_ENV = 38,
    GEN_INSTRUMENT = 41,
    GEN_KEY_RANGE = 43,
    GEN_VEL_RANGE = 44,
    GEN_STARTLOOP_ADDRS_COARSE = 45,
    GEN_INITIAL_ATTENUATION = 48,
    GEN_ENDLOOP_ADDRS_COARSE = 50,
    GEN_COARSE_TUNE = 51,
    GEN_FINE_TUNE = 52,
    GEN_SAMPLE_ID = 53,
    GEN_SAMPLE_MODES = 54,
    GEN_SCALE_TUNING = 56,
    GEN_OVERRIDING_ROOT_KEY = 58
};

static void sf2_free(Sf2Bank* bank) {
    if (!bank) return;
    free(bank->smpl_data);
    free(bank->phdr);
    free(bank->pbag);
    free(bank->pgen);
    free(bank->inst);
    free(bank->ibag);
    free(bank->igen);
    free(bank->shdr);
    free(bank);
}

static Sf2Bank* sf2_load(const char* path) {
    if (!path || path[0] == '\0') return NULL;
    FILE* f = fopen(path, "rb");
    if (!f) return NULL;

    fseek(f, 0, SEEK_END);
    long file_len_l = ftell(f);
    if (file_len_l < 12 || file_len_l > 512L * 1024L * 1024L) {
        fclose(f);
        return NULL;
    }
    fseek(f, 0, SEEK_SET);
    size_t file_len = (size_t)file_len_l;

    uint8_t riff_hdr[12];
    if (fread(riff_hdr, 1, 12, f) != 12) {
        fclose(f);
        return NULL;
    }
    if (memcmp(riff_hdr, "RIFF", 4) != 0 || memcmp(riff_hdr + 8, "sfbk", 4) != 0) {
        fclose(f);
        return NULL;
    }

    Sf2Bank* bank = (Sf2Bank*)calloc(1, sizeof(Sf2Bank));
    if (!bank) {
        fclose(f);
        return NULL;
    }

    size_t pos = 12;
    while (pos + 8 <= file_len) {
        uint8_t chdr[8];
        fseek(f, (long)pos, SEEK_SET);
        if (fread(chdr, 1, 8, f) != 8) break;
        uint32_t csize = read_u32_le(chdr + 4);
        size_t data_pos = pos + 8;
        if (data_pos + csize > file_len) csize = (uint32_t)(file_len - data_pos);

        if (memcmp(chdr, "LIST", 4) == 0 && csize >= 4) {
            uint8_t ltype[4];
            if (fread(ltype, 1, 4, f) != 4) break;
            size_t sub_pos = data_pos + 4;
            size_t list_end = data_pos + csize;

            while (sub_pos + 8 <= list_end) {
                uint8_t sh[8];
                fseek(f, (long)sub_pos, SEEK_SET);
                if (fread(sh, 1, 8, f) != 8) break;
                uint32_t ssize = read_u32_le(sh + 4);
                size_t sdata = sub_pos + 8;
                if (sdata + ssize > list_end) ssize = (uint32_t)(list_end - sdata);

                if (memcmp(ltype, "sdta", 4) == 0 && memcmp(sh, "smpl", 4) == 0 && ssize >= 2) {
                    uint32_t cnt = ssize / 2;
                    bank->smpl_data = (int16_t*)malloc(cnt * sizeof(int16_t));
                    if (bank->smpl_data) {
                        if (fread(bank->smpl_data, 2, cnt, f) == cnt) {
                            bank->smpl_count = cnt;
                        } else {
                            free(bank->smpl_data);
                            bank->smpl_data = NULL;
                        }
                    }
                } else if (memcmp(ltype, "pdta", 4) == 0) {
                    uint8_t* buf = (uint8_t*)malloc(ssize);
                    if (buf) {
                        if (fread(buf, 1, ssize, f) == ssize) {
                            if (memcmp(sh, "phdr", 4) == 0) {
                                uint32_t n = ssize / 38;
                                bank->phdr = (Sf2Preset*)calloc(n, sizeof(Sf2Preset));
                                if (bank->phdr) {
                                    bank->phdr_count = n;
                                    for (uint32_t i = 0; i < n; i++) {
                                        const uint8_t* p = buf + i * 38;
                                        bank->phdr[i].preset = read_u16_le(p + 20);
                                        bank->phdr[i].bank = read_u16_le(p + 22);
                                        bank->phdr[i].bag_idx = read_u16_le(p + 24);
                                    }
                                }
                            } else if (memcmp(sh, "pbag", 4) == 0) {
                                uint32_t n = ssize / 4;
                                bank->pbag = (Sf2Bag*)calloc(n, sizeof(Sf2Bag));
                                if (bank->pbag) {
                                    bank->pbag_count = n;
                                    for (uint32_t i = 0; i < n; i++) {
                                        bank->pbag[i].gen_idx = read_u16_le(buf + i * 4);
                                    }
                                }
                            } else if (memcmp(sh, "pgen", 4) == 0) {
                                uint32_t n = ssize / 4;
                                bank->pgen = (Sf2Gen*)calloc(n, sizeof(Sf2Gen));
                                if (bank->pgen) {
                                    bank->pgen_count = n;
                                    for (uint32_t i = 0; i < n; i++) {
                                        bank->pgen[i].oper = read_u16_le(buf + i * 4);
                                        bank->pgen[i].amount = read_i16_le(buf + i * 4 + 2);
                                    }
                                }
                            } else if (memcmp(sh, "inst", 4) == 0) {
                                uint32_t n = ssize / 22;
                                bank->inst = (Sf2Inst*)calloc(n, sizeof(Sf2Inst));
                                if (bank->inst) {
                                    bank->inst_count = n;
                                    for (uint32_t i = 0; i < n; i++) {
                                        bank->inst[i].bag_idx = read_u16_le(buf + i * 22 + 20);
                                    }
                                }
                            } else if (memcmp(sh, "ibag", 4) == 0) {
                                uint32_t n = ssize / 4;
                                bank->ibag = (Sf2Bag*)calloc(n, sizeof(Sf2Bag));
                                if (bank->ibag) {
                                    bank->ibag_count = n;
                                    for (uint32_t i = 0; i < n; i++) {
                                        bank->ibag[i].gen_idx = read_u16_le(buf + i * 4);
                                    }
                                }
                            } else if (memcmp(sh, "igen", 4) == 0) {
                                uint32_t n = ssize / 4;
                                bank->igen = (Sf2Gen*)calloc(n, sizeof(Sf2Gen));
                                if (bank->igen) {
                                    bank->igen_count = n;
                                    for (uint32_t i = 0; i < n; i++) {
                                        bank->igen[i].oper = read_u16_le(buf + i * 4);
                                        bank->igen[i].amount = read_i16_le(buf + i * 4 + 2);
                                    }
                                }
                            } else if (memcmp(sh, "shdr", 4) == 0) {
                                uint32_t n = ssize / 46;
                                bank->shdr = (Sf2SampleHdr*)calloc(n, sizeof(Sf2SampleHdr));
                                if (bank->shdr) {
                                    bank->shdr_count = n;
                                    for (uint32_t i = 0; i < n; i++) {
                                        const uint8_t* p = buf + i * 46;
                                        bank->shdr[i].start = read_u32_le(p + 20);
                                        bank->shdr[i].end = read_u32_le(p + 24);
                                        bank->shdr[i].start_loop = read_u32_le(p + 28);
                                        bank->shdr[i].end_loop = read_u32_le(p + 32);
                                        bank->shdr[i].sample_rate = read_u32_le(p + 36);
                                        bank->shdr[i].original_pitch = p[40];
                                        bank->shdr[i].correction = (int8_t)p[41];
                                        bank->shdr[i].sample_type = read_u16_le(p + 44);
                                    }
                                }
                            }
                        }
                        free(buf);
                    }
                }
                sub_pos = sdata + ssize + (ssize & 1u);
            }
        }
        pos = data_pos + csize + (csize & 1u);
    }

    fclose(f);
    if (!bank->smpl_data || bank->smpl_count == 0 ||
        bank->phdr_count < 2 || bank->inst_count < 2 || bank->shdr_count < 2) {
        sf2_free(bank);
        return NULL;
    }
    return bank;
}

static inline float timecents_to_sec(int16_t tc) {
    if (tc <= -32768) return 0.001f;
    float s = powf(2.0f, (float)tc / 1200.0f);
    return s < 0.001f ? 0.001f : (s > 30.0f ? 30.0f : s);
}

typedef struct {
    int32_t sample_id;
    int32_t key_lo, key_hi;
    int32_t vel_lo, vel_hi;
    int32_t root_key;
    int32_t coarse_tune;
    int32_t fine_tune;
    int32_t scale_tuning;
    int32_t sample_modes;
    int32_t pan;
    int32_t attenuation;
    int32_t attack_tc;
    int32_t decay_tc;
    int32_t sustain_cb;
    int32_t release_tc;
    int32_t start_offset;
    int32_t end_offset;
    int32_t startloop_offset;
    int32_t endloop_offset;
} Sf2ZoneParams;

static void sf2_apply_gen(Sf2ZoneParams* z, const Sf2Gen* g) {
    uint16_t u = (uint16_t)g->amount;
    switch (g->oper) {
        case GEN_START_ADDRS_OFFSET: z->start_offset += g->amount; break;
        case GEN_END_ADDRS_OFFSET: z->end_offset += g->amount; break;
        case GEN_STARTLOOP_ADDRS_OFFSET: z->startloop_offset += g->amount; break;
        case GEN_ENDLOOP_ADDRS_OFFSET: z->endloop_offset += g->amount; break;
        case GEN_START_ADDRS_COARSE: z->start_offset += (int32_t)g->amount * 32768; break;
        case GEN_END_ADDRS_COARSE: z->end_offset += (int32_t)g->amount * 32768; break;
        case GEN_STARTLOOP_ADDRS_COARSE: z->startloop_offset += (int32_t)g->amount * 32768; break;
        case GEN_ENDLOOP_ADDRS_COARSE: z->endloop_offset += (int32_t)g->amount * 32768; break;
        case GEN_PAN: z->pan = g->amount; break;
        case GEN_ATTACK_VOL_ENV: z->attack_tc = g->amount; break;
        case GEN_DECAY_VOL_ENV: z->decay_tc = g->amount; break;
        case GEN_SUSTAIN_VOL_ENV: z->sustain_cb = g->amount; break;
        case GEN_RELEASE_VOL_ENV: z->release_tc = g->amount; break;
        case GEN_KEY_RANGE:
            z->key_lo = (int32_t)(u & 0xFF);
            z->key_hi = (int32_t)((u >> 8) & 0xFF);
            break;
        case GEN_VEL_RANGE:
            z->vel_lo = (int32_t)(u & 0xFF);
            z->vel_hi = (int32_t)((u >> 8) & 0xFF);
            break;
        case GEN_INITIAL_ATTENUATION: z->attenuation = g->amount; break;
        case GEN_COARSE_TUNE: z->coarse_tune = g->amount; break;
        case GEN_FINE_TUNE: z->fine_tune = g->amount; break;
        case GEN_SAMPLE_ID: z->sample_id = (int32_t)u; break;
        case GEN_SAMPLE_MODES: z->sample_modes = g->amount; break;
        case GEN_SCALE_TUNING: z->scale_tuning = g->amount; break;
        case GEN_OVERRIDING_ROOT_KEY: z->root_key = g->amount; break;
        default: break;
    }
}

static void sf2_zone_defaults(Sf2ZoneParams* z) {
    memset(z, 0, sizeof(*z));
    z->sample_id = -1;
    z->key_lo = 0; z->key_hi = 127;
    z->vel_lo = 0; z->vel_hi = 127;
    z->root_key = -1;
    z->scale_tuning = 100;
    z->attack_tc = -12000;
    z->decay_tc = -12000;
    z->sustain_cb = 0;
    z->release_tc = -12000;
}

static int sf2_find_zone(const Sf2Bank* bank, uint16_t req_bank, uint16_t req_preset,
                         int key, int vel, Sf2ZoneParams* out) {
    if (!bank || bank->phdr_count < 2) return 0;

    int32_t preset_idx = -1;
    for (uint32_t i = 0; i + 1 < bank->phdr_count; i++) {
        if (bank->phdr[i].bank == req_bank && bank->phdr[i].preset == req_preset) {
            preset_idx = (int32_t)i;
            break;
        }
    }
    if (preset_idx < 0 && req_bank != 0 && req_bank != 128) {
        for (uint32_t i = 0; i + 1 < bank->phdr_count; i++) {
            if (bank->phdr[i].bank == 0 && bank->phdr[i].preset == req_preset) {
                preset_idx = (int32_t)i;
                break;
            }
        }
    }
    if (preset_idx < 0) {
        for (uint32_t i = 0; i + 1 < bank->phdr_count; i++) {
            if (bank->phdr[i].bank == req_bank && bank->phdr[i].preset == 0) {
                preset_idx = (int32_t)i;
                break;
            }
        }
    }
    if (preset_idx < 0) preset_idx = 0;

    uint16_t pbag_start = bank->phdr[preset_idx].bag_idx;
    uint16_t pbag_end = bank->phdr[preset_idx + 1].bag_idx;
    if (pbag_end > bank->pbag_count) pbag_end = (uint16_t)bank->pbag_count;

    // Check for preset global zone (first pbag without GEN_INSTRUMENT)
    int32_t p_global_start = -1, p_global_end = -1;
    if (pbag_start < pbag_end && pbag_start + 1 < bank->pbag_count) {
        uint16_t g0 = bank->pbag[pbag_start].gen_idx;
        uint16_t g1 = bank->pbag[pbag_start + 1].gen_idx;
        if (g1 > bank->pgen_count) g1 = (uint16_t)bank->pgen_count;
        int has_inst = 0;
        for (uint16_t g = g0; g < g1; g++) {
            if (bank->pgen[g].oper == GEN_INSTRUMENT) { has_inst = 1; break; }
        }
        if (!has_inst) {
            p_global_start = g0;
            p_global_end = g1;
        }
    }

    for (uint16_t pb = pbag_start; pb < pbag_end && pb + 1 < bank->pbag_count; pb++) {
        uint16_t pg0 = bank->pbag[pb].gen_idx;
        uint16_t pg1 = bank->pbag[pb + 1].gen_idx;
        if (pg1 > bank->pgen_count) pg1 = (uint16_t)bank->pgen_count;

        int32_t inst_id = -1;
        int p_klo = 0, p_khi = 127, p_vlo = 0, p_vhi = 127;
        for (uint16_t g = pg0; g < pg1; g++) {
            uint16_t u = (uint16_t)bank->pgen[g].amount;
            if (bank->pgen[g].oper == GEN_INSTRUMENT) inst_id = (int32_t)u;
            else if (bank->pgen[g].oper == GEN_KEY_RANGE) {
                p_klo = u & 0xFF; p_khi = (u >> 8) & 0xFF;
            } else if (bank->pgen[g].oper == GEN_VEL_RANGE) {
                p_vlo = u & 0xFF; p_vhi = (u >> 8) & 0xFF;
            }
        }
        if (inst_id < 0 || (uint32_t)inst_id + 1 >= bank->inst_count) continue;
        if (key < p_klo || key > p_khi || vel < p_vlo || vel > p_vhi) continue;

        uint16_t ibag_start = bank->inst[inst_id].bag_idx;
        uint16_t ibag_end = bank->inst[inst_id + 1].bag_idx;
        if (ibag_end > bank->ibag_count) ibag_end = (uint16_t)bank->ibag_count;

        int32_t i_global_start = -1, i_global_end = -1;
        if (ibag_start < ibag_end && ibag_start + 1 < bank->ibag_count) {
            uint16_t g0 = bank->ibag[ibag_start].gen_idx;
            uint16_t g1 = bank->ibag[ibag_start + 1].gen_idx;
            if (g1 > bank->igen_count) g1 = (uint16_t)bank->igen_count;
            int has_smpl = 0;
            for (uint16_t g = g0; g < g1; g++) {
                if (bank->igen[g].oper == GEN_SAMPLE_ID) { has_smpl = 1; break; }
            }
            if (!has_smpl) {
                i_global_start = g0;
                i_global_end = g1;
            }
        }

        for (uint16_t ib = ibag_start; ib < ibag_end && ib + 1 < bank->ibag_count; ib++) {
            uint16_t ig0 = bank->ibag[ib].gen_idx;
            uint16_t ig1 = bank->ibag[ib + 1].gen_idx;
            if (ig1 > bank->igen_count) ig1 = (uint16_t)bank->igen_count;

            Sf2ZoneParams z;
            sf2_zone_defaults(&z);
            if (i_global_start >= 0) {
                for (int32_t g = i_global_start; g < i_global_end; g++) {
                    sf2_apply_gen(&z, &bank->igen[g]);
                }
            }
            for (uint16_t g = ig0; g < ig1; g++) {
                sf2_apply_gen(&z, &bank->igen[g]);
            }
            if (z.sample_id < 0 || (uint32_t)z.sample_id >= bank->shdr_count) continue;
            if (key < z.key_lo || key > z.key_hi || vel < z.vel_lo || vel > z.vel_hi) continue;

            // Add preset-level relative modifiers (attack/decay/release/tune/attenuation/pan)
            Sf2ZoneParams pmod;
            memset(&pmod, 0, sizeof(pmod));
            if (p_global_start >= 0) {
                for (int32_t g = p_global_start; g < p_global_end; g++) {
                    sf2_apply_gen(&pmod, &bank->pgen[g]);
                }
            }
            for (uint16_t g = pg0; g < pg1; g++) {
                if (bank->pgen[g].oper != GEN_KEY_RANGE &&
                    bank->pgen[g].oper != GEN_VEL_RANGE &&
                    bank->pgen[g].oper != GEN_INSTRUMENT) {
                    sf2_apply_gen(&pmod, &bank->pgen[g]);
                }
            }
            z.coarse_tune += pmod.coarse_tune;
            z.fine_tune += pmod.fine_tune;
            z.attenuation += pmod.attenuation;
            z.pan += pmod.pan;
            z.attack_tc += pmod.attack_tc;
            z.decay_tc += pmod.decay_tc;
            z.sustain_cb += pmod.sustain_cb;
            z.release_tc += pmod.release_tc;

            *out = z;
            return 1;
        }
    }
    return 0;
}

// ============================================================================
// Standard MIDI File (SMF) Parser
// ============================================================================

enum {
    EV_NOTE_OFF = 0,
    EV_NOTE_ON = 1,
    EV_CC = 2,
    EV_PROGRAM = 3,
    EV_PITCH_BEND = 4,
    EV_TEMPO = 5
};

typedef struct {
    uint64_t tick;
    int64_t frame;
    uint32_t seq;
    uint8_t type;
    uint8_t channel;
    uint8_t data1;
    uint8_t data2;
    uint32_t tempo_us;
} MidiEvent;

typedef struct {
    uint64_t tick;
    uint32_t tempo_us;
} TempoPoint;

static uint32_t read_vlq(const uint8_t* data, size_t size, size_t* pos) {
    uint32_t val = 0;
    for (int i = 0; i < 4 && *pos < size; i++) {
        uint8_t b = data[(*pos)++];
        val = (val << 7) | (b & 0x7Fu);
        if ((b & 0x80u) == 0) break;
    }
    return val;
}

static int cmp_midi_events(const void* a, const void* b) {
    const MidiEvent* ea = (const MidiEvent*)a;
    const MidiEvent* eb = (const MidiEvent*)b;
    if (ea->tick < eb->tick) return -1;
    if (ea->tick > eb->tick) return 1;
    if (ea->seq < eb->seq) return -1;
    if (ea->seq > eb->seq) return 1;
    return 0;
}

// ============================================================================
// Polyphonic Voice & Channel State
// ============================================================================

enum {
    ENV_ATTACK = 0,
    ENV_DECAY = 1,
    ENV_SUSTAIN = 2,
    ENV_RELEASE = 3,
    ENV_OFF = 4
};

typedef struct {
    uint8_t program;
    uint8_t bank_msb;
    uint8_t bank_lsb;
    uint8_t volume;     // CC 7 (0..127)
    uint8_t expression; // CC 11 (0..127)
    uint8_t pan;        // CC 10 (0..127, 64=center)
    uint8_t sustain;    // CC 64 (>=64 on)
    float pitch_bend;   // -2.0 .. +2.0 semitones
} MidiChannelState;

typedef struct {
    int active;
    int sustained_off;
    uint8_t channel;
    uint8_t note;
    uint8_t velocity;
    uint32_t age;

    // Envelope
    int env_stage;
    float env_level;
    float attack_step;
    float decay_step;
    float sustain_level;
    float release_step;

    // Sample playback (SF2) or fallback synth
    int use_sf2;
    int32_t sample_id;
    uint32_t s_start;
    uint32_t s_end;
    uint32_t s_loop_start;
    uint32_t s_loop_end;
    int sample_modes;
    double pos;
    double base_step;

    // Fallback synth oscillator
    double phase;
    double freq;
    int is_drum;

    // Gain & Pan
    float gain;
    float pan_l;
    float pan_r;
} SynthVoice;

struct MidiSynthContext {
    Sf2Bank* sf2;
    MidiEvent* events;
    uint32_t event_count;
    uint32_t event_cursor;
    int64_t current_frame;
    int64_t total_frames;

    MidiChannelState channels[MAX_CHANNELS];
    SynthVoice voices[MAX_VOICES];
    uint32_t voice_age_counter;
};

static void reset_channels_and_voices(MidiSynthContext* ctx) {
    memset(ctx->voices, 0, sizeof(ctx->voices));
    for (int i = 0; i < MAX_CHANNELS; i++) {
        ctx->channels[i].program = 0;
        ctx->channels[i].bank_msb = 0;
        ctx->channels[i].bank_lsb = 0;
        ctx->channels[i].volume = 100;
        ctx->channels[i].expression = 127;
        ctx->channels[i].pan = 64;
        ctx->channels[i].sustain = 0;
        ctx->channels[i].pitch_bend = 0.0f;
    }
}

static SynthVoice* alloc_voice(MidiSynthContext* ctx) {
    int best = -1;
    for (int i = 0; i < MAX_VOICES; i++) {
        if (!ctx->voices[i].active) return &ctx->voices[i];
    }
    // Steal oldest releasing voice first, else oldest voice
    uint32_t min_age = 0xFFFFFFFFu;
    for (int i = 0; i < MAX_VOICES; i++) {
        if (ctx->voices[i].env_stage == ENV_RELEASE && ctx->voices[i].age < min_age) {
            min_age = ctx->voices[i].age;
            best = i;
        }
    }
    if (best < 0) {
        min_age = 0xFFFFFFFFu;
        for (int i = 0; i < MAX_VOICES; i++) {
            if (ctx->voices[i].age < min_age) {
                min_age = ctx->voices[i].age;
                best = i;
            }
        }
    }
    return best >= 0 ? &ctx->voices[best] : &ctx->voices[0];
}

static void trigger_note_on(MidiSynthContext* ctx, uint8_t ch, uint8_t note, uint8_t vel) {
    if (vel == 0) return;
    SynthVoice* v = alloc_voice(ctx);
    memset(v, 0, sizeof(*v));
    v->active = 1;
    v->sustained_off = 0;
    v->channel = ch;
    v->note = note;
    v->velocity = vel;
    v->age = ++ctx->voice_age_counter;
    v->env_stage = ENV_ATTACK;
    v->env_level = 0.0f;

    float vel_gain = ((float)vel / 127.0f);
    vel_gain = vel_gain * vel_gain;

    if (ctx->sf2) {
        uint16_t bank = (ch == 9) ? 128 : (uint16_t)ctx->channels[ch].bank_msb;
        uint16_t preset = (ch == 9) ? 0 : (uint16_t)ctx->channels[ch].program;
        Sf2ZoneParams z;
        if (sf2_find_zone(ctx->sf2, bank, preset, note, vel, &z)) {
            const Sf2SampleHdr* sh = &ctx->sf2->shdr[z.sample_id];
            int64_t s_start = (int64_t)sh->start + z.start_offset;
            int64_t s_end = (int64_t)sh->end + z.end_offset;
            int64_t l_start = (int64_t)sh->start_loop + z.startloop_offset;
            int64_t l_end = (int64_t)sh->end_loop + z.endloop_offset;
            if (s_start < 0) s_start = 0;
            if (s_end > (int64_t)ctx->sf2->smpl_count) s_end = (int64_t)ctx->sf2->smpl_count;
            if (s_end > s_start + 1) {
                v->use_sf2 = 1;
                v->sample_id = z.sample_id;
                v->s_start = (uint32_t)s_start;
                v->s_end = (uint32_t)s_end;
                v->s_loop_start = (uint32_t)((l_start >= s_start && l_start < s_end) ? l_start : s_start);
                v->s_loop_end = (uint32_t)((l_end > v->s_loop_start && l_end <= s_end) ? l_end : s_end);
                v->sample_modes = z.sample_modes;
                v->pos = (double)s_start;

                int root = (z.root_key >= 0 && z.root_key <= 127) ? z.root_key : sh->original_pitch;
                double semitones = ((double)(note - root) * (z.scale_tuning / 100.0)) +
                                   (double)z.coarse_tune +
                                   ((double)z.fine_tune + (double)sh->correction) / 100.0;
                double sr_ratio = (sh->sample_rate > 0 ? (double)sh->sample_rate : 44100.0) / (double)MIDI_SAMPLE_RATE;
                v->base_step = sr_ratio * pow(2.0, semitones / 12.0);

                float atten_db = (float)z.attenuation * 0.1f;
                float atten_lin = powf(10.0f, -atten_db / 20.0f);
                v->gain = 0.35f * vel_gain * atten_lin;

                float atk_s = timecents_to_sec((int16_t)z.attack_tc);
                float dec_s = timecents_to_sec((int16_t)z.decay_tc);
                float rel_s = timecents_to_sec((int16_t)z.release_tc);
                if (rel_s < 0.03f) rel_s = 0.03f;
                float sus_db = (float)(z.sustain_cb < 0 ? 0 : (z.sustain_cb > 1000 ? 1000 : z.sustain_cb)) * 0.1f;
                v->sustain_level = powf(10.0f, -sus_db / 20.0f);
                v->attack_step = 1.0f / (atk_s * MIDI_SAMPLE_RATE);
                v->decay_step = (1.0f - v->sustain_level) / (dec_s * MIDI_SAMPLE_RATE);
                v->release_step = 1.0f / (rel_s * MIDI_SAMPLE_RATE);

                float pan = (float)z.pan / 500.0f; // -1..1
                if (pan < -1.0f) pan = -1.0f;
                if (pan > 1.0f) pan = 1.0f;
                float angle = (pan + 1.0f) * 0.25f * (float)M_PI;
                v->pan_l = cosf(angle);
                v->pan_r = sinf(angle);
                return;
            }
        }
    }

    // Fallback built-in polyphonic synthesizer
    v->use_sf2 = 0;
    v->is_drum = (ch == 9) ? 1 : 0;
    v->freq = 440.0 * pow(2.0, ((double)note - 69.0) / 12.0);
    v->phase = 0.0;
    v->gain = 0.22f * vel_gain;
    v->pan_l = 0.707f;
    v->pan_r = 0.707f;
    if (v->is_drum) {
        v->attack_step = 1.0f / (0.002f * MIDI_SAMPLE_RATE);
        v->decay_step = 1.0f / (0.14f * MIDI_SAMPLE_RATE);
        v->sustain_level = 0.0f;
        v->release_step = 1.0f / (0.08f * MIDI_SAMPLE_RATE);
    } else {
        v->attack_step = 1.0f / (0.008f * MIDI_SAMPLE_RATE);
        v->decay_step = 1.0f / (0.45f * MIDI_SAMPLE_RATE);
        v->sustain_level = 0.55f;
        v->release_step = 1.0f / (0.18f * MIDI_SAMPLE_RATE);
    }
}

static void trigger_note_off(MidiSynthContext* ctx, uint8_t ch, uint8_t note) {
    for (int i = 0; i < MAX_VOICES; i++) {
        SynthVoice* v = &ctx->voices[i];
        if (v->active && v->channel == ch && v->note == note && v->env_stage < ENV_RELEASE) {
            if (ctx->channels[ch].sustain >= 64) {
                v->sustained_off = 1;
            } else {
                v->env_stage = ENV_RELEASE;
            }
        }
    }
}

static void process_midi_event(MidiSynthContext* ctx, const MidiEvent* ev, int allow_notes) {
    uint8_t ch = ev->channel & 0x0Fu;
    switch (ev->type) {
        case EV_NOTE_ON:
            if (allow_notes) {
                if (ev->data2 == 0) trigger_note_off(ctx, ch, ev->data1);
                else trigger_note_on(ctx, ch, ev->data1, ev->data2);
            }
            break;
        case EV_NOTE_OFF:
            if (allow_notes) trigger_note_off(ctx, ch, ev->data1);
            break;
        case EV_PROGRAM:
            ctx->channels[ch].program = ev->data1 & 0x7Fu;
            break;
        case EV_PITCH_BEND: {
            int raw = ((int)ev->data2 << 7) | (int)ev->data1;
            ctx->channels[ch].pitch_bend = ((float)(raw - 8192) / 8192.0f) * 2.0f;
            break;
        }
        case EV_CC:
            switch (ev->data1) {
                case 0: ctx->channels[ch].bank_msb = ev->data2 & 0x7Fu; break;
                case 32: ctx->channels[ch].bank_lsb = ev->data2 & 0x7Fu; break;
                case 7: ctx->channels[ch].volume = ev->data2 & 0x7Fu; break;
                case 10: ctx->channels[ch].pan = ev->data2 & 0x7Fu; break;
                case 11: ctx->channels[ch].expression = ev->data2 & 0x7Fu; break;
                case 64:
                    ctx->channels[ch].sustain = ev->data2 & 0x7Fu;
                    if (ctx->channels[ch].sustain < 64 && allow_notes) {
                        for (int i = 0; i < MAX_VOICES; i++) {
                            if (ctx->voices[i].active && ctx->voices[i].channel == ch &&
                                ctx->voices[i].sustained_off && ctx->voices[i].env_stage < ENV_RELEASE) {
                                ctx->voices[i].sustained_off = 0;
                                ctx->voices[i].env_stage = ENV_RELEASE;
                            }
                        }
                    }
                    break;
                case 120: // All sound off
                    for (int i = 0; i < MAX_VOICES; i++) {
                        if (ctx->voices[i].channel == ch) ctx->voices[i].active = 0;
                    }
                    break;
                case 123: // All notes off
                    for (int i = 0; i < MAX_VOICES; i++) {
                        if (ctx->voices[i].active && ctx->voices[i].channel == ch) {
                            ctx->voices[i].env_stage = ENV_RELEASE;
                        }
                    }
                    break;
                default: break;
            }
            break;
        default: break;
    }
}

// ============================================================================
// Public API
// ============================================================================

MidiSynthContext* midi_synth_create(const uint8_t* midi_data, size_t midi_size, const char* sf2_path) {
    if (!midi_data || midi_size < 14) return NULL;
    if (memcmp(midi_data, "MThd", 4) != 0) return NULL;

    uint32_t hdr_len = read_u32_be(midi_data + 4);
    if (hdr_len < 6 || 8 + hdr_len > midi_size) return NULL;

    uint16_t ntrks = read_u16_be(midi_data + 10);
    int16_t division = (int16_t)read_u16_be(midi_data + 12);
    double ppqn = (division > 0) ? (double)division : 480.0;

    uint32_t cap = 4096;
    MidiEvent* events = (MidiEvent*)malloc(cap * sizeof(MidiEvent));
    TempoPoint* tempos = (TempoPoint*)malloc(1024 * sizeof(TempoPoint));
    if (!events || !tempos) {
        free(events);
        free(tempos);
        return NULL;
    }
    uint32_t ev_count = 0;
    uint32_t tempo_count = 1;
    tempos[0].tick = 0;
    tempos[0].tempo_us = 500000; // Default 120 BPM

    size_t pos = 8 + hdr_len;
    uint64_t max_tick = 0;
    uint32_t seq = 0;

    for (uint16_t t = 0; t < ntrks && pos + 8 <= midi_size; t++) {
        if (memcmp(midi_data + pos, "MTrk", 4) != 0) {
            uint32_t skip = read_u32_be(midi_data + pos + 4);
            pos += 8 + skip;
            continue;
        }
        uint32_t trk_len = read_u32_be(midi_data + pos + 4);
        size_t trk_start = pos + 8;
        size_t trk_end = trk_start + trk_len;
        if (trk_end > midi_size) trk_end = midi_size;

        size_t p = trk_start;
        uint64_t tick = 0;
        uint8_t running_status = 0;

        while (p < trk_end) {
            tick += read_vlq(midi_data, trk_end, &p);
            if (p >= trk_end) break;

            uint8_t status = midi_data[p];
            if (status < 0x80) {
                if (running_status == 0) break;
                status = running_status;
            } else {
                p++;
                if (status < 0xF0) running_status = status;
            }

            if (status == 0xFF) {
                if (p >= trk_end) break;
                uint8_t meta_type = midi_data[p++];
                uint32_t meta_len = read_vlq(midi_data, trk_end, &p);
                if (meta_type == 0x51 && meta_len == 3 && p + 3 <= trk_end) {
                    uint32_t us = ((uint32_t)midi_data[p] << 16) |
                                  ((uint32_t)midi_data[p + 1] << 8) |
                                  (uint32_t)midi_data[p + 2];
                    if (us > 0 && tempo_count < 1024) {
                        tempos[tempo_count].tick = tick;
                        tempos[tempo_count].tempo_us = us;
                        tempo_count++;
                    }
                } else if (meta_type == 0x2F) {
                    p += (p + meta_len <= trk_end) ? meta_len : (trk_end - p);
                    break;
                }
                p += (p + meta_len <= trk_end) ? meta_len : (trk_end - p);
            } else if (status == 0xF0 || status == 0xF7) {
                uint32_t syx_len = read_vlq(midi_data, trk_end, &p);
                p += (p + syx_len <= trk_end) ? syx_len : (trk_end - p);
            } else {
                uint8_t hi = status & 0xF0u;
                uint8_t ch = status & 0x0Fu;
                uint8_t d1 = (p < trk_end) ? midi_data[p++] : 0;
                uint8_t d2 = 0;
                if (hi != 0xC0 && hi != 0xD0) {
                    d2 = (p < trk_end) ? midi_data[p++] : 0;
                }

                if (ev_count < MAX_MIDI_EVENTS) {
                    if (ev_count >= cap) {
                        cap *= 2;
                        MidiEvent* tmp = (MidiEvent*)realloc(events, cap * sizeof(MidiEvent));
                        if (!tmp) break;
                        events = tmp;
                    }
                    MidiEvent* e = &events[ev_count];
                    e->tick = tick;
                    e->frame = 0;
                    e->seq = seq++;
                    e->channel = ch;
                    e->data1 = d1;
                    e->data2 = d2;
                    e->tempo_us = 0;
                    int valid = 1;
                    if (hi == 0x80) e->type = EV_NOTE_OFF;
                    else if (hi == 0x90) e->type = EV_NOTE_ON;
                    else if (hi == 0xB0) e->type = EV_CC;
                    else if (hi == 0xC0) e->type = EV_PROGRAM;
                    else if (hi == 0xE0) e->type = EV_PITCH_BEND;
                    else valid = 0;
                    if (valid) ev_count++;
                }
            }
        }
        if (tick > max_tick) max_tick = tick;
        pos = trk_end;
    }

    if (ev_count > 1) {
        qsort(events, ev_count, sizeof(MidiEvent), cmp_midi_events);
    }

    // Sort tempo points by tick
    for (uint32_t i = 1; i < tempo_count; i++) {
        TempoPoint key = tempos[i];
        int j = (int)i - 1;
        while (j >= 0 && tempos[j].tick > key.tick) {
            tempos[j + 1] = tempos[j];
            j--;
        }
        tempos[j + 1] = key;
    }

    // Convert ticks to exact audio frames using tempo map
    uint32_t t_idx = 0;
    uint64_t prev_tick = 0;
    double accum_frames = 0.0;
    uint32_t cur_tempo = tempos[0].tempo_us;

    for (uint32_t i = 0; i < ev_count; i++) {
        uint64_t target_tick = events[i].tick;
        while (t_idx + 1 < tempo_count && tempos[t_idx + 1].tick <= target_tick) {
            t_idx++;
            uint64_t dt = tempos[t_idx].tick - prev_tick;
            accum_frames += ((double)dt * (double)cur_tempo / 1000000.0 / ppqn) * (double)MIDI_SAMPLE_RATE;
            prev_tick = tempos[t_idx].tick;
            cur_tempo = tempos[t_idx].tempo_us;
        }
        uint64_t dt = target_tick - prev_tick;
        double f = accum_frames + ((double)dt * (double)cur_tempo / 1000000.0 / ppqn) * (double)MIDI_SAMPLE_RATE;
        events[i].frame = (int64_t)(f + 0.5);
    }

    while (t_idx + 1 < tempo_count && tempos[t_idx + 1].tick <= max_tick) {
        t_idx++;
        uint64_t dt = tempos[t_idx].tick - prev_tick;
        accum_frames += ((double)dt * (double)cur_tempo / 1000000.0 / ppqn) * (double)MIDI_SAMPLE_RATE;
        prev_tick = tempos[t_idx].tick;
        cur_tempo = tempos[t_idx].tempo_us;
    }
    double total_f = accum_frames + ((double)(max_tick - prev_tick) * (double)cur_tempo / 1000000.0 / ppqn) * (double)MIDI_SAMPLE_RATE;
    free(tempos);

    MidiSynthContext* ctx = (MidiSynthContext*)calloc(1, sizeof(MidiSynthContext));
    if (!ctx) {
        free(events);
        return NULL;
    }
    ctx->events = events;
    ctx->event_count = ev_count;
    ctx->total_frames = (int64_t)(total_f + 0.5) + MIDI_SAMPLE_RATE / 2; // +0.5s release tail
    if (ctx->total_frames < MIDI_SAMPLE_RATE) ctx->total_frames = MIDI_SAMPLE_RATE;
    ctx->sf2 = sf2_load(sf2_path);
    reset_channels_and_voices(ctx);
    return ctx;
}

int64_t midi_synth_get_total_frames(const MidiSynthContext* ctx) {
    return ctx ? ctx->total_frames : 0;
}

void midi_synth_seek(MidiSynthContext* ctx, int64_t target_frame) {
    if (!ctx) return;
    if (target_frame < 0) target_frame = 0;
    if (target_frame > ctx->total_frames) target_frame = ctx->total_frames;

    reset_channels_and_voices(ctx);
    ctx->current_frame = target_frame;
    ctx->event_cursor = 0;

    while (ctx->event_cursor < ctx->event_count &&
           ctx->events[ctx->event_cursor].frame <= target_frame) {
        process_midi_event(ctx, &ctx->events[ctx->event_cursor], 0);
        ctx->event_cursor++;
    }
}

int midi_synth_render(MidiSynthContext* ctx, int16_t* out_pcm, int num_frames) {
    if (!ctx || !out_pcm || num_frames <= 0) return 0;
    if (ctx->current_frame >= ctx->total_frames) return 0;

    int64_t remaining = ctx->total_frames - ctx->current_frame;
    int frames_to_render = (remaining < num_frames) ? (int)remaining : num_frames;

    for (int f = 0; f < frames_to_render; f++) {
        while (ctx->event_cursor < ctx->event_count &&
               ctx->events[ctx->event_cursor].frame <= ctx->current_frame) {
            process_midi_event(ctx, &ctx->events[ctx->event_cursor], 1);
            ctx->event_cursor++;
        }

        float mix_l = 0.0f;
        float mix_r = 0.0f;

        for (int i = 0; i < MAX_VOICES; i++) {
            SynthVoice* v = &ctx->voices[i];
            if (!v->active) continue;

            // Advance ADSR envelope
            switch (v->env_stage) {
                case ENV_ATTACK:
                    v->env_level += v->attack_step;
                    if (v->env_level >= 1.0f) {
                        v->env_level = 1.0f;
                        v->env_stage = ENV_DECAY;
                    }
                    break;
                case ENV_DECAY:
                    v->env_level -= v->decay_step;
                    if (v->env_level <= v->sustain_level) {
                        v->env_level = v->sustain_level;
                        v->env_stage = ENV_SUSTAIN;
                    }
                    break;
                case ENV_SUSTAIN:
                    break;
                case ENV_RELEASE:
                    v->env_level -= v->release_step;
                    if (v->env_level <= 0.0001f) {
                        v->active = 0;
                        continue;
                    }
                    break;
                default:
                    v->active = 0;
                    continue;
            }

            float sample = 0.0f;
            if (v->use_sf2 && ctx->sf2 && ctx->sf2->smpl_data) {
                uint32_t idx0 = (uint32_t)v->pos;
                if (idx0 >= v->s_end) {
                    v->active = 0;
                    continue;
                }
                uint32_t idx1 = idx0 + 1;
                if (idx1 >= v->s_end) idx1 = idx0;
                float frac = (float)(v->pos - (double)idx0);
                float s0 = (float)ctx->sf2->smpl_data[idx0] / 32768.0f;
                float s1 = (float)ctx->sf2->smpl_data[idx1] / 32768.0f;
                sample = s0 + (s1 - s0) * frac;

                double pitch_ratio = pow(2.0, (double)ctx->channels[v->channel].pitch_bend / 12.0);
                v->pos += v->base_step * pitch_ratio;

                int should_loop = (v->sample_modes == 1) ||
                                  (v->sample_modes == 3 && v->env_stage < ENV_RELEASE);
                if (should_loop && v->s_loop_end > v->s_loop_start && v->pos >= (double)v->s_loop_end) {
                    double loop_len = (double)(v->s_loop_end - v->s_loop_start);
                    v->pos -= loop_len * floor((v->pos - (double)v->s_loop_start) / loop_len);
                } else if (v->pos >= (double)v->s_end) {
                    v->active = 0;
                    continue;
                }
            } else {
                // Built-in fallback synth
                if (v->is_drum) {
                    uint32_t r = (uint32_t)(v->phase * 1103515245.0 + 12345.0);
                    float noise = ((float)(r & 0xFFFFu) / 32768.0f) - 1.0f;
                    float body = sinf((float)(2.0 * M_PI * v->phase));
                    sample = (v->note == 35 || v->note == 36) ? (body * 0.8f + noise * 0.2f)
                                                              : (noise * 0.65f + body * 0.35f);
                    v->phase += (v->note == 35 || v->note == 36) ? (75.0 / MIDI_SAMPLE_RATE)
                                                                 : (180.0 / MIDI_SAMPLE_RATE);
                } else {
                    double pitch_ratio = pow(2.0, (double)ctx->channels[v->channel].pitch_bend / 12.0);
                    double p = v->phase;
                    float s1 = sinf((float)(2.0 * M_PI * p));
                    float s2 = 0.35f * sinf((float)(4.0 * M_PI * p));
                    float s3 = 0.15f * sinf((float)(6.0 * M_PI * p));
                    sample = (s1 + s2 + s3) * 0.7f;
                    v->phase += (v->freq * pitch_ratio) / (double)MIDI_SAMPLE_RATE;
                    if (v->phase >= 1.0) v->phase -= floor(v->phase);
                }
            }

            MidiChannelState* ch = &ctx->channels[v->channel];
            float ch_vol = ((float)ch->volume / 127.0f) * ((float)ch->expression / 127.0f);
            float ch_pan = (float)ch->pan / 127.0f; // 0..1
            float g = sample * v->env_level * v->gain * ch_vol;
            mix_l += g * v->pan_l * (1.0f - ch_pan * 0.5f);
            mix_r += g * v->pan_r * (0.5f + ch_pan * 0.5f);
        }

        // Soft limiter + int16 conversion
        if (mix_l > 1.0f) mix_l = tanhf(mix_l);
        else if (mix_l < -1.0f) mix_l = tanhf(mix_l);
        if (mix_r > 1.0f) mix_r = tanhf(mix_r);
        else if (mix_r < -1.0f) mix_r = tanhf(mix_r);

        out_pcm[f * 2] = (int16_t)(mix_l * 32767.0f);
        out_pcm[f * 2 + 1] = (int16_t)(mix_r * 32767.0f);
        ctx->current_frame++;
    }

    return frames_to_render;
}

int midi_synth_reload_sf2(MidiSynthContext* ctx, const char* sf2_path) {
    if (!ctx) return 0;
    Sf2Bank* new_bank = sf2_load(sf2_path);
    reset_channels_and_voices(ctx);
    sf2_free(ctx->sf2);
    ctx->sf2 = new_bank;
    return (sf2_path == NULL || sf2_path[0] == '\0' || new_bank != NULL) ? 1 : 0;
}

void midi_synth_destroy(MidiSynthContext* ctx) {
    if (!ctx) return;
    sf2_free(ctx->sf2);
    free(ctx->events);
    free(ctx);
}
