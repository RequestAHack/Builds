// From hakuX Cheats, changed for Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.record

import com.requestahack.questpad.cheats.MenuPage
import com.requestahack.questpad.cheats.MenuRow
import com.requestahack.questpad.cheats.RetroMenu

/** The in-game menu's Record Video: start and stop, and how it is compressed. */
class RecordMenu(
  private val options: RecordOptions, private val running: () -> GameRecorder?,
  private val start: (RetroMenu) -> Unit, private val stop: (RetroMenu) -> Unit,
  private val voice: VoiceRows,
) {
  fun root(menu: RetroMenu) = MenuPage("Record Video") { rows(menu) }

  private fun rows(menu: RetroMenu): List<MenuRow> {
    val on = running()
    if (on?.live != null) return listOf(MenuRow("A live stream runs", "End it first. Go Live can save the stream as a video too."))
    if (on != null) {
      return listOf(
        MenuRow("Stop Recording", "Finishes the video and saves it.", GameRecorder.clock(on.length)) { stop(menu) },
        MenuRow("Continue Recording", "Back to the game. This menu isn't in the video.") { menu.dismiss() },
      ) + voice.rows(menu) + MenuRow("Recording at ${on.size}", "The other settings can be changed once it has stopped.")
    }
    val encoders = VideoEncoder.all
    val e = options.encoder ?: return listOf(MenuRow("This phone has no video encoder an app can use."))
    val rows = mutableListOf<MenuRow>()
    val size = GameRecorder.size(options, e)

    rows += MenuRow("Start Recording", "Closes this menu. Only the game is recorded, never the controls or menus.") { start(menu) }

    fun <T> choice(label: String, sub: String?, all: List<T>, now: T, name: (T) -> String, set: (T) -> Unit) {
      val at = all.indexOf(now).coerceAtLeast(0)
      fun to(i: Int) {
        set(all[i])
        menu.refresh()
      }
      rows += MenuRow(label, sub, name(now), step = { to(Math.floorMod(at + it, all.size)) }) {
        menu.choose(label, all.map(name), at, ::to)
      }
    }

    choice(
      "Compression", e.compression.sub + if (e.hardware) "" else " No hardware for it here: the game may slow down.",
      encoders, e, { it.compression.title },
    ) { options.encoder = it }
    val profile = options.profile
    choice(
      "Profile", profile?.sub ?: "The best one this phone has" + (e.profiles.lastOrNull()?.let { ": ${it.title}." } ?: "."), listOf<VideoProfile?>(null) + e.profiles, profile,
      { it?.title ?: "Automatic" },
    ) { options.profile = it }

    fun height(h: Int): String {
      val s = GameRecorder.size(options, e, h)
      val name = if (h == 0) "Same as Game" else "${h}p"
      return if (s == null) name else "$name ($s)"
    }
    val heights = RecordOptions.HEIGHTS.filter { it == 0 || GameRecorder.size(options, e, it) != null }
    choice(
      "Resolution",
      when {
        size == null -> "This phone can't record this one."
        !e.keepsUp(size, options.fps) -> "The phone may not keep up with this at ${options.fps} frames a second."
        else -> "The game's shape, without black bars."
      },
      heights, options.height.takeIf { it in heights } ?: options.height, ::height,
    ) { options.height = it }
    choice("Frame Rate", "The most frames a second. A slower game stays as it is.", listOf(60, 30), options.fps, { "$it" }) { options.fps = it }

    val bits = size?.let { GameRecorder.bits(options, e, it) }
    choice(
      "Bitrate",
      bits?.let { "More is sharper and larger: about %d MB a minute.".format((it / 8.0 * 60 / 1e6).toInt() + 1) },
      RecordOptions.MEGABITS, options.megabits,
      { m ->
        val auto = size?.let { RecordOptions.automatic(e.compression, it, options.fps) / 1e6 }
        if (m > 0) "$m Mbps" else if (auto == null) "Automatic" else "Automatic (%.1f Mbps)".format(auto)
      },
    ) { options.megabits = it }
    choice("Game Sound", "The game's own sound in the video.", listOf(true, false), options.sound, { if (it) "ON" else "OFF" }) { options.sound = it }
    return rows + voice.rows(menu)
  }
}
