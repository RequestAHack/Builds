// From hakuX Cheats, changed for Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.record

import com.requestahack.questpad.cheats.MenuPage
import com.requestahack.questpad.cheats.MenuRow
import com.requestahack.questpad.cheats.RetroMenu

/** The in-game menu's Go Live: where the stream goes, how large it is, start and end. */
class LiveMenu(
  private val options: LiveOptions, private val running: () -> GameRecorder?,
  private val start: (RetroMenu) -> Unit, private val stop: (RetroMenu) -> Unit,
  private val voice: VoiceRows,
) {
  fun root(menu: RetroMenu) = MenuPage("Go Live") { rows(menu) }

  private fun rows(menu: RetroMenu): List<MenuRow> {
    val on = running()
    val live = on?.live
    if (on != null && live == null) {
      return listOf(MenuRow("A recording runs", "Stop it first. Go Live can save the stream as a video too."))
    }
    if (on != null && live != null) {
      val state = when (live.state) {
        LiveStream.State.LIVE -> "Live, %.1f Mbps".format(live.speed / 1e6)
        LiveStream.State.ENDED -> "Ended"
        else -> "Connecting"
      }
      return listOf(
        MenuRow("End Stream", "Goes off the air.", GameRecorder.clock(on.length)) { stop(menu) },
        MenuRow("Continue Streaming", "Back to the game. Your viewers see its last picture, not this menu.") { menu.dismiss() },
        MenuRow("Status", "${on.size} on ${options.service.title}" + if (live.leftOut > 0) ". The network was too slow for ${live.leftOut} frames." else "", state) { menu.refresh() },
      ) + voice.rows(menu)
    }
    if (GameRecorder.liveEncoder() == null) return listOf(MenuRow("This phone has no H.264 encoder an app can use."))
    val rows = mutableListOf<MenuRow>()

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

    val service = options.service
    val ready = options.key.isNotEmpty() && options.server.isNotEmpty()
    rows += MenuRow(
      if (options.test) "Start Test Stream" else "Go Live",
      when {
        options.server.isEmpty() -> "Set the server first."
        !ready -> "Set your stream key first."
        else -> "Closes this menu. Only the game is shown, never the controls or menus."
      },
    ) { if (ready) start(menu) else menu.say(if (options.server.isEmpty()) "Set the server first." else "Set your stream key first.") }
    choice("Service", null, LiveService.entries, service, { it.title }) { options.service = it }
    rows += MenuRow(
      "Stream Key", service.keyAt + " It stays on this phone. Don't show it to anyone.", if (options.key.isEmpty()) "Not set" else "Set",
    ) {
      // what is kept isn't shown again
      menu.ask("${service.title} stream key" + if (options.key.isEmpty()) "" else " (empty removes it)", "", true) {
        options.key = it
        menu.refresh()
        true
      }
    }
    if (service != LiveService.TWITCH) {
      rows += MenuRow("Server", options.server.ifEmpty { "As the service gives it: rtmp:// or rtmps://" }, if (options.server.isEmpty()) "Not set" else null) {
        menu.ask("Server (rtmp:// or rtmps://)", options.server, true) { t ->
          val fine = t.isBlank() || runCatching { RtmpPublisher.parse(t.trim()) }.isSuccess
          if (fine) {
            options.server = t
            menu.refresh()
          } else {
            menu.say("That isn't an address that starts with rtmp:// or rtmps://.")
          }
          fine
        }
      }
    }
    choice("Resolution", null, LiveOptions.HEIGHTS, options.height, { "${it}p" }) { options.height = it }
    choice("Frame Rate", "The most frames a second.", listOf(60, 30), options.fps, { "$it" }) { options.fps = it }
    val all = options.picture + LiveOptions.SOUND
    choice(
      "Bitrate",
      "Your upload has to keep up: about %.1f GB an hour. A slow network makes the picture coarser for a while.".format(all / 8.0 * 3600 / 1e6),
      LiveOptions.KILOBITS.filter { it <= service.most }, options.kilobits,
      { if (it == 0) "Automatic (${minOf(LiveOptions.automatic(options.height, options.fps), service.most)} kbps)" else "$it kbps" },
    ) { options.kilobits = it }
    choice(
      "Game Sound", "A game's licensed music can get a stream's recording muted.",
      listOf(true, false), options.sound, { if (it) "ON" else "OFF" },
    ) { options.sound = it }
    rows += voice.rows(menu)
    choice("Also Save a Video", "The stream as a video in Movies/Quest Pad too.", listOf(false, true), options.save, { if (it) "ON" else "OFF" }) { options.save = it }
    if (service == LiveService.TWITCH) {
      choice(
        "Test Only", "Twitch takes the stream but shows it to nobody. How it arrives is on inspector.twitch.tv.",
        listOf(false, true), options.test, { if (it) "ON" else "OFF" },
      ) { options.test = it }
    }
    return rows
  }
}

/** The microphone's lines, the same for recordings and streams. */
class VoiceRows(private val options: RecordOptions, private val voice: () -> Boolean, private val setVoice: (Boolean, () -> Unit) -> Unit) {
  fun rows(menu: RetroMenu): List<MenuRow> {
    val on = voice()
    val volumes = RecordOptions.VOICE_VOLUMES
    val at = volumes.indexOf(options.voiceVolume).coerceAtLeast(0)
    val gates = RecordOptions.GATES
    val own = options.voiceGate < 0 && gates.none { it.first == options.voiceGate } // set by hand
    val gate = if (own) gates.indices.filter { gates[it].first < 0 }.minByOrNull { kotlin.math.abs(gates[it].first - options.voiceGate) } ?: 1
    else gates.indexOfFirst { it.first == options.voiceGate }.coerceAtLeast(0)
    val heard = RecordCore.voiceLevels()
    fun flip() = setVoice(!on) { menu.refresh() }
    fun clean(i: Int) {
      options.voiceClean = i.coerceIn(0, if (options.voiceClean == RecordOptions.CUSTOM) RecordOptions.CUSTOM else RecordOptions.CUSTOM - 1)
      menu.refresh()
    }
    fun volume(i: Int) {
      options.voiceVolume = volumes[i.coerceIn(volumes.indices)]
      menu.refresh()
    }
    fun gate(i: Int) {
      options.voiceGate = gates[i.coerceIn(gates.indices)].first
      menu.refresh()
    }
    return listOf(
      MenuRow("Microphone", "Your voice over the game's own sound. In use: ${Microphone.which(menu.activity)}.", if (on) "ON" else "OFF", step = { flip() }) { flip() },
      MenuRow(
        "Noise Gate",
        when (options.voiceGate) {
          0 -> "No gate: everything your microphone hears."
          1 -> "Always on: opens while you speak, by itself. The room and the phone's speaker stay out."
          else -> "Always on: opens only for a voice at least this loud. A steady hum never opens it."
        },
        if (own) "Custom (${options.voiceGate} dB)" else gates[gate].second, step = { gate(gate + it) },
      ) { menu.choose("Noise Gate", gates.map { it.second }, gate, ::gate) },
      if (heard == null) MenuRow("Your Level", "How loud your voice is, once you have recorded with the microphone on.")
      else MenuRow(
        "Your Level", "Your voice reaches about %.0f dB. Choose a gate about 10 dB under that. Tap to measure again.".format(heard[1]),
      ) { menu.refresh() },
      MenuRow(
        "Noise Reduction", when (options.voiceClean) {
          0 -> "Your microphone as it is."
          1 -> "Turns an air conditioner or a fan down a little. The most natural voice."
          2 -> "Turns an air conditioner or a fan well down."
          3 -> "Turns an air conditioner or a fan down as far as sounds natural."
          4 -> "For a loud room. Your voice may sound thin."
          else -> "As you set it under Advanced Sound."
        },
        RecordOptions.CLEAN[options.voiceClean], step = { clean(options.voiceClean + it) },
      ) { menu.choose("Noise Reduction", RecordOptions.CLEAN.dropLast(if (options.voiceClean == RecordOptions.CUSTOM) 0 else 1), options.voiceClean, ::clean) },
      MenuRow("Microphone Volume", "How loud your voice is over the game.", "${volumes[at]}%", step = { volume(at + it) }) {
        menu.choose("Microphone Volume", volumes.map { "$it%" }, at, ::volume)
      },
      MenuRow("Advanced Sound", "Smoothing, release, de-esser and the gate's own settings.") { menu.open(MenuPage("Advanced Sound") { advanced(menu) }) },
    )
  }

  private fun advanced(menu: RetroMenu): List<MenuRow> {
    fun row(title: String, sub: String, values: List<Int>, now: Int, shown: (Int) -> String, set: (Int) -> Unit): MenuRow {
      val at = values.indices.minByOrNull { kotlin.math.abs(values[it] - now) } ?: 0
      fun to(i: Int) {
        set(values[i.coerceIn(values.indices)])
        menu.refresh()
      }
      return MenuRow(title, sub, shown(now), step = { to(at + it) }) { menu.choose(title, values.map(shown), at, ::to) }
    }
    val tunes = VoiceTune.entries.map { t -> row(t.title, t.sub, t.values, options.tune(t), t.shown) { options.setTune(t, it) } }
    val opens = row(
      "Gate Opens At", "The loudness it takes. Closer to 0 is louder.", listOf(0, 1) + (-60..-6 step 2), options.voiceGate,
      { if (it == 0) "Off" else if (it == 1) "Automatic" else "$it dB" },
    ) { options.voiceGate = it }
    val gate = VoiceTune.HOLD.ordinal
    return tunes.subList(0, gate) + opens + tunes.subList(gate, tunes.size) +
      MenuRow("Reset These", "Everything on this page as it was at first.") {
        options.resetTunes()
        options.voiceGate = 1
        menu.refresh()
      }
  }
}
