#!/bin/sh
set -eu
cd "$(dirname "$0")"
src=../../main/cpp
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
for test in *_test.c; do
    set --
    if [ "$test" = stream_test.c ] && [ "$(uname -s)" = Linux ]; then
        set -- -DCOUNT_ALLOCATIONS -Wl,--wrap=malloc,--wrap=calloc,--wrap=realloc
    fi
    "${CC:-cc}" -std=gnu11 -O3 -ffast-math -fno-finite-math-only -Wall -Wextra \
        -I"$src" "$@" "$test" "$src/biquad_filter.c" "$src/effects_dsp.c" "$src/fft.c" "$src/resampler.c" \
        -lm -o "$out/test"
    "$out/test"
done
