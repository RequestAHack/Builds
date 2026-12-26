package test.recorder

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.rfandango.haku_x.record.GameRecorder
import com.rfandango.haku_x.record.LiveOptions
import com.rfandango.haku_x.record.LiveService
import com.rfandango.haku_x.record.RecordCore
import com.rfandango.haku_x.record.RecordOptions
import com.rfandango.haku_x.record.RecordSession
import com.rfandango.haku_x.record.VideoJoiner
import com.rfandango.haku_x.record.VideoCompression
import com.rfandango.haku_x.record.VideoEncoder
import com.rfandango.haku_x.record.VoiceTune
import java.io.File

/** Each compression and profile the emulator has: four seconds, a pause of two and a half, three more. */
class Main : Activity() {
  private external fun pauseGame(on: Boolean)
  private external fun useVulkan(on: Boolean)
  private external fun useQueue(on: Boolean)
  private external fun saveGame(): Long
  private external fun loadGame(at: Long)

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    if (started) return // Android made the activity again: the run goes on
    started = true
    Thread(::run).start()
  }

  private fun say(t: String) = Log.i("RECTEST", t)

  private fun run() {
    System.loadLibrary("standin")
    val o = RecordOptions(this)
    for (e in VideoEncoder.all) say("encoder ${e.compression} ${e.info.name} hardware ${e.hardware} profiles ${e.profiles.map { it.title }}")
    for (e in VideoEncoder.all) for (p in listOf(null) + e.profiles) {
      one("${e.compression.name}_${p?.title ?: "Automatic"}", fromMenu = false, stopPaused = false, o.apply {
        encoder = e; profile = p; height = 0; fps = 30; megabits = 0; sound = true
      })
    }
    val h264 = VideoEncoder.all.first { it.compression == VideoCompression.H264 }
    one("menu_720_60", fromMenu = true, stopPaused = true, o.apply { encoder = h264; profile = null; height = 720; fps = 60; megabits = 5 })
    one("mute", fromMenu = false, stopPaused = false, o.apply { height = 480; fps = 30; sound = false })
    o.sound = true
    useVulkan(true) // as hakuX draws
    one("vulkan", fromMenu = false, stopPaused = false, o)
    one("vulkan_720_60", fromMenu = true, stopPaused = true, o.apply { height = 720; fps = 60 })
    useVulkan(false)
    o.apply { height = 480; fps = 30; sound = false }
    // the microphone alone, whose beeps are 3 kHz
    one("voice", fromMenu = false, stopPaused = false, o.apply { voice = true; voiceVolume = 100 })
    o.voiceGate = -28
    one("voice_gate", fromMenu = false, stopPaused = false, o)
    o.voiceGate = 0
    o.setTune(VoiceTune.REDUCE, 12)
    o.setTune(VoiceTune.DEESS, 6)
    if (o.voiceClean != RecordOptions.CUSTOM || o.voiceTune.let { it.size != 8 || it[0] != 12f || it[2] != 2f || it[4] != 6f || it[5] != 400f }) say("FAILED: the settings ${o.voiceTune.toList()}")
    one("voice_always", fromMenu = false, stopPaused = false, o)
    o.voice = false
    o.sound = true
    useVulkan(true)
    useQueue(true)
    rewind("rewind", o.apply { height = 480; fps = 30 })
    rewind("rewind_60", o.apply { fps = 60; encoder = h264 })
    useQueue(false)
    o.fps = 30
    live("live", 1935, "k", o, save = true)
    live("again", 1936, "k", o, save = false)
    live("nobody", 1939, "secret", o, save = false)
    useVulkan(false)
    // started in the menu and stopped there: nothing to save, no harm
    pauseGame(true)
    val none = GameRecorder.start(this, o, "none")
    Thread.sleep(500)
    say("none: saved ${none.stop().saved}")
    say("DONE")
  }

  /**
   * As the app does it with savestates (NativeCoreActivity.keepRecording, goOnRecording): saved after 3.4 s,
   * 2.7 more, loaded; 1.3 s, saved again and loaded at once; 1.7 s, the first loaded; 2.15 s, saved
   * and loaded at once; 1.95 s. 7.5 s in three pieces are left.
   */
  private fun rewind(name: String, o: RecordOptions) {
    try {
      pauseGame(false)
      Thread.sleep(300)
      var r = GameRecorder.start(this, o, name)

      var n = 0

      fun play(ms: Long) = Thread.sleep(ms)

      fun save(): Pair<Long, RecordSession> {
        pauseGame(true)
        return saveGame() to r.saved(name, File(filesDir, "${name}_${n++}.pcm"))!!
      }

      fun load(s: Pair<Long, RecordSession>) {
        pauseGame(true)
        val left = r.goBack(s.second, name, ends = true)!!
        loadGame(s.first)
        RecordCore.hold(true)
        r = GameRecorder.resume(this, o, left)
        while (!RecordCore.ready()) Thread.sleep(4)
        Thread.sleep(700)
        RecordCore.hold(false)
      }
      play(3400)
      val first = save()
      pauseGame(false)
      play(2700)
      load(first)
      play(1300)
      load(save())
      play(1700)
      load(first)
      play(2150)
      load(save())
      play(1950)
      val at = r.length
      val s = r.pieces()!!
      val t = System.nanoTime()
      val end = VideoJoiner.join(this, s)
      say("$name: saved ${end.saved} in ${(System.nanoTime() - t) / 1_000_000} ms: ${end.text} ${s.pieces.size} pieces of ${s.files.size}, $at ms")
    } catch (e: Throwable) {
      Log.e("RECTEST", "$name: FAILED ${e.message}", e)
    }
  }

  /** A stream to a server on the computer the emulator runs on: as a recording, its pause in it. */
  private fun live(name: String, port: Int, key: String, o: RecordOptions, save: Boolean) {
    try {
      val l = LiveOptions(this).apply {
        service = LiveService.CUSTOM; server = "rtmp://10.0.2.2:$port/app"; this.key = key
        height = 480; fps = 30; kilobits = 1500; sound = true; this.save = save
      }
      pauseGame(false)
      val r = GameRecorder.goLive(this, l, o, name, "test")
      val states = mutableListOf<Any>()
      for (i in 0 until 180) {
        if (i == 60) pauseGame(true)
        if (i == 100) pauseGame(false)
        r.live!!.state.let { if (states.lastOrNull() != it) states += it }
        if (r.trouble != null) break
        Thread.sleep(100)
      }
      say("$name: states $states, speed ${r.live!!.speed}, left out ${r.live!!.leftOut}")
      val t = System.nanoTime()
      val end = r.stop()
      say("$name: live over, saved ${end.saved} in ${(System.nanoTime() - t) / 1_000_000} ms: ${end.text}")
    } catch (e: Throwable) {
      Log.e("RECTEST", "$name: FAILED ${e.message}", e)
    }
  }

  private fun one(name: String, fromMenu: Boolean, stopPaused: Boolean, o: RecordOptions) {
    if (GameRecorder.size(o, o.encoder!!) == null) {
      say("$name: this encoder has no such size")
      return
    }
    try {
      pauseGame(fromMenu)
      Thread.sleep(300)
      val r = GameRecorder.start(this, o, name)
      if (fromMenu) {
        Thread.sleep(1500)
        pauseGame(false)
      }
      Thread.sleep(4000)
      pauseGame(true)
      Thread.sleep(2500)
      pauseGame(false)
      Thread.sleep(3000)
      if (stopPaused) pauseGame(true)
      val t = System.nanoTime()
      val end = r.stop()
      say("$name: saved ${end.saved} in ${(System.nanoTime() - t) / 1_000_000} ms: ${end.text}; trouble ${r.trouble} ${r.voiceTrouble}")
    } catch (e: Throwable) {
      Log.e("RECTEST", "$name: FAILED ${e.message}", e)
    }
  }

  private companion object {
    var started = false
  }
}
