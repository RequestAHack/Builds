/*
 * hakuX native core — a recording's clock and sound (record.h).
 */
#include "native/core/record.h"

#include <math.h>
#include <pthread.h>
#include <string.h>

#define BLOCK 512u                      /* frames in a block, at most */
#define BLOCKS 512u                     /* five seconds of them */
#define PAUSES 512u
#define LATE_NS 50000000ll              /* the sound is put right past this much on average */
#define GAP_NS 150000000ll              /* and at once past this */
#define WAIT_NS 300000000ll             /* a block has come by this long after it was heard */

enum { GAME, VOICE, LANES };

#define BEFORE 14u                      /* blocks let in from before a voice is noticed: a word's start */

typedef struct Block {
    int64_t at;                         /* monotonic */
    uint32_t frames;
    bool heard;                         /* atomic; the voice's: let in */
    int16_t pcm[BLOCK * 2];
} Block;

/* The game's sound or the voice: one producer, one consumer. */
typedef struct Lane {
    Block ring[BLOCKS];
    uint32_t head, tail;                /* atomic */
    /* the consumer's */
    uint32_t used;                      /* of the block at tail */
    bool placed;                        /* the block at tail was laid on the clock */
    uint64_t silence;                   /* to give before the block */
    int64_t late;                       /* the blocks behind the frames given, smoothed */
} Lane;

static struct {
    pthread_mutex_t mu;                 /* the clock's */
    int64_t start;
    int64_t from[PAUSES], to[PAUSES];   /* the pauses; the last's to: INT64_MAX while in it */
    unsigned n;
    bool on;                            /* atomic */
    bool live;                          /* under mu */
    uint64_t out;                       /* frames given; the consumer's */
    Lane lane[LANES];
    float open;                         /* the consumer's: how far the voice is let in now */
    float loud;                         /* atomic: the game's level lately, held a while */
    /* the microphone's caller's */
    int gate;                           /* atomic */
    bool loudspeaker;                   /* atomic */
    bool heard;                         /* atomic: these two are known */
    float room_db, voice_db;            /* atomic */
    int hold_ms, fade_ms;               /* atomic */
    float shut;                         /* atomic: how much a shut gate lets in */
    float noise, back;                  /* the room's level; the game's come back, of its own */
    unsigned over;                      /* blocks in a row too loud for either */
    int64_t until;
} g = {.mu = PTHREAD_MUTEX_INITIALIZER, .hold_ms = 400, .fade_ms = 100 };

void nc_rec_begin(int64_t now_ns, bool paused, bool live)
{
    pthread_mutex_lock(&g.mu);
    g.start = now_ns;
    g.n = 0;
    g.live = live;
    if (paused && !live) {
        g.from[0] = now_ns;
        g.to[0] = INT64_MAX;
        g.n = 1;
    }
    pthread_mutex_unlock(&g.mu);
    /* what a callback still running from the last recording put in goes too */
    for (unsigned i = 0; i < LANES; i++) {
        Lane *l = &g.lane[i];
        __atomic_store_n(&l->tail, __atomic_load_n(&l->head, __ATOMIC_ACQUIRE), __ATOMIC_RELEASE);
        l->used = 0;
        l->placed = false;
        l->silence = 0;
        l->late = 0;
    }
    g.out = 0;
    g.open = __atomic_load_n(&g.gate, __ATOMIC_RELAXED) ? 0 : 1;
    __atomic_store_n(&g.on, true, __ATOMIC_RELEASE);
}

void nc_rec_end(void)
{
    __atomic_store_n(&g.on, false, __ATOMIC_RELEASE);
}

bool nc_rec_on(void)
{
    return __atomic_load_n(&g.on, __ATOMIC_ACQUIRE);
}

void nc_rec_pause(bool on, int64_t now_ns)
{
    pthread_mutex_lock(&g.mu);
    const bool in = g.n && g.to[g.n - 1] == INT64_MAX;
    if (g.live) {
        /* the picture stands still, the time doesn't */
    } else if (on && !in) {
        if (g.n == PAUSES) {            /* the first two as one: only times long past them are asked for */
            g.from[1] = g.from[0] + (g.from[1] - g.to[0]);
            memmove(g.from, g.from + 1, (PAUSES - 1) * sizeof(g.from[0]));
            memmove(g.to, g.to + 1, (PAUSES - 1) * sizeof(g.to[0]));
            g.n--;
        }
        g.from[g.n] = now_ns;
        g.to[g.n++] = INT64_MAX;
    } else if (!on && in) {
        g.to[g.n - 1] = now_ns;
    }
    pthread_mutex_unlock(&g.mu);
}

int64_t nc_rec_time(int64_t mono_ns, bool *in_pause)
{
    pthread_mutex_lock(&g.mu);
    bool in = mono_ns < g.start;
    int64_t t = in ? g.start : mono_ns, off = g.start;
    for (unsigned i = 0; i < g.n && t > g.from[i]; i++) {
        if (t < g.to[i]) {
            t = g.from[i];              /* in it: where it began */
            in = true;
            break;
        }
        off += g.to[i] - g.from[i];
    }
    pthread_mutex_unlock(&g.mu);
    if (in_pause) {
        *in_pause = in;
    }
    return t > off ? t - off : 0;
}

/* The next free block; NULL: nobody takes them, the gap becomes silence. */
static Block *next(Lane *l)
{
    return l->head - __atomic_load_n(&l->tail, __ATOMIC_ACQUIRE) == BLOCKS ? NULL : &l->ring[l->head % BLOCKS];
}

static float level(const int16_t *pcm, unsigned n, unsigned step)
{
    float sum = 0;
    for (unsigned i = 0; i < n; i++) {
        const float x = pcm[i * step];
        sum += x * x;
    }
    return n ? sqrtf(sum / (float)n) : 0;
}

static float get(const float *p)
{
    float v;
    __atomic_load(p, &v, __ATOMIC_RELAXED);
    return v;
}

void nc_rec_sound(const int16_t *pcm, unsigned frames, int64_t now_ns)
{
    Lane *l = &g.lane[GAME];
    Block *b;
    if (nc_rec_on()) {                  /* the loudest of the last few tenths of a second: it takes a while to come back */
        const float now = level(pcm, frames * 2, 1), held = get(&g.loud) * expf(-(float)frames / (0.25f * NC_REC_RATE));
        const float v = now > held ? now : held;
        __atomic_store(&g.loud, &v, __ATOMIC_RELAXED);
    }
    for (unsigned at = 0; at < frames && nc_rec_on() && (b = next(l)); at += b->frames) {
        b->frames = frames - at < BLOCK ? frames - at : BLOCK;
        b->at = now_ns + (int64_t)at * 1000000000ll / NC_REC_RATE;
        memcpy(b->pcm, pcm + (size_t)at * 2, (size_t)b->frames * 4);
        __atomic_store_n(&l->head, l->head + 1, __ATOMIC_RELEASE);
    }
}

static int16_t clip(int32_t v)
{
    return (int16_t)(v > 32767 ? 32767 : v < -32768 ? -32768 : v);
}

void nc_rec_voice_when(int gate, bool loudspeaker)
{
    __atomic_store_n(&g.loudspeaker, loudspeaker, __ATOMIC_RELAXED);
    __atomic_store_n(&g.gate, gate, __ATOMIC_RELAXED);
    g.noise = 200;
    g.back = loudspeaker ? 0.3f : 0;
    g.over = 0;
    g.until = 0;
}

static void put(float *p, float v)
{
    __atomic_store(p, &v, __ATOMIC_RELAXED);
}

void nc_rec_gate_shape(int hold_ms, int fade_ms, float down_db)
{
    __atomic_store_n(&g.hold_ms, hold_ms, __ATOMIC_RELAXED);
    __atomic_store_n(&g.fade_ms, fade_ms > 1 ? fade_ms : 1, __ATOMIC_RELAXED);
    put(&g.shut, down_db > 0 ? powf(10, -down_db / 20) : 0);
}

bool nc_rec_voice_levels(float *room, float *voice)
{
    *room = get(&g.room_db);
    *voice = get(&g.voice_db);
    return __atomic_load_n(&g.heard, __ATOMIC_ACQUIRE);
}

/* The quietest and the loudest of the last seconds. */
static void measure(float db, float seconds)
{
    if (!__atomic_load_n(&g.heard, __ATOMIC_RELAXED)) {
        put(&g.room_db, db);
        put(&g.voice_db, db);
        __atomic_store_n(&g.heard, true, __ATOMIC_RELEASE);
        return;
    }
    const float room = get(&g.room_db), voice = get(&g.voice_db);
    put(&g.room_db, db < room ? fmaxf(db, room - 60 * seconds) : fminf(db, room + 2 * seconds));
    put(&g.voice_db, db > voice ? fminf(db, voice + 200 * seconds) : fmaxf(db, voice - seconds));
}

/* Whether someone speaks in the block: it is louder than the room, and than
 * the game as it has been coming back from the loudspeaker. */
static bool speaks(float v, float seconds, int64_t at)
{
    const float db = 20 * log10f(fmaxf(v, 1) / 32768);
    if (v >= 1) {                       /* not the silence before it runs */
        measure(db, seconds);
    }
    const int64_t hold = __atomic_load_n(&g.hold_ms, __ATOMIC_RELAXED) * 1000000ll;
    const int gate = __atomic_load_n(&g.gate, __ATOMIC_RELAXED);
    if (gate < 0) {                     /* opened by what is as loud, held by a little less */
        const bool loud = db >= (float)gate, holds = at < g.until && db >= (float)gate - 3;
        g.over = loud ? g.over + 1 : 0;
        if (g.over >= 2 || holds) {
            g.until = at + hold;
        }
        return at < g.until;
    }
    const float game = __atomic_load_n(&g.loudspeaker, __ATOMIC_RELAXED) ? get(&g.loud) : 0;
    const float room = fmaxf(120, g.noise * 3), echo = game * g.back * 2;
    const bool over = v > room && v > echo;
    /* both are learnt all the time: down soon, up slowly (a voice is there
     * for seconds, a room and a loudspeaker for good) */
    if (game < 100) {
        g.noise += (v - g.noise) * seconds * (v < g.noise ? 5.0f : over ? 0.05f : 0.5f);
    } else {
        const float now = v / game;
        g.back += (now - g.back) * seconds * (now < g.back ? 0.3f : over ? 0.03f : 1.5f);
        g.back = fminf(g.back, 4);
        if (v < g.noise) {
            g.noise += (v - g.noise) * seconds * 5.0f;
        }
    }
    g.over = over ? g.over + 1 : 0;
    if (g.over >= 3) {
        g.until = at + hold;
    }
    return at < g.until;
}

void nc_rec_voice(const int16_t *pcm, unsigned frames, int percent, int64_t at_ns, float heard)
{
    Lane *l = &g.lane[VOICE];
    Block *b;
    for (unsigned at = 0; at < frames && nc_rec_on() && (b = next(l)); at += b->frames) {
        b->frames = frames - at < BLOCK ? frames - at : BLOCK;
        b->at = at_ns + (int64_t)at * 1000000000ll / NC_REC_RATE;
        for (unsigned i = 0; i < b->frames; i++) {
            b->pcm[i * 2] = b->pcm[i * 2 + 1] = clip(pcm[at + i] * percent / 100);
        }
        const bool talk = speaks(heard >= 0 ? heard : level(pcm + at, b->frames, 1), (float)b->frames / NC_REC_RATE, b->at);
        const bool in = talk || !__atomic_load_n(&g.gate, __ATOMIC_RELAXED);
        __atomic_store_n(&b->heard, in, __ATOMIC_RELAXED);
        for (uint32_t i = 1; talk && i <= BEFORE && i < l->head - __atomic_load_n(&l->tail, __ATOMIC_ACQUIRE); i++) {
            __atomic_store_n(&l->ring[(l->head - i) % BLOCKS].heard, true, __ATOMIC_RELAXED);
        }
        __atomic_store_n(&l->head, l->head + 1, __ATOMIC_RELEASE);
    }
}

/* Where the block at tail goes, with done frames given; false: nowhere. */
static bool place(Lane *l, const Block *b, uint64_t done)
{
    bool in;
    const int64_t want = nc_rec_time(b->at, &in);
    if (in && l != &g.lane[GAME]) {     /* the game plays nothing in a pause: what comes just as one begins is still of before */
        return false;
    }
    const int64_t have = (int64_t)(done * 1000000ull / (NC_REC_RATE / 1000));
    const int64_t late = want - have;   /* over 0: frames are missing before it */
    l->late += (late - l->late) / 16;
    if (late > GAP_NS || (l->late > LATE_NS && late > 0)) {
        l->silence = (uint64_t)late * (NC_REC_RATE / 1000) / 1000000ull;
        l->late = 0;
    } else if (late < -GAP_NS || (l->late < -LATE_NS && late < 0)) {
        l->late += (int64_t)b->frames * 1000000ll / (NC_REC_RATE / 1000);
        return false;
    }
    return true;
}

/* n frames of a lane added to out; what isn't there is silent. */
static void add(Lane *l, int16_t *out, unsigned n, bool heard)
{
    for (unsigned at = 0; at < n;) {
        if (l->silence) {
            const unsigned k = l->silence < n - at ? (unsigned)l->silence : n - at;
            l->silence -= k;
            at += k;
            continue;
        }
        const uint32_t tail = l->tail;
        if (tail == __atomic_load_n(&l->head, __ATOMIC_ACQUIRE)) {
            return;
        }
        const Block *b = &l->ring[tail % BLOCKS];
        if (!l->placed) {
            l->used = 0;
            l->placed = place(l, b, g.out + at);
            if (!l->placed) {
                __atomic_store_n(&l->tail, tail + 1, __ATOMIC_RELEASE);
            }
            continue;                   /* its silence first */
        }
        const unsigned left = b->frames - l->used, k = left < n - at ? left : n - at;
        if (l == &g.lane[VOICE]) {      /* let in and out softly, over some hundredths of a second */
            const float to = __atomic_load_n(&b->heard, __ATOMIC_RELAXED) ? 1.0f : get(&g.shut);
            const float step = to > g.open ? 1.0f / 480 : -1.0f / (float)(__atomic_load_n(&g.fade_ms, __ATOMIC_RELAXED) * (int)(NC_REC_RATE / 1000));
            for (unsigned i = 0; i < k; i++) {
                g.open = step > 0 ? fminf(to, g.open + step) : fmaxf(to, g.open + step);
                for (unsigned c = 0; c < 2; c++) {
                    int16_t *o = &out[(at + i) * 2 + c];
                    *o = clip(*o + (int32_t)((float)b->pcm[(l->used + i) * 2 + c] * g.open));
                }
            }
        }
        for (unsigned i = 0; l == &g.lane[GAME] && heard && i < k * 2; i++) {
            out[at * 2 + i] = clip(out[at * 2 + i] + b->pcm[l->used * 2 + i]);
        }
        l->used += k;
        at += k;
        if (l->used == b->frames) {
            l->placed = false;
            __atomic_store_n(&l->tail, tail + 1, __ATOMIC_RELEASE);
        }
    }
}

unsigned nc_rec_pull(int16_t *out, unsigned max, bool game, bool last, int64_t now_ns)
{
    const int64_t t = nc_rec_time(now_ns, NULL) - (last ? 0 : WAIT_NS);
    const uint64_t to = t > 0 ? (uint64_t)t * (NC_REC_RATE / 1000) / 1000000ull : 0;
    if (to <= g.out) {
        return 0;
    }
    const unsigned n = to - g.out < max ? (unsigned)(to - g.out) : max;
    memset(out, 0, (size_t)n * 4);
    add(&g.lane[GAME], out, n, game);
    add(&g.lane[VOICE], out, n, true);
    g.out += n;
    return n;
}
