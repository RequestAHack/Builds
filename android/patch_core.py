"""Patches zc210-libretro so it runs without separately installed files.
Usage: patch_core.py <source dir>"""
import pathlib, sys
src = pathlib.Path(sys.argv[1]).resolve()

def sub(name, old, new):
    p = src / name
    s = p.read_text(encoding="latin-1")
    if s.count(old) != 1:
        sys.exit(f"{name}: expected one match for {old!r}, found {s.count(old)}")
    p.write_text(s.replace(old, new), encoding="latin-1")

# 1. Show errors on screen, not only in the log
sub("libretro.cpp",
    '   log_cb(err ? RETRO_LOG_ERROR : RETRO_LOG_INFO, "%s\\n", buf);\n',
    '   log_cb(err ? RETRO_LOG_ERROR : RETRO_LOG_INFO, "%s\\n", buf);\n'
    '   if (err)\n   {\n'
    '      struct retro_message msg = { buf, 600 };\n'
    '      environ_cb(RETRO_ENVIRONMENT_SET_MESSAGE, &msg);\n   }\n')

# 2. Find the engine files, or unpack the built-in copies
sub("zc/zelda.cpp", "bool zc_init(const char *qpath)\n{",
    "bool zc_prepare_files(const char *qpath);\n\nbool zc_init(const char *qpath)\n{")
sub("zc/zelda.cpp",
    "   /* Allocate buffers needed to load the qst file data. */\n",
    "   if (!zc_prepare_files(qpath))\n"
    "      RETURN_ERROR_M(\"Zelda Classic: no writable folder for engine files.\");\n\n"
    "   /* Allocate buffers needed to load the qst file data. */\n")
sub("zc/zelda.cpp", "   if (!zc_initsound())\n      RETURN_ERROR;\n",
    "   if (!zc_initsound())\n      RETURN_ERROR_M(\"Zelda Classic: could not start sound.\");\n")

# 3. The quest is unpacked to a temp file: use the save folder if needed
sub("zc/qst.cpp", "   replace_filename(tpath, qstpath, TMP007);\n",
    "   replace_filename(tpath, qstpath, TMP007);\n"
    "   {\n      FILE *probe = fopen(tpath, \"ab\");\n"
    "      if (probe)\n         fclose(probe);\n"
    "      else\n         sprintf(tpath, \"%s/%s\", save_path, TMP007);\n   }\n")

# 4. A tile is 128 bytes (32 words), but this read 4 x 32 words and ran past the
#    end of the tile buffer. Android puts a guard page there, so it crashed.
sub("zc/tiles.cpp",
    "   for (int i = 0; i < 4; ++i)\n   {\n      for (int j = 0; j < 32; ++j, ++di)",
    "   {\n      for (int j = 0; j < 32; ++j, ++di)")

# 5. Startup could freeze: if the first frame was requested before the game thread
#    was waiting, the wake-up was lost and both sides waited forever. Keep track of
#    whose turn it is instead.
sub("libretro.cpp", "scond_t *cond;\n", "scond_t *cond;\nvolatile bool zc_game_turn;\n")
sub("zc/zc_exports.h", "extern int zc_state;\n",
    "extern int zc_state;\nextern volatile bool zc_game_turn;\n")
sub("libretro.cpp", "   scond_signal(cond);\n   scond_wait(cond, mutex);\n",
    "   zc_apply_cheats();\n"
    "   zc_game_turn = true;\n   scond_signal(cond);\n"
    "   while (zc_game_turn)\n      scond_wait(cond, mutex);\n")
sub("libretro.cpp", "   zc_state = ZC_RUN;\n", "   zc_state = ZC_RUN;\n   zc_game_turn = false;\n")
sub("libretro.cpp", "   zc_state = ZC_EXIT;\n   scond_signal(cond);\n",
    "   slock_lock(mutex);\n   zc_state = ZC_EXIT;\n   zc_game_turn = true;\n"
    "   scond_signal(cond);\n   slock_unlock(mutex);\n")
sub("zc/zc_sys.cpp", "   scond_signal(cond);\n   scond_wait(cond, mutex);\n",
    "   zc_game_turn = false;\n   scond_signal(cond);\n"
    "   while (!zc_game_turn)\n      scond_wait(cond, mutex);\n")
sub("zc/zelda.cpp", "   scond_wait(cond, mutex);\n",
    "   while (!zc_game_turn)\n      scond_wait(cond, mutex);\n")
sub("zc/zelda.cpp", "         kill_sfx();\n         music_stop();\n      }\n   }\n}\n",
    "         kill_sfx();\n         music_stop();\n      }\n   }\n"
    "   zc_game_turn = false;\n   slock_unlock(mutex);\n}\n")

# 6. Cheats: on/off switches, and game memory for RetroArch's cheat search
CHEATS = [("zc_inf_hearts", "hearts", "Cheat: Infinite Hearts"),
          ("zc_inf_magic", "magic", "Cheat: Infinite Magic"),
          ("zc_inf_rupees", "rupees", "Cheat: Infinite Rupees"),
          ("zc_inf_bombs", "bombs", "Cheat: Infinite Bombs"),
          ("zc_inf_keys", "keys", "Cheat: Always Have 9 Keys")]
sub("zc/zc_exports.h", "/* Libretro methods */",
    "extern bool " + ", ".join("cheat_" + c[1] for c in CHEATS) + ";\n"
    "void zc_apply_cheats(void);\nvoid *zc_memory(void);\nsize_t zc_memory_size(void);\n\n"
    "/* Libretro methods */")
sub("libretro.cpp", "      { NULL, NULL },\n",
    "".join(f'      {{ "{k}", "{t}; false|true" }},\n' for k, _, t in CHEATS) + "      { NULL, NULL },\n")
sub("libretro.cpp", "   if (startup)\n",
    "".join(f'   var.key = "{k}";\n'
            "   if (environ_cb(RETRO_ENVIRONMENT_GET_VARIABLE, &var) && var.value)\n"
            f'      cheat_{v} = !strcmp(var.value, "true");\n' for k, v, _ in CHEATS) + "\n   if (startup)\n")
sub("libretro.cpp", "   (void)id;\n   return NULL;\n",
    "   return (id == RETRO_MEMORY_SYSTEM_RAM) ? zc_memory() : NULL;\n")
sub("libretro.cpp", "   (void)id;\n   return 0;\n",
    "   return (id == RETRO_MEMORY_SYSTEM_RAM) ? zc_memory_size() : 0;\n")
(src / "zc/cheats.cpp").write_text(r"""
#include "zdefs.h"
#include "zelda.h"
#include "zc_sys.h"

bool cheat_hearts, cheat_magic, cheat_rupees, cheat_bombs, cheat_keys;

void *zc_memory(void)       { return &game; }
size_t zc_memory_size(void) { return sizeof(game); }

/* Runs between frames, while the game thread is waiting */
void zc_apply_cheats(void)
{
   if (!is_playing || zc_state)
      return;
   if (!(cheat_hearts || cheat_magic || cheat_rupees || cheat_bombs || cheat_keys))
      return;

   if (cheat_hearts && game.life > 0)
      game.life = game.maxlife;
   if (cheat_magic)
      game.magic = game.maxmagic;
   if (cheat_rupees)
   {
      int wallet = current_item(itype_wallet, true);
      int top = (wallet == 1) ? 500 : 255;
      if (get_bit(quest_rules, qr_999R) || wallet == 2)
         top = 999;
      game.rupies = top;
   }
   if (cheat_bombs)
      game.items[itype_bomb] = game.maxbombs;
   if (cheat_keys && game.keys < 9)
      game.keys = 9;

   /* same mark as the built-in cheats */
   if (!cheat)
      cheat = 1;
}
""")

sub("Makefile.common", "$(CORE_DIR)/libretro.cpp",
    "$(CORE_DIR)/zc/embedded.cpp \\\n\t\t\t\t $(CORE_DIR)/zc/cheats.cpp \\\n\t\t\t\t $(CORE_DIR)/libretro.cpp")

(src / "zc/embedded.cpp").write_text(r'''
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <alport.h>
#include "zc_exports.h"

extern char *system_path;
extern char *save_path;

#define EMBED(sym, file) \
   __asm__(".section .rodata\n.balign 16\n.global " #sym "\n.hidden " #sym "\n" #sym ":\n" \
           ".incbin \"" file "\"\n.global " #sym "_end\n.hidden " #sym "_end\n" #sym "_end:\n" \
           ".byte 0\n.balign 16\n.text\n"); \
   extern "C" __attribute__((visibility("hidden"))) const unsigned char sym[], sym##_end[];

EMBED(zc_emb_data, "@DATA@")
EMBED(zc_emb_sf2,  "@SF2@")

static char chosen[MAX_STRLEN];

static bool readable(const char *path)
{
   FILE *f = fopen(path, "rb");
   if (!f)
      return false;
   fclose(f);
   return true;
}

static bool complete(const char *dir)
{
   char p[MAX_STRLEN];
   snprintf(p, sizeof(p), "%s/zc210/zcdata.dat", dir);
   if (!readable(p))
      return false;
   snprintf(p, sizeof(p), "%s/zc210/sf2/%s.sf2", dir, sf2_file);
   return readable(p);
}

static bool put(const char *path, const unsigned char *d, const unsigned char *e)
{
   size_t n = e - d;
   struct stat st;
   if (stat(path, &st) == 0 && (size_t)st.st_size == n)
      return true;
   FILE *f = fopen(path, "wb");
   if (!f)
      return false;
   bool ok = fwrite(d, 1, n, f) == n;
   return fclose(f) == 0 && ok;
}

static bool unpack(const char *dir)
{
   char p[MAX_STRLEN];
   snprintf(p, sizeof(p), "%s/zc210", dir);
   mkdir(p, 0775);
   snprintf(p, sizeof(p), "%s/zc210/sf2", dir);
   mkdir(p, 0775);
   snprintf(p, sizeof(p), "%s/zc210/zcdata.dat", dir);
   if (!put(p, zc_emb_data, zc_emb_data_end))
      return false;
   snprintf(p, sizeof(p), "%s/zc210/sf2/default.sf2", dir);
   return put(p, zc_emb_sf2, zc_emb_sf2_end);
}

bool zc_prepare_files(const char *qpath)
{
   char qdir[MAX_STRLEN], near_sys[MAX_STRLEN];
   snprintf(qdir, sizeof(qdir) - 16, "%s", qpath);
   char *slash = strrchr(qdir, '/');
   if (slash)
      *slash = 0;
   else
      strcpy(qdir, ".");
   if (snprintf(near_sys, sizeof(near_sys), "%s/../system", qdir) >= (int)sizeof(near_sys))
      near_sys[0] = 0;

   const char *look[] = { system_path, near_sys, "/storage/emulated/0/RetroArch/system" };
   for (unsigned i = 0; i < 3; i++)
      if (complete(look[i]))
      {
         if (look[i] != chosen)
            snprintf(chosen, sizeof(chosen), "%s", look[i]);
         system_path = chosen;
         return true;
      }

   const char *write[] = { system_path, save_path, qdir };
   for (unsigned i = 0; i < 3; i++)
      if (unpack(write[i]))
      {
         if (write[i] != chosen)
            snprintf(chosen, sizeof(chosen), "%s", write[i]);
         system_path = chosen;
         strcpy(sf2_file, "default");
         return true;
      }
   return false;
}
'''.replace("@DATA@", str(src / "datfile/zcdata.dat")).replace("@SF2@", str(src / "datfile/sf2/default.sf2")))
print("patched", src)
