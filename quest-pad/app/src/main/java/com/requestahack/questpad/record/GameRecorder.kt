// From hakuX Cheats, changed for Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.record

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * One recording of the game: what the core draws into the video encoder's
 * surface and the sound it plays, into an MP4 in the phone's Movies/Quest Pad.
 * Only the game is in it: the on-screen controls and the menus are views of
 * the app's, which the core never sees, and a pause leaves nothing behind.
 * Or a live stream of it (LiveStream.kt), with or without the file: that one
 * goes on through a pause, its picture standing still.
 */
class GameRecorder private constructor(
  private val context: Context, private val video: MediaCodec, private val surface: Surface,
  private val sound: MediaCodec?, private val out: Output?, val size: VideoSize, private val description: String,
  private val options: RecordOptions, private val gameSound: Boolean, stream: ((GameRecorder) -> LiveStream)?,
) {
  /** What became of it: a line for the player. */
  class Result(val saved: Boolean, val text: String)

  private val muxer = out?.let { MediaMuxer(it.fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) }
  private val lock = Object()
  private var videoTrack = -1
  private var soundTrack = -1
  private var soundGone = sound == null
  private var muxing = false
  private var videoSamples = 0
  private var profile: String? = null

  @Volatile private var stopping = false
  @Volatile private var abandoned = false
  /** Why it can't go on, once it can't: it is to be stopped. */
  @Volatile var trouble: String? = null
    private set
  /** The video's length so far, in ms. */
  val length: Long get() = RecordCore.time(System.nanoTime()) / 1_000_000

  /** The stream, null: only a recording. */
  val live: LiveStream? = stream?.invoke(this)

  private var microphone: Microphone? = null
  /** Why the voice isn't in it any more, for the player to be told once. */
  @Volatile var voiceTrouble: String? = null

  /** The player's voice in the video from now on, or not. */
  @Synchronized
  fun setVoice(on: Boolean) {
    if (on == (microphone != null) || stopping) return
    microphone?.close()
    microphone = null
    if (on) microphone = Microphone(context, { options.voiceVolume }, { options.voiceGate }, { options.voiceTune }) { voiceTrouble = it }
  }

  @Volatile private var stoppedAt = 0L
  private lateinit var videoThread: Thread
  private var soundThread: Thread? = null
  private var result: Result? = null

  private fun start(fps: Int) {
    if (!RecordCore.begin(surface, size, fps, live != null)) error("the core didn't take the encoder's surface")
    videoThread = thread(name = "record.video") { guard("video") { drainVideo() } }
    sound?.let { s -> soundThread = thread(name = "record.sound") { guard("sound") { encodeSound(s) } } }
  }

  private fun guard(what: String, work: () -> Unit) {
    try {
      work()
    } catch (e: Exception) {
      Log.e(TAG, "$what: ${e.message}", e)
      if (what == "sound" && live != null) {
        trouble = trouble ?: "The sound encoder stopped."
      } else if (what == "sound") {
        synchronized(lock) { // the picture goes on
          soundGone = true
          startMuxer()
        }
      } else {
        trouble = trouble ?: "The video encoder stopped."
      }
    }
  }

  /** lock held: the file begins once every track is known. */
  private fun startMuxer() {
    if (muxer != null && !muxing && videoTrack >= 0 && (soundTrack >= 0 || soundGone)) {
      muxer?.start()
      muxing = true
      lock.notifyAll()
    }
  }

  /** A sample into the file, once it has begun; the sound is waited for only so long. */
  private fun write(isVideo: Boolean, buffer: ByteBuffer, info: MediaCodec.BufferInfo) = synchronized(lock) {
    if (muxer == null) return
    val until = SystemClock.uptimeMillis() + SOUND_WAIT_MS
    while (!muxing && !abandoned) {
      val left = until - SystemClock.uptimeMillis()
      if (left <= 0) {
        if (!isVideo) return // no picture yet
        soundGone = true
        startMuxer()
        break
      }
      lock.wait(left)
    }
    if (!muxing || (!isVideo && soundTrack < 0)) return
    muxer.writeSampleData(if (isVideo) videoTrack else soundTrack, buffer, info)
    if (isVideo) videoSamples++
  }

  /** A stream's picture smaller, or as it was. */
  private fun setBits(bits: Int) = ask(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bits)

  private fun ask(what: String, value: Int) {
    if (!stopping) runCatching { video.setParameters(Bundle().apply { putInt(what, value) }) }.onFailure { Log.w(TAG, "$what: ${it.message}") }
  }

  /** A copy for the stream, which sends it when the network takes it. */
  private fun copy(b: ByteBuffer, info: MediaCodec.BufferInfo): ByteArray {
    val d = b.duplicate()
    d.position(info.offset).limit(info.offset + info.size)
    return ByteArray(info.size).also { d.get(it) }
  }

  private fun header(f: MediaFormat, name: String) = f.getByteBuffer(name)?.duplicate()?.let { b -> ByteArray(b.remaining()).also { b.get(it) } }

  private fun drainVideo() {
    val info = MediaCodec.BufferInfo()
    var last = -1L
    var checkSpace = 0L
    var endBy = 0L
    while (!abandoned) {
      val i = video.dequeueOutputBuffer(info, 20_000)
      if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
        val f = video.outputFormat
        profile = f.getByteBuffer("csd-0")?.let { avcProfile(f.getString(MediaFormat.KEY_MIME), it) }
        Log.i(TAG, "video: $f")
        live?.videoHeader(*listOfNotNull(header(f, "csd-0"), header(f, "csd-1")).toTypedArray())
        if (muxer != null) synchronized(lock) {
          videoTrack = muxer.addTrack(f)
          startMuxer()
        }
      } else if (i >= 0) {
        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
          val mono = GamePicture.shownAt(info.presentationTimeUs * 1000) // the surface's: System.nanoTime's
          // never the same time twice: a frame that was on its way as the game stopped
          info.presentationTimeUs = maxOf(RecordCore.time(mono) / 1000, last + 1)
          last = info.presentationTimeUs
          video.getOutputBuffer(i)?.let {
            live?.video(last / 1000, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, copy(it, info))
            write(true, it, info)
          }
        }
        val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        video.releaseOutputBuffer(i, false)
        if (end) return
      }
      val now = SystemClock.uptimeMillis()
      if (stopping) { // an encoder that never says it is done
        if (endBy == 0L) endBy = now + END_WAIT_MS else if (now > endBy) return
      } else if (now - checkSpace > 2000) {
        checkSpace = now
        live?.let { l ->
          l.watch()
          l.trouble?.let { trouble = trouble ?: it }
        }
        if (out != null && out.free() < SPACE_KEPT) trouble = trouble ?: "The phone is almost out of space."
        if (RecordCore.stats()[2] != 0) trouble = trouble ?: "This phone's encoder didn't take the game's picture (${RecordCore.why()})."
      }
    }
  }

  private fun encodeSound(codec: MediaCodec) {
    val pcm = ByteBuffer.allocateDirect(PCM_FRAMES * 4).order(ByteOrder.nativeOrder())
    val info = MediaCodec.BufferInfo()
    var frames = 0L
    var ended = false
    var have = 0 // frames in pcm still to go, from the from-th on
    var from = 0
    var endBy = 0L
    while (!abandoned) {
      val last = stopping // before the pull: all there was goes in
      if (have == 0 && !ended) {
        have = RecordCore.sound(pcm, PCM_FRAMES, gameSound, last, if (last) stoppedAt else System.nanoTime())
        from = 0
      }
      if (have > 0 || (last && !ended)) {
        val i = codec.dequeueInputBuffer(10_000)
        if (i >= 0) {
          val time = frames * 1_000_000 / RATE
          if (have > 0) {
            val into = codec.getInputBuffer(i) ?: error("no input buffer")
            val n = minOf(have, into.remaining() / 4)
            pcm.clear()
            pcm.position(from * 4).limit((from + n) * 4)
            into.put(pcm)
            codec.queueInputBuffer(i, 0, n * 4, time, 0)
            have -= n
            from += n
            frames += n
          } else {
            codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            ended = true
            endBy = SystemClock.uptimeMillis() + END_WAIT_MS
          }
        }
      }
      while (true) {
        val o = codec.dequeueOutputBuffer(info, if (have > 0) 0 else 5_000)
        if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
          synchronized(lock) {
            live?.let { l -> header(codec.outputFormat, "csd-0")?.let(l::soundHeader) }
            if (muxer != null && !muxing && !soundGone) {
              soundTrack = muxer.addTrack(codec.outputFormat)
              startMuxer()
            }
          }
        } else if (o >= 0) {
          if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
            codec.getOutputBuffer(o)?.let {
              live?.sound(info.presentationTimeUs / 1000, copy(it, info))
              write(false, it, info)
            }
          }
          val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
          codec.releaseOutputBuffer(o, false)
          if (end) return
        } else {
          break
        }
      }
      if (ended && SystemClock.uptimeMillis() > endBy) return
    }
  }

  /** The end of it, the file finished: takes up to a few seconds. Any thread but its own; again, the same result. */
  @Synchronized
  fun stop(): Result {
    result?.let { return it }
    microphone?.close()
    microphone = null
    stoppedAt = System.nanoTime()
    val ms = RecordCore.time(stoppedAt) / 1_000_000
    val stats = RecordCore.stats()
    RecordCore.endPicture()
    runCatching { video.signalEndOfInputStream() }
    RecordCore.endSound()
    stopping = true
    videoThread.join(JOIN_MS)
    soundThread?.join(JOIN_MS)
    abandoned = true
    synchronized(lock) { lock.notifyAll() }
    videoThread.join(500)
    soundThread?.join(500)
    live?.stop()
    val whole = muxer != null && synchronized(lock) {
      runCatching {
        if (!muxing || videoSamples == 0) error("nothing in it")
        muxer?.stop()
      }.onFailure { Log.w(TAG, "not finished: ${it.message}") }.isSuccess
    }
    runCatching { muxer?.release() }
    for (c in listOfNotNull(video, sound)) {
      runCatching { c.stop() }
      runCatching { c.release() }
    }
    runCatching { surface.release() }
    out?.close(whole)
    Log.i(TAG, "stopped: ${ms / 1000.0} s, $videoSamples frames, ${stats[1]} left out, saved: $whole")
    if (live != null) {
      return Result(whole, buildString {
        append(trouble?.let { "The stream ended after ${clock(ms)}. $it" } ?: "The stream has ended: ${clock(ms)}.")
        if (whole) append(" The video is in ${out?.where}.")
      }).also { result = it }
    }
    return Result(
      whole,
      if (!whole) trouble ?: "Nothing was recorded: the video ended before the game drew a frame."
      else buildString {
        append("Saved in ${out?.where}: ${clock(ms)}, $description")
        profile?.let { append(", $it profile") }
        if (stats[1] > (stats[0] + stats[1]) / 20) append(". The encoder fell behind: try a lower resolution or 30 frames.")
        trouble?.let { append(". It ended early: $it") }
      },
    ).also { result = it }
  }

  /** The file: in the phone's gallery (Android 10 and on), or in the app's own folder. */
  private class Output(
    private val context: Context, val fd: ParcelFileDescriptor, private val uri: Uri?, private val file: File?, val where: String,
  ) {
    fun free(): Long = runCatching {
      (file?.parentFile ?: Environment.getExternalStorageDirectory()).usableSpace
    }.getOrDefault(Long.MAX_VALUE).let { if (it <= 0) Long.MAX_VALUE else it }

    fun close(keep: Boolean) {
      runCatching { fd.close() }
      if (!keep) {
        uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
        file?.delete()
      } else if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val shown = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
        val at: Uri = uri
        runCatching {
          context.contentResolver.update(at, shown, null, null)
        }.onFailure { Log.e(TAG, "the file stays hidden: ${it.message}") }
      }
    }

    companion object {
      fun open(context: Context, name: String): Output {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Quest Pad")
            put(MediaStore.Video.Media.IS_PENDING, 1)
          }
          val uri = context.contentResolver.insert(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values,
          ) ?: error("no place for the video")
          val fd = runCatching { context.contentResolver.openFileDescriptor(uri, "rw") }.getOrNull()
          if (fd == null) {
            context.contentResolver.delete(uri, null, null)
            error("the video's file can't be written")
          }
          return Output(context, fd, uri, null, "Movies/Quest Pad")
        }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        dir.mkdirs()
        val f = File(dir, name)
        val mode = ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
        return Output(context, ParcelFileDescriptor.open(f, mode), null, f, dir.path)
      }
    }
  }

  companion object {
    private const val TAG = "QuestPad-record"
    private const val RATE = 48_000
    private const val PCM_FRAMES = 4096
    private const val SOUND_WAIT_MS = 2000L
    private const val END_WAIT_MS = 2000L
    private const val JOIN_MS = 3000L
    private const val SPACE_KEPT = 300L shl 20

    fun clock(ms: Long): String {
      val s = ms / 1000
      return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** The size of a recording started now; null: the encoder has none like it. */
    fun size(o: RecordOptions, e: VideoEncoder, height: Int = o.height): VideoSize? {
      val shape = RecordCore.shape() ?: return null
      return e.size(shape[2], if (height == 0) shape[1].toInt() else height)
    }

    /** Bits a second of a recording started now. */
    fun bits(o: RecordOptions, e: VideoEncoder, s: VideoSize): Int {
      val want = if (o.megabits > 0) o.megabits * 1_000_000 else RecordOptions.automatic(e.compression, s, o.fps)
      return e.video?.bitrateRange?.clamp(want) ?: want
    }

    /** A recording from now on, or an exception that says why not. Any thread; it takes a moment. */
    fun start(context: Context, o: RecordOptions, game: String): GameRecorder {
      val e = o.encoder ?: error("This phone has no video encoder an app can use.")
      if (RecordCore.shape() == null) error("The game hasn't drawn anything yet.")
      val size = size(o, e) ?: error("This phone can't record ${e.compression.title} at this resolution. Choose a lower one.")
      return open(context, o, Want(e, o.profile, o.fps, bits(o, e, size), false), size, o.sound, game, null)
    }

    /** Streams are H.264's: every service takes it. */
    fun liveEncoder() = VideoEncoder.all.firstOrNull { it.compression == VideoCompression.H264 }

    /** A live stream from now on, or an exception that says why not: as start. o: the microphone's settings. */
    fun goLive(context: Context, l: LiveOptions, o: RecordOptions, game: String, agent: String): GameRecorder {
      val e = liveEncoder() ?: error("This phone has no H.264 encoder an app can use.")
      if (l.server.isEmpty() || l.key.isEmpty()) error("Set your stream key first.")
      val shape = RecordCore.shape() ?: error("The game hasn't drawn anything yet.")
      val size = e.size(shape[2], l.height) ?: error("This phone can't stream at this resolution. Choose a lower one.")
      val bits = l.picture * 1000
      val url = l.server
      val key = l.sentKey
      return open(context, o, Want(e, null, l.fps, bits, true), size, l.sound, if (l.save) game else null) { r ->
        LiveStream(
          url, key, agent, size.width, size.height, l.fps, bits, LiveOptions.SOUND * 1000,
          r::setBits, { r.ask(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }, { Log.i(TAG, "live: $it") },
        )
      }
    }

    /** What the video encoder is asked for. */
    private class Want(val encoder: VideoEncoder, val profile: VideoProfile?, val fps: Int, val bits: Int, val live: Boolean)

    /** game: the file's name, null: no file. */
    private fun open(
      context: Context, o: RecordOptions, w: Want, size: VideoSize, gameSound: Boolean, game: String?, stream: ((GameRecorder) -> LiveStream)?,
    ): GameRecorder {
      val e = w.encoder
      val (video, kept) = openVideo(w, size)
      var sound: MediaCodec? = null
      var out: Output? = null
      var surface: Surface? = null
      try {
        surface = video.createInputSurface()
        video.start()
        sound = runCatching { openSound(if (w.live) LiveOptions.SOUND * 1000 else 192_000) }.onFailure { Log.w(TAG, "no sound: ${it.message}") }.getOrNull()
        if (sound == null && w.live) error("This phone's sound encoder can't be used now.") // the services want both
        val stamp = SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date())
        out = game?.let { Output.open(context.applicationContext, fileName(it, stamp)) }
        val line = "${size.width}×${size.height}, ${e.compression.title}" + if (kept) "" else " (the profile wasn't taken)"
        return GameRecorder(context.applicationContext, video, surface, sound, out, size, line, o, gameSound, stream).also {
          runCatching { it.start(w.fps) }.onFailure { x ->
            it.live?.stop()
            throw x
          }
          it.setVoice(o.voice && Microphone.allowed(context))
        }
      } catch (x: Exception) {
        RecordCore.endPicture()
        RecordCore.endSound()
        runCatching { video.release() }
        runCatching { sound?.release() }
        runCatching { surface?.release() }
        out?.close(false)
        throw x
      }
    }

    fun fileName(game: String, stamp: String): String {
      val clean = game.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "").trim(' ', '.').take(60).ifEmpty { "Game" }
      return "$clean $stamp.mp4"
    }

    /** The encoder set up; false: only without the profile asked for. */
    private fun openVideo(w: Want, s: VideoSize): Pair<MediaCodec, Boolean> {
      val e = w.encoder
      val mode = if (w.live) MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR else MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
      val want = w.profile ?: e.profiles.lastOrNull() // left alone, some encoders make H.264's Baseline
      fun format(profile: Boolean, plain: Boolean) = MediaFormat.createVideoFormat(e.compression.mime, s.width, s.height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, w.bits)
        setInteger(MediaFormat.KEY_FRAME_RATE, w.fps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        if (profile) want?.let { setInteger(MediaFormat.KEY_PROFILE, it.id) }
        if (!plain) {
          setInteger(MediaFormat.KEY_PRIORITY, 0)
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
          setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
          setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
          setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
          if (e.hasBitrateMode(mode)) {
            setInteger(MediaFormat.KEY_BITRATE_MODE, mode)
          }
        }
      }
      var why: Exception? = null
      for ((profile, plain) in listOf(true to false, true to true, false to false, false to true)) {
        val c = MediaCodec.createByCodecName(e.info.name)
        try {
          c.configure(format(profile, plain), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
          return c to (profile || w.profile == null)
        } catch (x: Exception) {
          Log.w(TAG, "${e.info.name}: profile $profile, plain $plain: ${x.message}")
          c.release()
          why = x
        }
      }
      throw IllegalStateException("This phone's encoder didn't take these settings. Try a lower resolution.", why)
    }

    private fun openSound(bits: Int): MediaCodec {
      val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, bits)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PCM_FRAMES * 4)
      }
      val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
      try {
        c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        c.start()
      } catch (x: Exception) {
        c.release()
        throw x
      }
      return c
    }

    /** The profile an H.264 stream really has, by its parameter set. */
    fun avcProfile(mime: String?, csd: ByteBuffer): String? {
      if (mime != MediaFormat.MIMETYPE_VIDEO_AVC || csd.remaining() < 6) return null
      val b = ByteArray(csd.remaining()).also { csd.duplicate().get(it) }
      val at = (0..b.size - 5).firstOrNull { b[it] == 0.toByte() && b[it + 1] == 0.toByte() && b[it + 2] == 1.toByte() && b[it + 3].toInt() and 31 == 7 }
        ?: return null
      return when (b[at + 4].toInt() and 0xFF) {
        66 -> "Baseline"
        77 -> "Main"
        100 -> "High"
        else -> null
      }
    }
  }
}
