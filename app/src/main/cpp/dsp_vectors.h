#ifndef MONSTER_DSP_VECTORS_H
#define MONSTER_DSP_VECTORS_H

// SIMDe is optional and only used for host parity tests. Android builds
// use the platform intrinsics directly, with a scalar reference switch.
#if defined(MM_DSP_SIMDE)
#define SIMDE_ENABLE_NATIVE_ALIASES
#include <simde/arm/neon.h>
#define MM_DSP_NEON 1
#elif defined(__aarch64__) && !defined(MM_DSP_SCALAR)
#include <arm_neon.h>
#define MM_DSP_NEON 1
#else
#define MM_DSP_NEON 0
#endif

#if MM_DSP_NEON
static inline float32x4_t finite4(float32x4_t x) {
    uint32x4_t bits = vreinterpretq_u32_f32(vabsq_f32(x));
    return vbslq_f32(vcltq_u32(bits,vdupq_n_u32(0x7f800000)),x,vdupq_n_f32(0));
}

// Same bounds, nonfinite and denormal handling as feedback_sample().
static inline float32x4_t feedback4(float32x4_t x) {
    x = finite4(x);
    x = vbslq_f32(vcgeq_f32(vabsq_f32(x),vdupq_n_f32(1.e-15f)),x,vdupq_n_f32(0));
    return vmaxq_f32(vdupq_n_f32(-64.f),vminq_f32(vdupq_n_f32(64.f),x));
}
#endif
#endif
