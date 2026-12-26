// From hakuX Cheats, changed for Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.record

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.util.Log
import kotlin.concurrent.thread

/** The phone's microphone into a recording, from now until close: only then does it listen. */
internal class Microphone(
  private val context: Context, private val percent: () -> Int, private val gate: () -> Int, private val tune: () -> FloatArray,
  private val lost: (String) -> Unit,
) {
  @Volatile private var open = true
  private val worker = thread(name = "record.voice") { listen() }

  fun close() {
    open = false
    worker.join(1000)
  }

  @SuppressLint("MissingPermission") // asked for before one is made (allowed)
  private fun listen() {
    var mic: AudioRecord? = null
    var echo: AcousticEchoCanceler? = null
    try {
      val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
      if (least <= 0) error("no 48 kHz from it")
      val m = AudioRecord(
        MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, BLOCK * 2) * 4,
      )
      mic = m
      if (m.state != AudioRecord.STATE_INITIALIZED) error("it didn't open")
      var aloud = !headphones(context)
      if (aloud && AcousticEchoCanceler.isAvailable()) { // the game from the loudspeaker, as far as the phone can
        echo = runCatching { AcousticEchoCanceler.create(m.audioSessionId)?.apply { enabled = true } }.getOrNull()
      }
      var own = wired(context)
      m.preferredDevice = own // Android's choice, if there is none
      m.startRecording()
      if (m.recordingState != AudioRecord.RECORDSTATE_RECORDING) error("another app has it")
      val pcm = ShortArray(BLOCK)
      val stamp = AudioTimestamp()
      var frames = 0L
      RecordCore.voiceNew()
      var blocks = 0
      var only: Int? = null // as the core was told
      while (open) {
        val n = m.read(pcm, 0, pcm.size)
        if (n < 0) error("reading it: $n")
        if (n == 0) continue
        // when the first of them was heard: as the device says, or just before now
        val now = System.nanoTime()
        var at = now - n * 1_000_000_000L / RATE
        if (m.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
          val said = stamp.nanoTime + (frames - stamp.framePosition) * 1_000_000_000L / RATE
          if (said in now - 500_000_000L..at) at = said
        }
        frames += n
        var out = aloud
        if (blocks++ % 200 == 199) { // plugged in since, or out
          out = !headphones(context)
          val now = wired(context)
          if (now?.id != own?.id) {
            own = now
            m.preferredDevice = now
          }
        }
        if (only != gate() || out != aloud) {
          only = gate()
          aloud = out
          RecordCore.voiceWhen(only, aloud)
        }
        RecordCore.voice(pcm, n, percent(), at, tune())
      }
    } catch (e: Exception) {
      Log.e("QuestPad-record", "microphone: ${e.message}", e)
      if (open) lost("The microphone can't be used now: another app may have it.")
    } finally {
      runCatching { echo?.release() }
      runCatching { mic?.stop() }
      runCatching { mic?.release() }
    }
  }

  companion object {
    private const val RATE = 48_000
    private const val BLOCK = 480

    fun allowed(context: Context) =
      context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** The one on the earphones' cable, by the player's mouth; null: they have none, or there are no such earphones. */
    private fun wired(context: Context): AudioDeviceInfo? {
      val all = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getDevices(AudioManager.GET_DEVICES_INPUTS)
      return listOf(AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE)
        .firstNotNullOfOrNull { t -> all.firstOrNull { it.type == t } }
    }

    fun which(context: Context) = if (wired(context) != null) "your earphones' microphone" else "the phone's microphone"

    /** Whether the game is heard in headphones, where the microphone doesn't pick it up. */
    private fun headphones(context: Context): Boolean {
      val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
      return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
          it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == TYPE_BLE_HEADSET
      }
    }

    /** AudioDeviceInfo.TYPE_BLE_HEADSET, of Android 12. */
    private const val TYPE_BLE_HEADSET = 26
  }
}
