/*
 * hakuX native core — steady noise out of the microphone (denoise.h).
 *
 * Frames of 1024 with half of the next in each (sine windows in and out).
 * A band's noise is the least its smoothed power has been in the last
 * seconds (Martin's minimum statistics): speech leaves every band free now
 * and then, an air conditioner none. A band is let through by how far it is
 * over its noise (a Wiener gain from Ephraim and Malah's smoothed ratio,
 * which keeps what is left from chirping).
 */
#include "native/core/denoise.h"

#include <math.h>
#include <string.h>

#define N NC_DENOISE_LATE
#define HOP (N / 2)
#define BINS (N / 2 + 1)
#define PARTS 10u                       /* the last seconds, in parts */
#define PART 24u                        /* hops: 256 ms */
#define SMOOTH 0.75f
#define BIAS 2.8f                       /* a noise's mean over its least */
#define HOLD 0.9973f                    /* what a noise was is kept 4 s: phones turn a loud talker down, the noise too */
#define KNOWN 0.99982f                  /* a hop's share: a minute */
#define HELD_MOST 10.0f
#define START 24u                       /* hops: silent while the first of the noise is learnt (a quarter second) */

#define TALK_RELEASE 0.88f              /* a hop's */

/* Some of the noise is left on purpose: an even rest covers what is uneven. */
NcDenoise nc_denoise_preset(int strength)
{
    static const NcDenoise k[NC_DENOISE_MOST + 1] = {   /* the app has the same (RecordOptions.kt) */
        {0, 1, 0, 0, 0}, {6, 0.5f, 2, 40, 0}, {12, 0.5f, 2, 40, 0}, {18, 0.6f, 2, 40, 0}, {26, 0.8f, 3, 40, 0}};
    return k[strength < 0 ? 0 : strength > NC_DENOISE_MOST ? NC_DENOISE_MOST : strength];
}

static struct {
    bool ready;
    float win[N], cs[N / 2], sn[N / 2];
    float in[N], out[N];                /* the frame that fills; what is added up */
    int16_t give[HOP];                  /* ready to go out */
    unsigned have;                      /* of the hop */
    float power[BINS], least[PARTS][BINS], prior[BINS], held[BINS];
    unsigned hops, part;
    float known[BINS], heard[BINS];     /* the level's own noise and prior */
    float longer[3][BINS];              /* the least of the last blocks of PARTS parts */
    float hiss;                         /* the de-esser's dB now */
    float gain[BINS], talk;             /* as given last; how much of a voice there is, 0 to 1 */
    float level[2];                     /* of the frames that make up what goes out */
} d;

void nc_denoise_reset(void)
{
    memset(&d, 0, sizeof(d));
    for (unsigned i = 0; i < N; i++) {
        d.win[i] = sinf((float)M_PI * ((float)i + 0.5f) / (float)N);
    }
    for (unsigned i = 0; i < N / 2; i++) {
        d.cs[i] = cosf(2 * (float)M_PI * (float)i / (float)N);
        d.sn[i] = -sinf(2 * (float)M_PI * (float)i / (float)N);
    }
    d.ready = true;
}

static void fft(float *re, float *im)
{
    for (unsigned i = 1, j = 0; i < N; i++) {
        unsigned bit = N >> 1;
        for (; j & bit; bit >>= 1) {
            j ^= bit;
        }
        j ^= bit;
        if (i < j) {
            const float a = re[i], b = im[i];
            re[i] = re[j];
            im[i] = im[j];
            re[j] = a;
            im[j] = b;
        }
    }
    for (unsigned len = 2; len <= N; len <<= 1) {
        const unsigned half = len / 2, step = N / len;
        for (unsigned at = 0; at < N; at += len) {
            for (unsigned k = 0; k < half; k++) {
                const float c = d.cs[k * step], s = d.sn[k * step];
                float *ar = &re[at + k], *ai = &im[at + k], *br = &re[at + k + half], *bi = &im[at + k + half];
                const float x = *br * c - *bi * s, y = *br * s + *bi * c;
                *br = *ar - x;
                *bi = *ai - y;
                *ar += x;
                *ai += y;
            }
        }
    }
}

/* A band's gain: over its noise by so much. */
static float gain_of(float now, float noise, float prior_power, float lowest)
{
    const float ratio = fmaxf(now / noise - 1, 0);
    const float prior = 0.94f * prior_power / noise + 0.06f * ratio;
    return fmaxf(lowest, prior / (1 + prior));
}

/* The hiss of an s, where it is louder than the voice under it, brought back
 * toward that: up to most dB. */
static void soften(float *re, float *im, float most)
{
    const unsigned lo0 = 1000 * N / 48000, lo1 = 4000 * N / 48000, hi0 = 4500 * N / 48000, hi1 = 11000 * N / 48000;
    float lo = 1, hi = 1;
    for (unsigned b = lo0; b < lo1; b++) {
        lo += re[b] * re[b] + im[b] * im[b];
    }
    for (unsigned b = hi0; b < hi1; b++) {
        hi += re[b] * re[b] + im[b] * im[b];
    }
    const float want = 10 * log10f(fmaxf(1, hi / (lo * 0.3f)));
    d.hiss = fmaxf(fminf(most, want), d.hiss * 0.7f);
    if (d.hiss < 0.1f) {
        return;
    }
    const float g = powf(10, -d.hiss / 20);
    for (unsigned b = hi0; b < hi1; b++) {
        const float edge = fminf(1, (float)(b - hi0) / 16);
        const float x = 1 + (g - 1) * edge;
        re[b] *= x;
        im[b] *= x;
        re[N - b] *= x;
        im[N - b] *= x;
    }
}

static void frame(const NcDenoise *how)
{
    const bool on = how->reduce > 0;
    const float over = how->over, lowest = powf(10, -how->reduce / 20);
    const float release = how->release_ms > 0 ? expf(-1000.0f * HOP / 48000 / how->release_ms) : 0;
    static float re[N], im[N], raw[BINS], upto[BINS + 1];
    for (unsigned i = 0; i < N; i++) {
        re[i] = d.in[i] * d.win[i];
        im[i] = 0;
    }
    fft(re, im);
    if (d.hops % PART == 0) {
        d.part = d.hops / PART % PARTS;
        for (unsigned b = 0; b < BINS; b++) {
            d.least[d.part][b] = INFINITY;
        }
    }
    /* at the start only the newer half: a microphone fades in */
    const unsigned parts = d.hops / PART / 2 + 1 < PARTS ? d.hops / PART / 2 + 1 : PARTS;
    float sum = 0, hum = 0, over_it = 0, under_it = 0;
    for (unsigned b = 0; b < BINS; b++) {
        const float now = re[b] * re[b] + im[b] * im[b] + 1.0f;
        d.power[b] = d.hops ? SMOOTH * d.power[b] + (1 - SMOOTH) * now : now;
        if (d.hops > 6) {               /* once it is smooth */
            d.least[d.part][b] = fminf(d.least[d.part][b], d.power[b]);
        }
        float noise = INFINITY;
        for (unsigned p = 0; p < parts; p++) {
            noise = fminf(noise, d.least[(d.part + PARTS - p) % PARTS][b]);
        }
        /* not at the start, where a word said as the microphone opened is taken for noise for a moment */
        d.held[b] = d.hops <= 6 ? 0 : d.hops < PARTS * PART || noise > d.held[b] * HOLD ? noise : d.held[b] * HOLD;
        /* For the level, the most a noise has been in the last minute: a phone
         * that has turned a talker down turns an air conditioner up again once
         * they stop, and that is no voice. */
        const unsigned block = d.hops / (PARTS * PART) % 3;
        if (d.hops % (PARTS * PART) == 0) {
            d.longer[block][b] = INFINITY;
        }
        if (d.hops > START) {
            d.longer[block][b] = fminf(d.longer[block][b], d.power[b]);
        }
        /* (1.6: the least of longer is less.) It has to go on for over five seconds: nobody holds a note that long */
        const float stays = d.hops < 3 * PARTS * PART ? 0 : fminf(d.longer[0][b], fminf(d.longer[1][b], d.longer[2][b]));
        d.known[b] = d.hops <= 6 ? 0 : d.hops < PARTS * PART ? noise * 1.4f : fmaxf(stays * 1.6f, d.known[b] * KNOWN);
        if (d.hops >= START) {
            const float g = gain_of(now, fmaxf(d.known[b], 1) * BIAS * 2.6f, d.heard[b], 0);
            d.heard[b] = g * g * now;
            hum += (b && b < N / 2 ? 2 : 1) * fmaxf(d.known[b], 1) * BIAS;
            sum += b && b < N / 2 ? 2 * d.heard[b] : d.heard[b];
        }
        d.held[b] = fminf(d.held[b], noise * HELD_MOST);        /* a long held note has gone, and wasn't one */
        noise = fmaxf(d.held[b], 1) * BIAS * over;
        const float gain = d.hops < START && on ? 0 : gain_of(now, noise, d.prior[b], lowest);
        d.prior[b] = gain * gain * now;
        raw[b] = gain;
        over_it += (gain - lowest) * (gain - lowest) * now;
        under_it += fmaxf(d.held[b], 1) * BIAS;
    }
    /* A band alone that opens and shuts by itself is what sounds of water and
     * glass. So a gain is its neighbours' mean (more of them among the high ones), falls slowly, and with nobody
     * speaking they are all the same: what is left is the same noise, only less. */
    const float ratio = over_it / under_it;
    const float talk = fminf(1, fmaxf(0, (ratio - 0.05f) / 0.25f));
    d.talk = fmaxf(talk, d.talk * TALK_RELEASE);
    upto[0] = 0;
    for (unsigned b = 0; b < BINS; b++) {
        upto[b + 1] = upto[b] + raw[b];
    }
    for (unsigned b = 0; b < BINS && on; b++) {
        const unsigned w = (unsigned)(how->bands * (1 + (float)b / 64)), from = b > w ? b - w : 0, to = b + w < BINS ? b + w + 1 : BINS;
        const float mean = (upto[to] - upto[from]) / (float)(to - from);
        /* but one that is far over its noise is a voice's own, not a chance: that keeps what it has */
        const float sure = fminf(1, fmaxf(0, (raw[b] - 0.7f) * 4));
        const float mine = raw[b] > mean ? mean + (raw[b] - mean) * sure : mean;
        const float want = d.hops < START ? 0 : lowest + (mine - lowest) * d.talk;
        const float gain = d.gain[b] = fmaxf(want, d.gain[b] * release);
        re[b] *= gain;
        im[b] *= gain;
        if (b && b < N / 2) {
            re[N - b] *= gain;
            im[N - b] *= gain;
        }
    }
    if (how->deess > 0) {
        soften(re, im, how->deess);
    }
    d.level[0] = d.level[1];
    /* well under the hum it is what flutters of the hum itself */
    d.level[1] = sum < 0.15f * hum ? 0 : sqrtf(sum / ((float)N * (float)N / 2));
    d.hops++;
    for (unsigned i = 0; i < N; i++) {  /* the inverse, by the same one */
        im[i] = -im[i];
    }
    fft(re, im);
    for (unsigned i = 0; i < N; i++) {
        d.out[i] += re[i] / (float)N * d.win[i];
    }
    for (unsigned i = 0; i < HOP; i++) {
        const float v = fminf(32767, fmaxf(-32768, roundf(d.out[i])));
        d.give[i] = (int16_t)v;
    }
    memmove(d.out, d.out + HOP, HOP * sizeof(float));
    memset(d.out + HOP, 0, HOP * sizeof(float));
    memmove(d.in, d.in + HOP, HOP * sizeof(float));
}

float nc_denoise(int16_t *pcm, unsigned n, const NcDenoise *how)
{
    if (!d.ready) {
        nc_denoise_reset();
    }
    float level = fmaxf(d.level[0], d.level[1]);
    for (unsigned i = 0; i < n; i++) {
        d.in[HOP + d.have] = pcm[i];
        pcm[i] = d.give[d.have];
        if (++d.have == HOP) {
            d.have = 0;
            frame(how);
            level = fmaxf(level, d.level[1]);
        }
    }
    return level;
}
