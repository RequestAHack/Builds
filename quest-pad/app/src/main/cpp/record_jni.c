/*
 * Quest Pad: the recording's clock and sound for the app
 * (com.requestahack.questpad.record.RecordCore). From hakuX Cheats'
 * native/app/record_jni.c (GPL-3.0-or-later). The picture isn't here: the
 * game draws in the browser engine, and GamePicture.kt copies it.
 */
#include "native/core/denoise.h"
#include "native/core/record.h"

#include <jni.h>
#include <math.h>
#include <time.h>

#define FN(ret, name) \
    JNIEXPORT ret JNICALL Java_com_requestahack_questpad_record_RecordCore_##name

static int64_t mono_ns(void)
{
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000000000ll + ts.tv_nsec;
}

/* What of the game's sound is still to go on with, at another rate than 48 kHz. */
static struct { double at; int16_t last[2]; } g_rate;

FN(void, beginSound)(JNIEnv *env, jclass cls, jboolean paused, jboolean live)
{
    g_rate.at = 0;
    g_rate.last[0] = g_rate.last[1] = 0;
    nc_rec_begin(mono_ns(), paused, live);
}

FN(void, endSound)(JNIEnv *env, jclass cls)
{
    nc_rec_end();
}

/* The game stopped or went on at that time. */
FN(void, pause)(JNIEnv *env, jclass cls, jboolean on, jlong at)
{
    nc_rec_pause(on, at);
}

/* The game's sound, 16-bit stereo at any rate, whose first frame was made at at. One caller at a time. */
FN(void, gameSound)(JNIEnv *env, jclass cls, jbyteArray pcm, jint rate, jlong at)
{
    if (!nc_rec_on() || rate < 8000) {
        return;
    }
    const jint n = (*env)->GetArrayLength(env, pcm) / 4;
    int16_t in[(1024 + 1) * 2], out[512 * 2];
    if (rate == NC_REC_RATE) {
        for (jint i = 0, k; i < n; i += k) {
            k = n - i < 1024 ? n - i : 1024;
            (*env)->GetByteArrayRegion(env, pcm, i * 4, k * 4, (jbyte *)in);
            nc_rec_sound(in, (unsigned)k, at + (int64_t)i * 1000000000ll / NC_REC_RATE);
        }
        return;
    }
    /* straight between two frames; the place between them is kept from call to call, so nothing clicks */
    const double step = (double)rate / NC_REC_RATE;
    for (jint i = 0, k; i < n; i += k) {
        k = n - i < 1024 ? n - i : 1024;
        in[0] = g_rate.last[0];
        in[1] = g_rate.last[1];
        (*env)->GetByteArrayRegion(env, pcm, i * 4, k * 4, (jbyte *)(in + 2));
        unsigned made = 0;
        int64_t t = at + (int64_t)i * 1000000000ll / rate;
        while (g_rate.at < k) {
            const unsigned j = (unsigned)g_rate.at;
            const double f = g_rate.at - j;
            for (unsigned c = 0; c < 2; c++) {
                out[made * 2 + c] = (int16_t)lrint(in[j * 2 + c] + (in[(j + 1) * 2 + c] - in[j * 2 + c]) * f);
            }
            g_rate.at += step;
            if (++made == 512) {
                nc_rec_sound(out, made, t);
                t += (int64_t)made * 1000000000ll / NC_REC_RATE;
                made = 0;
            }
        }
        g_rate.at -= k;
        g_rate.last[0] = in[k * 2];
        g_rate.last[1] = in[k * 2 + 1];
        if (made) {
            nc_rec_sound(out, made, t);
        }
    }
}

FN(jlong, time)(JNIEnv *env, jclass cls, jlong mono)
{
    return nc_rec_time(mono, NULL);
}

/* What of it goes in (gate: record.h's); aloud: the game comes from the loudspeaker (record.h). */
FN(void, voiceWhen)(JNIEnv *env, jclass cls, jint gate, jboolean aloud)
{
    nc_rec_voice_when(gate, aloud);
}

/* {the room's level, the voice's} in dB, null: nothing heard yet */
FN(jfloatArray, voiceLevels)(JNIEnv *env, jclass cls)
{
    jfloat v[2];
    jfloatArray a = nc_rec_voice_levels(&v[0], &v[1]) ? (*env)->NewFloatArray(env, 2) : NULL;
    if (a) {
        (*env)->SetFloatArrayRegion(env, a, 0, 2, v);
    }
    return a;
}

/* A microphone begins: nothing is known of its noise. */
FN(void, voiceNew)(JNIEnv *env, jclass cls)
{
    nc_denoise_reset();
}

/* What the microphone heard from at on: n frames, mono; tune: NcDenoise's five (denoise.h), and
 * nc_rec_gate_shape's three. */
FN(void, voice)(JNIEnv *env, jclass cls, jshortArray pcm, jint n, jint percent, jlong at,
                jfloatArray tune)
{
    jfloat t[8] = {0, 1, 0, 0, 0, 400, 100, 0};
    if ((*env)->GetArrayLength(env, tune) >= 8) {
        (*env)->GetFloatArrayRegion(env, tune, 0, 8, t);
    }
    const NcDenoise how = {t[0], t[1], t[2], t[3], t[4]};
    nc_rec_gate_shape((int)t[5], (int)t[6], t[7]);
    jshort p[1024];
    for (jint i = 0, k; i < n; i += k) {
        k = n - i < 1024 ? n - i : 1024;
        (*env)->GetShortArrayRegion(env, pcm, i, k, p);
        const float heard = nc_denoise(p, (unsigned)k, &how);
        nc_rec_voice(p, (unsigned)k, percent, at + ((jlong)i - NC_DENOISE_LATE) * 1000000000ll / NC_REC_RATE, heard);
    }
}

/* The recording's sound as far as it is at mono, into a direct buffer: how
 * many frames, up to max; last: all of it (record.h). */
FN(jint, sound)(JNIEnv *env, jclass cls, jobject buffer, jint max, jboolean game, jboolean last, jlong mono)
{
    int16_t *p = (*env)->GetDirectBufferAddress(env, buffer);
    const jlong room = (*env)->GetDirectBufferCapacity(env, buffer) / 4;
    if (!p || max <= 0) {
        return 0;
    }
    return (jint)nc_rec_pull(p, (unsigned)(max < room ? max : room), game, last, mono);
}
