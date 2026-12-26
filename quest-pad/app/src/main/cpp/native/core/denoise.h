/*
 * hakuX native core — a steady noise (a fan, an air conditioner) taken out of
 * a microphone's sound: per band, what is there all the time is learnt, and
 * turned down.
 */
#ifndef NATIVE_CORE_DENOISE_H
#define NATIVE_CORE_DENOISE_H

#include <stdbool.h>
#include <stdint.h>

#define NC_DENOISE_LATE 1024              /* what comes out went in this many frames before */

/* From here on: nothing known of the noise. */
void nc_denoise_reset(void);
/* reduce: how far the noise goes down, in dB (0: not at all, and then nothing
 * else is touched but by the de-esser); over: a noise is taken for this much
 * louder than it is; bands: a band's gain is shared with so many to each side;
 * release_ms: how slowly it falls; deess: the most the hiss of an s is turned
 * down, in dB. */
typedef struct NcDenoise {
    float reduce, over, bands, release_ms, deess;
} NcDenoise;

/* 0 (off) to NC_DENOISE_MOST. */
#define NC_DENOISE_MOST 4
NcDenoise nc_denoise_preset(int strength);

/* n frames, 48 kHz mono, in place. One caller at a time. Returns how loud
 * (32768: the most) what comes out is without any steady noise, whatever is
 * asked for: a noise gate's to go by. */
float nc_denoise(int16_t *pcm, unsigned n, const NcDenoise *how);

#endif
