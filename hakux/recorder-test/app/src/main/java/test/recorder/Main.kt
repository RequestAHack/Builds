package test.recorder

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.rfandango.haku_x.record.GameRecorder
import com.rfandango.haku_x.record.RecordOptions
import com.rfandango.haku_x.record.VideoCompression
import com.rfandango.haku_x.record.VideoEncoder

/** Each compression and profile the emulator has: four seconds, a pause of two and a half, three more. */
class Main : Activity() {
  private external fun pauseGame(on: Boolean)
  private external fun useVulkan(on: Boolean)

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
    o.voice = false
    // started in the menu and stopped there: nothing to save, no harm
    pauseGame(true)
    val none = GameRecorder.start(this, o, "none")
    Thread.sleep(500)
    say("none: saved ${none.stop().saved}")
    say("DONE")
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
