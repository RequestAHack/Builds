/* Minimal libretro frontend for Android. Loads and plays a quest the way
   RetroArch does: from a thread with Android's default stack size. */
#include <dlfcn.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
struct var { const char *key, *value; };
struct msg { const char *msg; unsigned frames; };
struct game { const char *path; const void *data; size_t size; const char *meta; };
static struct { const char *k; char v[64]; } opt[32];
static int nopt, frame, changes, sounding, total;
static const char *sysd, *saved, *core, *quest;
static uint32_t last;
static bool env(unsigned cmd, void *d) {
   cmd &= 0xffff;
   if (cmd == 9)  { *(const char **)d = sysd;  return true; }
   if (cmd == 31) { *(const char **)d = saved; return true; }
   if (cmd == 6)  { printf("ON-SCREEN MESSAGE: %s\n", ((struct msg *)d)->msg); return true; }
   if (cmd == 10) return true;
   if (cmd == 17) { *(bool *)d = false; return true; }
   if (cmd == 16) {
      for (struct var *v = d; v->key; v++, nopt++) {
         const char *p = strchr(v->value, ';') + 2;
         opt[nopt].k = v->key;
         snprintf(opt[nopt].v, 64, "%.*s", (int)strcspn(p, "|"), p);
      }
      return true;
   }
   if (cmd == 15) {
      struct var *v = d;
      for (int i = 0; i < nopt; i++)
         if (!strcmp(opt[i].k, v->key)) { v->value = opt[i].v; return true; }
   }
   return false;
}
static void video(const void *d, unsigned w, unsigned h, size_t pitch) {
   uint32_t s = 5381;
   if (!d) return;
   for (unsigned y = 0; y < h; y++)
      for (unsigned x = 0; x < w * 2; x++) s = s * 33 + ((const uint8_t *)d)[y * pitch + x];
   if (s != last) changes++;
   last = s;
}
static void audio(int16_t a, int16_t b) { (void)a; (void)b; }
static size_t batch(const int16_t *d, size_t n) {
   for (size_t i = 0; i < n * 2; i++) if (d[i]) { sounding++; break; }
   return n;
}
static void poll(void) {}
static int16_t state(unsigned p, unsigned dev, unsigned idx, unsigned id) {
   (void)idx; (void)dev; if (p) return 0;
   int t = frame % 240;
   if (id == 3) return t >= 100 && t < 106;                 /* Start */
   if (id == 8) return t >= 20 && t < 26;                   /* A */
   if (id == 0) return frame > 1500 && t >= 60 && t < 66;   /* B */
   if (id >= 4 && id <= 7) return frame > 1500 && (frame / 50) % 4 == (int)id - 4;
   return 0;
}
#define S(r, n, a) r (*n) a = (r (*) a)dlsym(L, "retro_" #n); if (!n) { printf("missing %s\n", #n); exit(3); }
static void *run(void *arg) {
   (void)arg;
   for (int round = 0; round < 2; round++) {
      void *L = dlopen(core, RTLD_NOW);
      if (!L) { printf("dlopen: %s\n", dlerror()); exit(3); }
      S(void, set_environment, (void *)) S(void, set_video_refresh, (void *))
      S(void, set_audio_sample, (void *)) S(void, set_audio_sample_batch, (void *))
      S(void, set_input_poll, (void *)) S(void, set_input_state, (void *))
      S(void, init, (void)) S(bool, load_game, (const struct game *)) S(void, run, (void))
      S(void, unload_game, (void)) S(void, deinit, (void))
      nopt = 0;
      set_environment(env); set_video_refresh(video); set_audio_sample(audio);
      set_audio_sample_batch(batch); set_input_poll(poll); set_input_state(state);
      init();
      struct game g = { quest, 0, 0, 0 };
      bool ok = load_game(&g);
      printf("round %d LOAD RESULT: %d\n", round, ok);
      if (!ok) exit(1);
      for (frame = 0; frame < total; frame++) {
         run();
         if (frame % 500 == 0) printf("frame %d, picture changes %d, frames with sound %d\n", frame, changes, sounding);
      }
      unload_game(); deinit(); dlclose(L);
      printf("round %d closed cleanly\n", round);
   }
   return 0;
}
int main(int c, char **v) {
   if (c < 6) return 9;
   core = v[1]; quest = v[2]; sysd = v[3]; saved = v[4]; total = atoi(v[5]);
   setvbuf(stdout, 0, _IONBF, 0);
   pthread_t t;
   pthread_create(&t, 0, run, 0);
   pthread_join(t, 0);
   printf("ALL DONE\n");
   return 0;
}
