/*
 * hakuX native core — a recording's clock and sound (native/core/record.c).
 */
#include "hle_test.h"

#include "native/core/denoise.h"
#include "native/core/record.h"

#include <math.h>

#define MS 1000000ll
#define T0 (5000 * MS)

static int16_t g_in[4096 * 2], g_out[49000 * 2];

static void test_clock(void)
{
    bool in;
    nc_rec_begin(T0, false, false);
    HT_CHECK(nc_rec_time(T0 - 1, &in) == 0 && in);
    HT_CHECK(nc_rec_time(T0 + 10 * MS, &in) == 10 * MS && !in);
    nc_rec_pause(true, T0 + 100 * MS);
    nc_rec_pause(true, T0 + 110 * MS);  /* said twice: one pause */
    HT_CHECK(nc_rec_time(T0 + 500 * MS, &in) == 100 * MS && in);
    nc_rec_pause(false, T0 + 1100 * MS);
    nc_rec_pause(false, T0 + 1200 * MS);
    HT_CHECK(nc_rec_time(T0 + 1101 * MS, &in) == 101 * MS && !in);
    HT_CHECK(nc_rec_time(T0 + 50 * MS, &in) == 50 * MS && !in);   /* before it still */
    nc_rec_pause(true, T0 + 1200 * MS);
    nc_rec_pause(false, T0 + 1300 * MS);
    HT_CHECK(nc_rec_time(T0 + 1400 * MS, &in) == 300 * MS && !in);
    nc_rec_begin(T0, true, false);             /* begun from the menu */
    HT_CHECK(nc_rec_time(T0 + 900 * MS, &in) == 0 && in);
    nc_rec_pause(false, T0 + 900 * MS);
    HT_CHECK(nc_rec_time(T0 + 950 * MS, &in) == 50 * MS && !in);
}

static void test_many_pauses(void)
{
    nc_rec_begin(T0, false, false);
    int64_t t = T0;
    for (int i = 0; i < 2000; i++) {
        nc_rec_pause(true, t += 10 * MS);
        nc_rec_pause(false, t += 7 * MS);
    }
    HT_CHECK(nc_rec_time(t + MS, NULL) == 2000 * 10 * MS + MS);
}

static uint64_t g_n;            /* frames pulled */

static uint64_t pull(int64_t t, bool last)
{
    uint64_t n = 0;
    for (unsigned k; (k = nc_rec_pull(g_out, 48000, true, last, t)); n += k) {
    }
    return n;
}

/* A sound of the game's (0) or the voice (1): silent, but for a mark every
 * tenth of a second of its own time. */
static void block(int lane, int64_t t, int64_t own)
{
    static int16_t pcm[480 * 2];
    memset(pcm, 0, sizeof(pcm));
    if (own % (100 * MS) == 0) {
        pcm[0] = lane ? 100 : 1000;
        pcm[1] = lane ? 0 : 1000;
    }
    if (lane) {
        nc_rec_voice(pcm, 480, 200, t, -1);
    } else {
        nc_rec_sound(pcm, 480, t);
    }
}

/* Marks of a value in what is pulled, against where they belong. */
static int64_t g_worst;
static unsigned g_marks;

static void look(int64_t t, bool last, int value, int64_t first, int64_t step)
{
    for (unsigned k; (k = nc_rec_pull(g_out, 4096, true, last, t)); g_n += k) {
        for (unsigned i = 0; i < k; i++) {
            if (g_out[i * 2] == value || g_out[i * 2] == 1200) {
                const int64_t at = (int64_t)((g_n + i) * 1000000 / 48) - first;
                const int64_t near = (at + step / 2) / step * step, off = at - near;
                g_worst = off > g_worst ? off : -off > g_worst ? -off : g_worst;
                g_marks++;
            }
        }
    }
}

static void test_sound(void)
{
    for (int i = 0; i < 4096 * 2; i++) {
        g_in[i] = (int16_t)(i + 1);
    }
    nc_rec_begin(T0, false, false);
    nc_rec_sound(g_in, 1500, T0);       /* over a block: in order, all of it */
    HT_EQ_U32(nc_rec_pull(g_out, 48000, true, false, T0 + 40 * MS), 0);     /* more may still come */
    HT_EQ_U32(nc_rec_pull(g_out, 100, true, false, T0 + 1000 * MS), 100);
    HT_EQ_U32(nc_rec_pull(g_out + 200, 1400, true, false, T0 + 1000 * MS), 1400);
    HT_CHECK(!memcmp(g_out, g_in, 1500 * 4));
    HT_CHECK(1500 + pull(T0 + 1000 * MS, true) == 48000);  /* and silence as far as its time goes */
    HT_CHECK(g_out[0] == 0);

    /* a pause: nothing played in it, no silence for it */
    nc_rec_begin(T0, false, false);
    nc_rec_pause(true, T0 + 500 * MS);
    nc_rec_pause(false, T0 + 60500 * MS);
    HT_CHECK(pull(T0 + 61000 * MS, true) == 48000);

    /* a block that comes just as the game stops, and the next as it goes on: both whole, end to end */
    nc_rec_begin(T0, false, false);
    nc_rec_sound(g_in, 480, T0);
    nc_rec_pause(true, T0 + 9900000);
    nc_rec_sound(g_in + 960, 480, T0 + 10 * MS);
    nc_rec_pause(false, T0 + 60000 * MS);
    nc_rec_sound(g_in + 1920, 480, T0 + 60010 * MS);
    HT_CHECK(pull(T0 + 60030 * MS, true) >= 1440);
    HT_CHECK(!memcmp(g_out, g_in, 1440 * 4));

    /* turned off, the game isn't heard, the voice is */
    nc_rec_begin(T0, false, false);
    nc_rec_sound(g_in, 480, T0);
    nc_rec_voice(g_in, 480, 100, T0, -1);
    HT_EQ_U32(nc_rec_pull(g_out, 480, false, true, T0 + 10 * MS), 480);
    HT_CHECK(g_out[0] == 1 && g_out[1] == 1 && g_out[2] == 2);

    /* louder than there is room for */
    nc_rec_begin(T0, false, false);
    int16_t loud[2] = {30000, -30000};
    nc_rec_sound(loud, 1, T0);
    nc_rec_voice(loud, 1, 300, T0, -1);
    HT_EQ_U32(nc_rec_pull(g_out, 1, true, true, T0 + 10 * MS), 1);
    HT_CHECK(g_out[0] == 32767 && g_out[1] == 2767);
}

/* An hour of both, each clock a little off, the voice coming late, turned
 * off now and then, and pauses: each stays where it was heard. */
static void test_together(void)
{
    for (int lane = 0; lane < 2; lane++) {
        for (int way = -1; way <= 1; way++) {
            nc_rec_begin(T0, false, false);
            int64_t t = T0, own = 0, off = 0;
            g_n = g_worst = g_marks = 0;
            for (int i = 0; i < 360000; i++) {
                block(lane, t, own);
                own += 10 * MS;
                t += 10 * MS + way * 1000;          /* one part in ten thousand */
                if (i % 3000 == 2999) {             /* a pause, a whole number of blocks from the last */
                    nc_rec_pause(true, t);
                    nc_rec_pause(false, t + 7000 * MS);
                    off += 7000 * MS;
                    t += 7000 * MS;
                }
                if (i % 7 == 0) {
                    look(t, false, lane ? 200 : 1000, 0, 100 * MS + way * 10000);
                }
            }
            look(t, true, lane ? 200 : 1000, 0, 100 * MS + way * 10000);
            HT_CHECK(g_marks > 35900);
            HT_CHECK(g_worst < 80 * MS);
            HT_CHECK((int64_t)(g_n * 1000000 / 48) - (t - T0 - off) < MS);
            HT_CHECK((t - T0 - off) - (int64_t)(g_n * 1000000 / 48) < MS);
        }
    }
}

/* The voice comes on in the middle. */
static void test_voice_later(void)
{
    nc_rec_begin(T0, false, false);
    g_n = g_worst = g_marks = 0;
    for (int i = 0; i < 1000; i++) {
        const int64_t t = T0 + i * 10 * MS;
        block(0, t, 10 * MS);                       /* the game, no marks */
        if (i >= 537) {
            block(1, t - 80 * MS, t - 80 * MS - T0);  /* heard a while before it comes */
        }
        look(t, false, 200, 0, 100 * MS);
    }
    look(T0 + 10000 * MS, true, 200, 0, 100 * MS);
    HT_CHECK(g_marks >= 44 && g_marks <= 47);
    HT_CHECK(g_worst < 5 * MS);
    HT_CHECK(g_n == 480000);
}

/* Nobody pulls for a while: no harm, and it lines up again. */
static void test_full(void)
{
    nc_rec_begin(T0, false, false);
    for (int i = 0; i < 2000; i++) {
        block(0, T0 + i * 10 * MS, 10 * MS);
    }
    HT_CHECK(pull(T0 + 20000 * MS, true) == 960000);
    g_n = 960000;
    g_marks = 0;
    g_worst = 0;
    for (int i = 2000; i < 2100; i++) {
        block(0, T0 + i * 10 * MS, i * 10 * MS);
    }
    look(T0 + 21000 * MS, true, 1000, 0, 100 * MS);
    HT_CHECK(g_marks == 10 && g_worst < 5 * MS);
    nc_rec_end();
    block(0, T0 + 21000 * MS, 0);
    g_marks = 0;
    look(T0 + 22000 * MS, true, 1000, 0, 100 * MS);
    HT_EQ_U32(g_marks, 0);
}

/* A live stream's time goes on through a pause. */
static void test_live(void)
{
    bool in;
    nc_rec_begin(T0, true, true);
    HT_CHECK(nc_rec_time(T0 + 10 * MS, &in) == 10 * MS && !in);
    nc_rec_pause(true, T0 + 20 * MS);
    HT_CHECK(nc_rec_time(T0 + 5000 * MS, &in) == 5000 * MS && !in);
    HT_CHECK(pull(T0 + 5000 * MS, true) == 240000);     /* silence, not nothing */
}

static float clean(int16_t *pcm, int strength)
{
    const NcDenoise how = nc_denoise_preset(strength);
    return nc_denoise(pcm, 480, &how);
}

static float noise(void)
{
    static uint32_t s = 1;
    s = s * 1664525u + 1013904223u;
    return (float)(int32_t)s / 2147483648.0f;
}

/* Within what is let in around it. */
static bool near_speech(const bool *spoke, unsigned at)
{
    for (unsigned i = at < 80 ? 0 : at - 80; i < at + 20; i++) {
        if (spoke[i]) {
            return true;
        }
    }
    return false;
}

/* Someone at a phone for a minute: quiet, or the game from its loudspeaker (back of
 * it as loud, 60 ms late, in bursts), or in headphones; speaking from 20 to 23 s, 31 to
 * 31.5 s, and 40 to 48 s. How much of the voice came through, and of the rest. */
static void someone(float back, bool loudspeaker, float voice, float room, float *said, float *rest)
{
    static float late[8][480];
    double in_said = 0, out_said = 0, out_rest = 0;
    unsigned n_rest = 0;
    nc_rec_begin(T0, false, true);
    nc_rec_voice_when(NC_REC_GATE_AUTO, loudspeaker);
    uint64_t done = 0;
    static bool spoke[6100];
    for (int i = 0; i < 6000; i++) {
        const float s = (float)i / 100;
        int16_t game[960], mic[480];
        const float burst = ((i / 23) * 7919) % 10 < 7 ? 5000 : 900;   /* music and hits */
        const bool talk = (s >= 20 && s < 23) || (s >= 31 && s < 31.5f) || (s >= 40 && s < 48);
        const float say = talk && i % 30 < 24 ? voice : 0;              /* syllables */
        spoke[i] = talk;
        for (int k = 0; k < 480; k++) {
            late[i % 8][k] = noise() * burst;
            game[k * 2] = game[k * 2 + 1] = 0;                          /* not wanted in what is measured */
            mic[k] = (int16_t)(late[(i + 2) % 8][k] * back + noise() * room + say * sinf((float)(i * 480 + k) * 0.05f));
        }
        /* its level all the same */
        for (int k = 0; k < 480; k++) {
            game[k * 2] = game[k * 2 + 1] = (int16_t)late[i % 8][k];
        }
        nc_rec_sound(game, 480, T0 + i * 10 * MS);
        nc_rec_voice(mic, 480, 100, T0 + i * 10 * MS, -1);
        for (unsigned k; (k = nc_rec_pull(g_out, 480, false, false, T0 + i * 10 * MS)); done += k) {
            const unsigned at = (unsigned)(done / 480);
            for (unsigned j = 0; j < k; j++) {
                const double v = g_out[j * 2];
                if (spoke[at]) {
                    out_said += v * v;
                } else if (!near_speech(spoke, at)) {
                    out_rest += v * v;
                    n_rest++;
                }
            }
            if (spoke[at]) {
                in_said += at % 30 < 24 ? 480 * voice * voice / 2 : 0;
            }
        }
    }
    *said = (float)sqrt(out_said / in_said);
    *rest = (float)sqrt(out_rest / n_rest);
}

static void test_spoken(void)
{
    static const struct { float back; bool speaker; float voice, room; } k[] = {
        {0, false, 3000, 30}, {0, false, 1200, 150}, {0.1f, true, 3000, 40}, {0.3f, true, 6000, 40}, {0.02f, true, 1500, 60}};
    for (unsigned i = 0; i < sizeof(k) / sizeof(k[0]); i++) {
        float said, rest;
        someone(k[i].back, k[i].speaker, k[i].voice, k[i].room, &said, &rest);
        printf("  back %.2f voice %4.0f room %3.0f: %3.0f%% of the voice, %5.1f of the rest\n", (double)k[i].back,
               (double)k[i].voice, (double)k[i].room, (double)said * 100, (double)rest);
        HT_CHECK(said > 0.9f);
        HT_CHECK(rest < 30);
    }
    nc_rec_voice_when(NC_REC_GATE_OFF, false);
}

/* An air conditioner by the microphone, as loud as a player's own was: a phone
 * turns it down with the voice, and up again after. Speech in bursts. */
static void test_humming(void)
{
    static const struct { float hum, voice; int gate, strength; } k[] = {
        {3500, 14000, NC_REC_GATE_AUTO, 3}, {3500, 14000, NC_REC_GATE_OFF, 3}, {1000, 5000, NC_REC_GATE_AUTO, 3},
        {20, 5000, NC_REC_GATE_AUTO, 3}, {5000, 14000, -20, 0}, {5000, 14000, -50, 0}, {5000, 14000, NC_REC_GATE_AUTO, 0}};
    for (unsigned n = 0; n < sizeof(k) / sizeof(k[0]); n++) {
        double said = 0, out_said = 0, before = 0, rest = 0;
        float low = 0, gain = 1, phase = 0;
        static bool spoke[4000];
        uint64_t done = 0;
        nc_rec_begin(T0, false, true);
        nc_rec_voice_when(k[n].gate, false);
        nc_denoise_reset();
        for (int i = 0; i < 4000; i++) {
            const float s = (float)i / 100;
            const bool talk = (s >= 6 && s < 10) || (s >= 15 && s < 16) || (s >= 25 && s < 31);
            const bool on = talk && i % 30 < 22;
            int16_t mic[480];
            spoke[i] = talk;
            for (int j = 0; j < 480; j++) {
                gain += ((on ? 0.45f : 1) - gain) / (on ? 4800 : 48000);
                low += (noise() - low) * 0.12f;                 /* its rumble */
                phase += 0.0165f + 0.004f * sinf(s * 9);        /* a voice's pitch, that moves */
                float v = 0;
                for (int h = 1; h < 14 && on; h++) {
                    v += sinf(phase * (float)h) / (float)h;
                }
                v *= k[n].voice * 0.8f;
                const float hum = (low * 4 + sinf((float)(i * 480 + j) * 0.0157f) * 0.5f) * k[n].hum * gain;
                const float x = v + hum;
                mic[j] = (int16_t)fminf(32767, fmaxf(-32768, x));
                said += (double)v * v;
                before += talk ? 0 : (double)hum * hum;
            }
            const float heard = clean(mic, k[n].strength);
            nc_rec_voice(mic, 480, 100, T0 + i * 10 * MS - NC_DENOISE_LATE * 1000000000ll / 48000, heard);
            for (unsigned g; (g = nc_rec_pull(g_out, 480, false, false, T0 + i * 10 * MS)); done += g) {
                const unsigned at = (unsigned)(done / 480);
                for (unsigned j = 0; j < g; j++) {
                    const double v = g_out[j * 2];
                    if (near_speech(spoke, at)) {
                        out_said += v * v;
                    } else {
                        rest += v * v;
                    }
                }
            }
        }
        const double kept = sqrt(out_said / said), left = sqrt(rest / before);
        printf("  hum %4.0f, voice %5.0f, gate %d, strength %d: %3.0f%% of the voice, %.1f%% of the hum\n", (double)k[n].hum, (double)k[n].voice,
               k[n].gate, k[n].strength, kept * 100, left * 100);
        HT_CHECK(kept > 0.75 && kept < (k[n].strength ? 1.1 : 1.4));
        HT_CHECK(left < (k[n].gate ? 0.01 : 0.2) || k[n].hum < 100);
    }
    nc_rec_voice_when(NC_REC_GATE_OFF, false);
}

/* A sound now and then, the first as the microphone opens: only that one may be lost. */
static void test_at_once(void)
{
    nc_denoise_reset();
    double sum[8] = {0};
    float heard[8] = {0};
    for (int i = 0; i < 800; i++) {
        int16_t p[480];
        for (int j = 0; j < 480; j++) {
            p[j] = i % 100 < 10 || (i >= 300 && i < 600) ? (int16_t)(12000 * sinf((float)(i * 480 + j) * 0.39f)) : 0;
        }
        heard[i / 100] = fmaxf(heard[i / 100], clean(p, 3));
        for (int j = 0; j < 480; j++) {
            sum[i / 100] += (double)p[j] * p[j];
        }
    }
    static const int at[] = {1, 2, 7};          /* and after a tone of three seconds */
    for (int k = 0; k < 3; k++) {
        HT_CHECK(sqrt(sum[at[k]] / 4800) > 0.8 * 8485);
        HT_CHECK(heard[at[k]] > 5000);              /* nor is a gate deaf to it */
    }
}

/* Each strength leaves less of a hum than the one before, and a voice over it. */
static void test_strengths(void)
{
    float was = 2;
    for (int n = 0; n <= NC_DENOISE_MOST; n++) {
        double hum = 0, left = 0, voice = 0, kept = 0;
        nc_denoise_reset();
        float low = 0;
        for (int i = 0; i < 1000; i++) {
            int16_t p[480];
            const bool talk = i > 500 && i % 60 < 25;
            for (int j = 0; j < 480; j++) {
                low += (noise() - low) * 0.12f;
                const float h = low * 6000, v = talk ? 9000 * sinf((float)(i * 480 + j) * 0.05f) : 0;
                p[j] = (int16_t)(h + v);
                hum += i >= 300 && i < 500 ? (double)h * h : 0;
                voice += (double)v * v;
            }
            clean(p, n);
            for (int j = 0; j < 480; j++) {
                left += i >= 300 && i < 500 ? (double)p[j] * p[j] : 0;
                kept += i > 500 && i % 60 < 28 ? (double)p[j] * p[j] : 0;
            }
        }
        const float l = (float)sqrt(left / hum), v = (float)sqrt(kept / voice);
        printf("  strength %d: %5.1f%% of the hum left, %3.0f%% of the voice\n", n, (double)l * 100, (double)v * 100);
        HT_CHECK(l < was * 0.6f);
        HT_CHECK(v > 0.85f);
        was = l;
    }
}

/* Tones of a second, each 10 dB louder, with a room of -60 dB between: a gate
 * lets in those as loud as it is and no others. */
static void test_gate(void)
{
    for (int gate = -55; gate <= -15; gate += 10) {
        double sum[6] = {0}, quiet = 0;
        uint64_t done = 0;
        nc_rec_voice_when(gate, false);
        nc_rec_begin(T0, false, true);
        for (int i = 0; i < 1500; i++) {
            const int step = i / 250;                   /* -60 to -10 dB */
            const float amp = 32768 * sqrtf(2) * powf(10, (float)(i % 250 < 100 ? -60 + step * 10 : -60) / 20);
            int16_t mic[480];
            for (int j = 0; j < 480; j++) {
                mic[j] = (int16_t)(amp * sinf((float)(i * 480 + j) * 0.05f));
            }
            nc_rec_voice(mic, 480, 100, T0 + i * 10 * MS, -1);
            for (unsigned k; (k = nc_rec_pull(g_out, 480, false, false, T0 + i * 10 * MS)); done += k) {
                const unsigned at = (unsigned)(done / 480);
                for (unsigned j = 0; j < k; j++) {
                    const double v = g_out[j * 2];
                    if (at % 250 < 100) {
                        sum[at / 250] += v * v;
                    } else if (at % 250 > 150 && at % 250 < 230) {
                        quiet += v * v;
                    }
                }
            }
        }
        HT_CHECK(quiet == 0);
        for (int s = 0; s < 6; s++) {
            const double level = sqrt(sum[s] / 48000) / (32768 * pow(10, (-60 + s * 10) / 20.0));
            HT_CHECK(-60 + s * 10 > gate ? level > 0.95 : level < 0.01);
        }
        float room, voice;
        HT_CHECK(nc_rec_voice_levels(&room, &voice));
        HT_CHECK(fabsf(room + 60) < 2 && voice < -9 && voice > -14);
    }
    nc_rec_voice_when(NC_REC_GATE_OFF, false);
}

/* The de-esser: an s comes down by no more than asked, a vowel not at all. */
static void test_deess(void)
{
    const NcDenoise how = {0, 1, 0, 0, 6};
    double in[2] = {0}, out[2] = {0};
    float was[8] = {0};
    nc_denoise_reset();
    for (int i = 0; i < 400; i++) {
        int16_t p[480];
        const int s = i / 50 % 2;
        for (int j = 0; j < 480; j++) {
            const unsigned t = (unsigned)(i * 480 + j);
            was[t % 8] = noise();                       /* around 6 kHz, as an s is */
            const float hiss = (was[t % 8] + was[(t - 1) % 8] + was[(t - 2) % 8] - was[(t - 4) % 8] - was[(t - 5) % 8] - was[(t - 6) % 8]) * 3000;
            const float vowel = 8000 * sinf((float)t * 0.05f);
            p[j] = (int16_t)(s ? hiss : vowel);
            in[s] += i % 50 >= 10 ? (double)p[j] * p[j] : 0;
        }
        nc_denoise(p, 480, &how);
        for (int j = 0; j < 480; j++) {
            out[s] += i % 50 >= 10 ? (double)p[j] * p[j] : 0;
        }
    }
    const double vowel = 10 * log10(out[0] / in[0]), hiss = 10 * log10(out[1] / in[1]);
    printf("  a vowel %.1f dB, an s %.1f dB\n", vowel, hiss);
    HT_CHECK(vowel > -0.3 && vowel < 0.3);
    HT_CHECK(hiss < -1.5 && hiss > -6.5);
}

int main(void)
{
    HT_RUN(test_deess);
    HT_RUN(test_gate);
    HT_RUN(test_strengths);
    HT_RUN(test_at_once);
    HT_RUN(test_humming);
    HT_RUN(test_live);
    HT_RUN(test_spoken);
    HT_RUN(test_clock);
    HT_RUN(test_many_pauses);
    HT_RUN(test_sound);
    HT_RUN(test_together);
    HT_RUN(test_voice_later);
    HT_RUN(test_full);
    HT_DONE();
}
