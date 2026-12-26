/* The console, stood in for: frames into the encoder's surface and sound,
 * the picture white and a 1 kHz beep for the first tenth of each second the
 * game has run. Behind the same calls as native/app/record_jni.c. */
#include "native/core/record.h"

#include <android/native_window_jni.h>
#include <jni.h>
#include <math.h>
#include <pthread.h>
#include <string.h>
#include <time.h>

#define FN(ret, name) JNIEXPORT ret JNICALL Java_com_rfandango_haku_1x_record_RecordCore_##name

static pthread_mutex_t g_mu = PTHREAD_MUTEX_INITIALIZER;
static ANativeWindow *g_win;
static int g_fps, g_drawn, g_failed;
static bool g_paused, g_started;
static int64_t g_game_ns;               /* the game's own time, at g_since */
static int64_t g_since;

static int64_t mono(void)
{
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000000000ll + ts.tv_nsec;
}

static int64_t game(int64_t now)
{
    return g_game_ns + (g_paused ? 0 : now - g_since);
}

static void sleep_to(int64_t t)
{
    const struct timespec ts = {t / 1000000000ll, t % 1000000000ll};
    clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, NULL);
}

static void *picture(void *arg)
{
    for (int64_t t = mono();;) {
        t += 1000000000ll / 60;
        sleep_to(t);
        pthread_mutex_lock(&g_mu);
        if (g_win && !g_paused && (g_fps != 30 || (t / (1000000000ll / 60)) % 2 == 0)) {
            ANativeWindow_Buffer b;
            const bool flash = game(mono()) % 1000000000ll < 100000000ll;
            if (ANativeWindow_lock(g_win, &b, NULL) == 0) {
                for (int y = 0; y < b.height; y++) {
                    memset((uint8_t *)b.bits + (size_t)y * b.stride * 4, flash ? 255 : (y * 60 / b.height), (size_t)b.width * 4);
                }
                ANativeWindow_unlockAndPost(g_win);
                g_drawn++;
            } else {
                g_failed = 1;
            }
        }
        pthread_mutex_unlock(&g_mu);
        if (mono() - t > 50000000ll) {
            t = mono();
        }
    }
    return NULL;
}

static void *sound(void *arg)
{
    static int16_t pcm[480 * 2];
    for (int64_t t = mono();;) {
        t += 10000000ll;
        sleep_to(t);
        pthread_mutex_lock(&g_mu);
        const bool on = !g_paused;
        const int64_t at = game(t);
        pthread_mutex_unlock(&g_mu);
        if (!on) {
            continue;
        }
        for (int i = 0; i < 480; i++) {
            const int64_t s = at + i * 1000000000ll / 48000;
            const bool beep = s % 1000000000ll < 100000000ll;
            pcm[i * 2] = pcm[i * 2 + 1] = beep ? (int16_t)(12000 * sin(2 * M_PI * 1000 * (double)(s % 1000000000ll) / 1e9)) : 0;
        }
        nc_rec_sound(pcm, 480, t);
    }
    return NULL;
}

JNIEXPORT void JNICALL Java_test_recorder_Main_pauseGame(JNIEnv *env, jobject o, jboolean on)
{
    const int64_t now = mono();
    pthread_mutex_lock(&g_mu);
    if (!g_started) {
        pthread_t t;
        g_started = true;
        g_since = now;
        pthread_create(&t, NULL, picture, NULL);
        pthread_create(&t, NULL, sound, NULL);
    }
    if (on != g_paused) {
        g_game_ns = game(now);
        g_since = now;
        g_paused = on;
        nc_rec_pause(on, now);
    }
    pthread_mutex_unlock(&g_mu);
}

FN(jboolean, begin)(JNIEnv *env, jclass cls, jobject surface, jint fps)
{
    pthread_mutex_lock(&g_mu);
    nc_rec_begin(mono(), g_paused);
    g_win = ANativeWindow_fromSurface(env, surface);
    ANativeWindow_setBuffersGeometry(g_win, 0, 0, WINDOW_FORMAT_RGBA_8888);
    g_fps = fps;
    g_drawn = g_failed = 0;
    pthread_mutex_unlock(&g_mu);
    return true;
}

FN(jboolean, endPicture)(JNIEnv *env, jclass cls)
{
    pthread_mutex_lock(&g_mu);
    if (g_win) {
        ANativeWindow_release(g_win);
        g_win = NULL;
    }
    pthread_mutex_unlock(&g_mu);
    return true;
}

FN(void, endSound)(JNIEnv *env, jclass cls) { nc_rec_end(); }
FN(jlong, time)(JNIEnv *env, jclass cls, jlong t) { return nc_rec_time(t, NULL); }
FN(void, encoded)(JNIEnv *env, jclass cls, jlong t) {}

/* a voice of its own in the microphone's stead: a 3 kHz beep with each flash */
FN(void, voice)(JNIEnv *env, jclass cls, jshortArray pcm, jint n, jint percent, jlong at)
{
    int16_t p[1024];
    pthread_mutex_lock(&g_mu);
    const int64_t s0 = game(mono()) - (mono() - at);
    pthread_mutex_unlock(&g_mu);
    for (int i = 0; i < n && i < 1024; i++) {
        const int64_t s = s0 + i * 1000000000ll / 48000;
        p[i] = s >= 0 && s % 1000000000ll < 100000000ll ? (int16_t)(12000 * sin(2 * M_PI * 3000 * (double)(s % 1000000000ll) / 1e9)) : 0;
    }
    nc_rec_voice(p, (unsigned)n, percent, at);
}

FN(jint, sound)(JNIEnv *env, jclass cls, jobject buffer, jint max, jboolean game_on, jboolean last, jlong t)
{
    return (jint)nc_rec_pull((*env)->GetDirectBufferAddress(env, buffer), (unsigned)max, game_on, last, t);
}

FN(jintArray, stats)(JNIEnv *env, jclass cls)
{
    const jint v[3] = {g_drawn, 0, g_failed};
    jintArray a = (*env)->NewIntArray(env, 3);
    (*env)->SetIntArrayRegion(env, a, 0, 3, v);
    return a;
}

FN(jfloatArray, shape)(JNIEnv *env, jclass cls)
{
    const jfloat v[3] = {640, 480, 4.0f / 3.0f};
    jfloatArray a = (*env)->NewFloatArray(env, 3);
    (*env)->SetFloatArrayRegion(env, a, 0, 3, v);
    return a;
}
