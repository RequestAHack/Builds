package com.requestahack.questpad.capture

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import java.nio.ByteBuffer
import kotlin.concurrent.thread
import kotlin.math.abs

/** Where the compressed picture and sound go: a file, or a live stream. Called from two threads. */
interface Sink {
  fun formats(video: MediaFormat, audio: MediaFormat)
  /** at: microseconds from the start. The data is only good during the call. */
  fun video(data: ByteBuffer, info: MediaCodec.BufferInfo)
  fun audio(data: ByteBuffer, info: MediaCodec.BufferInfo)
  fun close()
}

/** Samples on their way from one thread to another, the oldest lost when nobody takes them. */
private class Fifo(size: Int) {
  private val b = ShortArray(size)
  private var from = 0
  private var n = 0

  @Synchronized fun put(s: ShortArray, count: Int = s.size) {
    for (i in 0 until count) {
      b[(from + n) % b.size] = s[i]
      if (n < b.size) n++ else from = (from + 1) % b.size
    }
  }

  @Synchronized fun take(into: ShortArray): Int {
    val k = minOf(n, into.size)
    for (i in 0 until k) into[i] = b[(from + i) % b.size]
    from = (from + k) % b.size
    n -= k
    return k
  }

  @Synchronized fun size() = n
  @Synchronized fun clear() { n = 0 }
  /** No more than this many waiting: the sound stays close to the picture. */
  @Synchronized fun trim(most: Int) {
    if (n > most) {
      from = (from + n - most) % b.size
      n = most
    }
  }
}

/**
 * The game's picture and sound, compressed. The picture is copied off the
 * game's own surface, below the pad and the menus, so those are never in it.
 */
class Capture(
  private val surface: SurfaceView,
  private val settings: CaptureSettings,
  private val sink: Sink,
  /** The second try, when the first gave no picture: H.264 as the phone likes it. */
  private val plain: Boolean,
  private val failed: (String) -> Unit,
) {
  private val w = settings.width
  private val h = settings.height
  private val gameW = h * 4 / 3
  private val videoThread = HandlerThread("capture").apply { start() }
  private val video = Handler(videoThread.looper)
  private lateinit var encoder: MediaCodec
  private lateinit var input: Surface
  private val bitmaps = List(2) { Bitmap.createBitmap(gameW, h, Bitmap.Config.ARGB_8888) }
  private var turn = 0
  private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

  /** The game's picture on its surface. */
  @Volatile var source = Rect()
  @Volatile var micOn = settings.mic
  @Volatile private var going = true
  @Volatile private var pausedAt = 0L
  @Volatile private var began = 0L
  /** Time spent paused, by when the pause ended. */
  @Volatile private var gaps = listOf<Pair<Long, Long>>()

  private val game = Fifo(48000 * 2)
  private val voice = Fifo(48000)
  private var videoFormat: MediaFormat? = null
  private var audioFormat: MediaFormat? = null
  private val open = Object()
  @Volatile private var ready = false
  private val threads = mutableListOf<Thread>()
  /** Pictures drawn for the encoder, and those that came out of it. */
  @Volatile var frames = 0
    private set
  @Volatile var encoded = 0
    private set
  /** What the last copy of the game's picture said, when it failed. */
  @Volatile var trouble = ""
    private set

  /** Microseconds recorded so far. */
  fun time(): Long = if (began == 0L) 0 else at(if (pausedAt != 0L) pausedAt else System.nanoTime())

  private fun at(nanos: Long) = (nanos - began - gaps.sumOf { (end, long) -> if (nanos >= end) long else 0L }) / 1000

  fun start() {
    val f = if (plain) VideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 0, 0, "H.264", "plain") else settings.profile
    fun format(withProfile: Boolean) = MediaFormat.createVideoFormat(f.mime, w, h).apply {
      setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
      setInteger(MediaFormat.KEY_BIT_RATE, settings.bitrate)
      setInteger(MediaFormat.KEY_FRAME_RATE, settings.fps)
      setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
      if (withProfile && f.profile != 0) {
        setInteger(MediaFormat.KEY_PROFILE, f.profile)
        setInteger(MediaFormat.KEY_LEVEL, f.level)
      }
    }
    encoder = MediaCodec.createEncoderByType(f.mime)
    try {
      encoder.configure(format(true), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    } catch (e: Exception) {
      Log.w(TAG, "without the profile: $e")
      encoder.release()
      encoder = MediaCodec.createEncoderByType(f.mime)
      encoder.configure(format(false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }
    input = encoder.createInputSurface()
    encoder.start()
    began = System.nanoTime()
    threads += thread(name = "capture-video") { guarded { drainVideo() } }
    threads += thread(name = "capture-sound") { guarded { sound() } }
    threads += thread(name = "capture-mic") { guarded { mic() } }
    video.post(::frame)
    Log.i(TAG, "capture ${f.format} ${f.profileName} ${w}x$h ${settings.fps} fps ${settings.bitrate / 1000} kbit")
  }

  private inline fun guarded(job: () -> Unit) {
    try {
      job()
    } catch (e: Exception) {
      Log.e(TAG, "capture", e)
      if (going) failed(e.message ?: e.javaClass.simpleName)
    }
  }

  fun pause(on: Boolean) {
    if (on == (pausedAt != 0L)) return
    if (on) pausedAt = System.nanoTime()
    else {
      val now = System.nanoTime()
      gaps = gaps + (now to now - pausedAt)
      pausedAt = 0
      game.clear()
      voice.clear()
    }
  }

  // ------------------------------------------------------------ the picture

  private var due = 0L

  private fun frame() {
    if (!going) return
    val step = 1_000_000_000L / settings.fps
    val now = System.nanoTime()
    due = if (due == 0L || now - due > step * 4) now + step else due + step
    val from = source
    if (pausedAt != 0L || from.isEmpty || !surface.holder.surface.isValid) {
      again()
      return
    }
    val b = bitmaps[turn]
    turn = 1 - turn
    try {
      PixelCopy.request(surface, from, b, { result ->
        if (result != PixelCopy.SUCCESS) trouble = "copy $result"
        if (result == PixelCopy.SUCCESS && going && pausedAt == 0L) guarded { draw(b) }
        again()
      }, video)
    } catch (e: IllegalArgumentException) { // the surface has just gone
      again()
    }
  }

  private fun again() {
    if (going) video.postDelayed(::frame, maxOf(0, (due - System.nanoTime()) / 1_000_000))
  }

  private fun draw(b: Bitmap) {
    val c = input.lockHardwareCanvas()
    try {
      if (w != gameW) c.drawColor(Color.BLACK)
      c.drawBitmap(b, (w - gameW) / 2f, 0f, paint)
    } finally {
      input.unlockCanvasAndPost(c)
    }
    frames++
  }

  private fun drainVideo() {
    val info = MediaCodec.BufferInfo()
    var last = -1L
    var idle = 0
    while (true) {
      val i = encoder.dequeueOutputBuffer(info, 10_000)
      if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) formatIs(encoder.outputFormat, null)
      if (i < 0) {
        if (drained && ++idle > 200) return // its end should have come long ago
        continue
      }
      val data = encoder.getOutputBuffer(i)!!
      if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && waitOpen()) {
        // the surface stamps each picture with the clock it was drawn at
        encoded++
        last = maxOf(last + 1, at(info.presentationTimeUs * 1000))
        info.presentationTimeUs = last
        sink.video(data, info)
      }
      encoder.releaseOutputBuffer(i, false)
      if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
    }
  }

  // ------------------------------------------------------------ the sound

  /** The game's sound from the page: 16-bit stereo at its own rate. */
  fun sound(rate: Int, pcm: ByteArray) {
    if (pausedAt != 0L || !settings.gameSound) return
    val s = ShortArray(pcm.size / 2)
    ByteBuffer.wrap(pcm).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s)
    if (rate == RATE) {
      game.put(s)
      return
    }
    val n = (s.size / 2L * RATE / rate).toInt()
    val out = ShortArray(n * 2)
    for (i in 0 until n) {
      val x = i.toDouble() * rate / RATE
      val a = x.toInt().coerceAtMost(s.size / 2 - 1)
      val b = minOf(a + 1, s.size / 2 - 1)
      for (c in 0..1) out[i * 2 + c] = (s[a * 2 + c] + (s[b * 2 + c] - s[a * 2 + c]) * (x - a)).toInt().toShort()
    }
    game.put(out)
  }

  @SuppressLint("MissingPermission") // the mic goes on only with it; without, this throws and it stays silent
  private fun mic() {
    var rec: AudioRecord? = null
    val b = ShortArray(960)
    try {
      while (going) {
        if (!micOn || pausedAt != 0L) {
          rec?.run { stop(); release() }
          rec = null
          Thread.sleep(50)
          continue
        }
        if (rec == null) {
          val size = maxOf(9600, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))
          // On the loudspeaker the source meant for calls takes the phone's own sound out again. On
          // headphones there is none to hear, and the plain microphone sounds fuller.
          val alone = headphones()
          rec = try {
            AudioRecord(if (alone) MediaRecorder.AudioSource.MIC else MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
          } catch (e: Exception) {
            null
          }
          if (rec?.state != AudioRecord.STATE_INITIALIZED) {
            Log.w(TAG, "no microphone")
            rec?.release()
            rec = null
            micOn = false
            failedMic?.invoke()
            continue
          }
          if (!alone && AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true
          rec.startRecording()
          Log.i(TAG, "mic on, headphones $alone")
        }
        val n = rec.read(b, 0, b.size)
        if (n > 0) voice.put(b, n)
      }
    } finally {
      rec?.release()
    }
  }

  var failedMic: (() -> Unit)? = null

  private fun headphones() = (surface.context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
    .getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
      it.type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

  /** Mixes and compresses by the clock: silence where nothing came, so that sound and picture keep together. */
  private fun sound() {
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
      setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
      setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
      setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, BLOCK * 4)
    }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    codec.start()
    val info = MediaCodec.BufferInfo()
    val g = ShortArray(BLOCK * 2)
    val v = ShortArray(BLOCK)
    var done = 0L // samples put in
    var flowing = false
    try {
      while (true) {
        val ending = !going
        val want = time() * RATE / 1_000_000 - LATE
        if (ending || done + BLOCK <= want) {
          val i = codec.dequeueInputBuffer(20_000)
          if (i >= 0) {
            // a cushion first, then steady; too much waiting is let go
            if (!flowing && game.size() >= CUSHION * 2) flowing = true
            game.trim(CUSHION * 6)
            voice.trim(CUSHION * 3)
            val gn = if (flowing) game.take(g) else 0
            if (flowing && gn < g.size) flowing = false
            val vn = voice.take(v)
            val to = codec.getInputBuffer(i)!!
            to.clear()
            to.order(java.nio.ByteOrder.nativeOrder()) // as the encoder wants its samples
            for (k in 0 until BLOCK) {
              val say = if (k < vn) v[k] * 1.2f else 0f
              for (c in 0..1) {
                val play = if (k * 2 + c < gn) g[k * 2 + c].toFloat() else 0f
                to.putShort(soft(play + say))
              }
            }
            codec.queueInputBuffer(i, 0, BLOCK * 4, done * 1_000_000 / RATE, if (ending) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            done += BLOCK
          }
          if (ending) {
            drain(codec, info, true)
            return
          }
        } else Thread.sleep(5)
        drain(codec, info, false)
      }
    } finally {
      codec.stop()
      codec.release()
    }
  }

  /** Loud voice over loud music bends towards the top, where cutting it off would crackle. */
  private fun soft(x: Float): Short {
    val a = abs(x)
    if (a <= KNEE) return x.toInt().toShort()
    val room = 32767f - KNEE
    val y = KNEE + room * (1f - 1f / (1f + (a - KNEE) / room))
    return (if (x < 0) -y else y).toInt().toShort()
  }

  private fun drain(codec: MediaCodec, info: MediaCodec.BufferInfo, all: Boolean) {
    while (true) {
      val i = codec.dequeueOutputBuffer(info, if (all) 200_000 else 0)
      if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
        formatIs(null, codec.outputFormat)
        continue
      }
      if (i < 0) return
      if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && waitOpen()) sink.audio(codec.getOutputBuffer(i)!!, info)
      codec.releaseOutputBuffer(i, false)
      if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
    }
  }

  // ------------------------------------------------------------ both

  /** The sink opens once it knows both formats. */
  private fun formatIs(v: MediaFormat?, a: MediaFormat?) = synchronized(open) {
    if (v != null) videoFormat = v
    if (a != null) audioFormat = a
    val vf = videoFormat
    val af = audioFormat
    if (vf != null && af != null && !ready) {
      sink.formats(vf, af)
      ready = true
      open.notifyAll()
    }
  }

  private fun waitOpen(): Boolean = synchronized(open) {
    var left = 50
    while (!ready && left-- > 0) open.wait(100)
    ready
  }

  @Volatile private var drained = false

  /** Not on the UI thread: it finishes what is under way. */
  fun stop() {
    if (!going) return
    going = false
    video.removeCallbacksAndMessages(null)
    videoThread.quitSafely()
    videoThread.join(2000)
    runCatching { encoder.signalEndOfInputStream() }
    drained = true
    threads.forEach { it.join(5000) }
    runCatching { sink.close() }.onFailure { failed(it.message ?: "The recording couldn't be finished.") }
    runCatching { encoder.stop() }
    encoder.release()
    input.release()
    Log.i(TAG, "capture done: $frames pictures in ${time() / 1000} ms")
  }

  private companion object {
    const val TAG = "QuestPad"
    const val RATE = 48000
    const val BLOCK = 1024
    const val KNEE = 24000f
    /** 40 ms of sound held against unevenness, and how far behind the clock it is mixed. */
    const val CUSHION = 1920
    const val LATE = 960
  }
}
