// From hakuX Cheats (based on hakuX, https://github.com/rfandango/hakuX), changed for Quest Pad.
// GPL-3.0-or-later.
package com.requestahack.questpad.cheats

import android.content.Context
import android.util.Log
import java.io.File

/**
 * The running game's own list of cheats, kept as a RetroArch cheat file in
 * the app's storage (cheats/<quest>.cht), and the menu's settings.
 */
class CheatSession(private val context: Context) {
  val cheats = mutableListOf<Cheat>()
  private var file: File? = null
  private val prefs by lazy { context.getSharedPreferences("cheat_menu", Context.MODE_PRIVATE) }

  /** On soon after the quest starts. */
  var autoApply: Boolean
    get() = prefs.getBoolean("apply_after_load", false)
    set(v) = prefs.edit().putBoolean("apply_after_load", v).apply()
  var applyAfterToggle: Boolean
    get() = prefs.getBoolean("apply_after_toggle", true)
    set(v) = prefs.edit().putBoolean("apply_after_toggle", v).apply()

  /**
   * The quest starts: its list. engine: which build of ZQuest Classic runs;
   * another one keeps its values elsewhere, so then the cheats go off (true).
   */
  fun start(quest: String, engine: String): Boolean {
    val key = quest.replace(Regex("[^A-Za-z0-9._-]"), "_")
    file = File(context.filesDir, "cheats/$key.cht")
    reload()
    val before = prefs.getString("engine_$key", null)
    if (engine.isEmpty()) return false // offline: the same one as last time
    prefs.edit().putString("engine_$key", engine).apply()
    val stale = before != null && before != engine && cheats.any { it.enabled }
    if (stale) {
      cheats.forEach { it.enabled = false }
      save()
    }
    return stale
  }

  /** The list as last saved. */
  fun reload() {
    cheats.clear()
    file?.takeIf { it.isFile }?.let { f ->
      runCatching { CheatFile.read(f.readText()) }.getOrNull()?.let { cheats += it }
    }
  }

  fun save() {
    val f = file ?: return
    runCatching {
      f.parentFile?.mkdirs()
      val tmp = File(f.path + ".tmp")
      tmp.writeText(CheatFile.write(cheats))
      if (!tmp.renameTo(f)) error("rename")
    }.onFailure { Log.e("QuestPad", "not saved: ${it.message}") }
  }

  /** The list to the core, from the next frame on. */
  fun apply() {
    val words = IntArray(cheats.size * Cheat.WORDS)
    cheats.forEachIndexed { i, c -> c.words().copyInto(words, i * Cheat.WORDS) }
    CheatCore.setCheats(words)
  }
}
