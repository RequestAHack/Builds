// From hakuX Cheats, changed for Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.record

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import kotlin.math.roundToInt

/** A profile of a compression: its name, MediaCodec's number, and a line on what it is for. */
class VideoProfile(val title: String, val id: Int, val sub: String)

/** The compressions an MP4 takes and phones have encoders for. bits: Automatic's, per pixel. */
enum class VideoCompression(
  val title: String, val sub: String, val mime: String, val bits: Double, val profiles: List<VideoProfile>,
) {
  H264(
    "H.264 (AVC)", "Plays everywhere. The largest files.", MediaFormat.MIMETYPE_VIDEO_AVC, 0.12,
    listOf(
      VideoProfile("Baseline", CodecProfileLevel.AVCProfileBaseline, "For very old players. The lowest quality for its size."),
      VideoProfile("Main", CodecProfileLevel.AVCProfileMain, "A middle way."),
      VideoProfile("High", CodecProfileLevel.AVCProfileHigh, "The best quality for its size. Plays nearly everywhere."),
    ),
  ),
  H265(
    "H.265 (HEVC)", "Smaller files at the same quality. Plays on most newer devices.", MediaFormat.MIMETYPE_VIDEO_HEVC, 0.08,
    listOf(VideoProfile("Main", CodecProfileLevel.HEVCProfileMain, "The one for an 8-bit picture, like these games have.")),
  ),
  AV1(
    "AV1", "The smallest files. Needs a recent device to play.", "video/av01", 0.065,
    listOf(VideoProfile("Main", CodecProfileLevel.AV1ProfileMain8, "The one for an 8-bit picture, like these games have.")),
  ),
}

/** The phone's encoder for a compression, and what it can do. */
class VideoEncoder(val compression: VideoCompression, val info: MediaCodecInfo, val hardware: Boolean) {
  private val caps = info.getCapabilitiesForType(compression.mime)
  val video: MediaCodecInfo.VideoCapabilities? = caps.videoCapabilities
  private val levels = caps.profileLevels.orEmpty()

  /** The profiles it says it has (H.264's constrained ones count as theirs). */
  val profiles = compression.profiles.filter { p ->
    levels.any { l ->
      l.profile == p.id || compression == VideoCompression.H264 && (
        p.id == CodecProfileLevel.AVCProfileBaseline && l.profile == CodecProfileLevel.AVCProfileConstrainedBaseline ||
          p.id == CodecProfileLevel.AVCProfileHigh && l.profile == CodecProfileLevel.AVCProfileConstrainedHigh
        )
    }
  }

  fun hasBitrateMode(mode: Int) = caps.encoderCapabilities?.isBitrateModeSupported(mode) == true

  /** The nearest size it takes to one of that shape and height; null: none like it. */
  fun size(shape: Float, height: Int): VideoSize? {
    val v = video ?: return VideoSize.of(shape, height, 2, 2)
    val aw = maxOf(2, v.widthAlignment)
    val ah = maxOf(2, v.heightAlignment)
    val s = VideoSize.of(shape, height, aw, ah)
    return s.takeIf { runCatching { v.isSizeSupported(s.width, s.height) }.getOrDefault(false) }
  }

  /** Whether it keeps up with the game at that size, as far as it says. */
  fun keepsUp(s: VideoSize, fps: Int) =
    runCatching { video?.areSizeAndRateSupported(s.width, s.height, fps.toDouble()) != false }.getOrDefault(false)

  companion object {
    /** The compressions with an encoder that takes a surface, the hardware's before a software one. */
    val all: List<VideoEncoder> by lazy {
      val infos = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList() }.getOrDefault(emptyList())
      VideoCompression.entries.mapNotNull { c ->
        infos.filter { i ->
          i.isEncoder && i.supportedTypes.any { it.equals(c.mime, true) } && runCatching {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in i.getCapabilitiesForType(c.mime).colorFormats
          }.getOrDefault(false)
        }.map { VideoEncoder(c, it, hardware(it)) }.sortedByDescending { it.hardware }.firstOrNull()
      }
    }

    private fun hardware(i: MediaCodecInfo) =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) i.isHardwareAccelerated
      else !i.name.startsWith("OMX.google.") && !i.name.startsWith("c2.android.")
  }
}

data class VideoSize(val width: Int, val height: Int) {
  override fun toString() = "$width × $height"

  companion object {
    /** A size of that shape and height, both multiples of what the encoder asks for. */
    fun of(shape: Float, height: Int, alignWidth: Int = 2, alignHeight: Int = 2): VideoSize {
      fun near(v: Float, a: Int) = maxOf(a, (v / a).roundToInt() * a)
      return VideoSize(near(height * shape, alignWidth), near(height.toFloat(), alignHeight))
    }
  }
}

/** What the player chose for recordings, kept with the menus' settings. */
class RecordOptions(context: Context) {
  private val prefs = context.getSharedPreferences("record", Context.MODE_PRIVATE)

  /** One the phone has an encoder for; null: it has none at all. */
  var encoder: VideoEncoder?
    get() {
      val name = prefs.getString("compression", null)
      return VideoEncoder.all.firstOrNull { it.compression.name == name } ?: VideoEncoder.all.firstOrNull()
    }
    set(v) = prefs.edit().putString("compression", v?.compression?.name).apply()

  /** For the compression chosen; null: the best the encoder has (its last). */
  var profile: VideoProfile?
    get() = encoder?.let { e -> prefs.getString("profile_${e.compression.name}", null)?.let { n -> e.profiles.firstOrNull { it.title == n } } }
    set(v) {
      val e = encoder ?: return
      prefs.edit().putString("profile_${e.compression.name}", v?.title).apply()
    }

  /** The picture's height; 0: the game's own. */
  var height: Int
    get() = prefs.getInt("height", 720)
    set(v) = prefs.edit().putInt("height", v).apply()

  var fps: Int
    get() = if (prefs.getInt("fps", 60) == 30) 30 else 60
    set(v) = prefs.edit().putInt("fps", v).apply()

  /** In Mbit/s; 0: by the size, the frame rate and the compression. */
  var megabits: Int
    get() = prefs.getInt("megabits", 0)
    set(v) = prefs.edit().putInt("megabits", v).apply()

  var sound: Boolean
    get() = prefs.getBoolean("sound", true)
    set(v) = prefs.edit().putBoolean("sound", v).apply()

  /** The player's voice over the game. */
  var voice: Boolean
    get() = prefs.getBoolean("voice", false)
    set(v) = prefs.edit().putBoolean("voice", v).apply()

  /** Its noise gate: one of GATES' numbers (RecordCore.voiceWhen's). */
  @Volatile private var gate = prefs.getInt("voice_gate", if (prefs.getBoolean("voice_spoken", true)) 1 else 0)
  var voiceGate: Int
    get() = gate
    set(v) {
      gate = v
      prefs.edit().putInt("voice_gate", v).apply()
    }

  /** How much of its steady noise, a fan's or an air conditioner's, is taken out: one of CLEAN's, the last: as set by hand. */
  @Volatile private var clean = prefs.getInt("voice_strength", if (prefs.getBoolean("voice_clean", true)) 3 else 0).coerceIn(CLEAN.indices)
  var voiceClean: Int
    get() = clean
    set(v) {
      clean = v
      prefs.edit().putInt("voice_strength", v).apply()
      tuned = null
    }

  /** One of the sound's finer settings, as it is now: the preset's, or the player's own. */
  fun tune(t: VoiceTune): Int = when {
    t.ofNoise && clean < CUSTOM -> t.presets[clean]
    else -> prefs.getInt("tune_${t.name}", t.presets[3])
  }

  /** Changed by hand: the noise reduction's make it the player's own, from what the preset had. */
  fun setTune(t: VoiceTune, v: Int) {
    val e = prefs.edit()
    if (t.ofNoise && clean < CUSTOM) {
      for (o in VoiceTune.entries) if (o.ofNoise) e.putInt("tune_${o.name}", if (clean == 0 && o != VoiceTune.REDUCE) o.presets[3] else tune(o))
      clean = CUSTOM
      e.putInt("voice_strength", CUSTOM)
    }
    e.putInt("tune_${t.name}", v).apply()
    tuned = null
  }

  /** All of them as they were first, and the noise reduction at High. */
  fun resetTunes() {
    prefs.edit().apply { for (t in VoiceTune.entries) remove("tune_${t.name}") }.apply()
    voiceClean = 3
  }

  @Volatile private var tuned: FloatArray? = null

  /** For the core (native/app/record_jni.c voice). */
  val voiceTune: FloatArray
    get() = tuned ?: FloatArray(VoiceTune.entries.size) { i -> VoiceTune.entries[i].let { tune(it) * it.unit } }.also { tuned = it }

  /** How loud, in percent. */
  @Volatile private var loud = prefs.getInt("voice_volume", 150)
  var voiceVolume: Int
    get() = loud
    set(v) {
      loud = v
      prefs.edit().putInt("voice_volume", v).apply()
    }

  companion object {
    val GATES = listOf(
      0 to "Off", 1 to "Automatic", -50 to "Very Low (-50 dB)", -42 to "Low (-42 dB)", -35 to "Medium (-35 dB)",
      -28 to "High (-28 dB)", -20 to "Very High (-20 dB)", -14 to "Maximum (-14 dB)",
    )
    val CLEAN = listOf("Off", "Low", "Medium", "High", "Maximum", "Custom")
    const val CUSTOM = 5
    val VOICE_VOLUMES = listOf(50, 100, 150, 200, 300, 400)
    val HEIGHTS = listOf(0, 480, 720, 1080, 1440)
    val MEGABITS = listOf(0, 3, 5, 8, 12, 16, 24, 35, 50)

    /** Automatic's bits a second. */
    fun automatic(c: VideoCompression, s: VideoSize, fps: Int): Int =
      (s.width.toDouble() * s.height * fps * c.bits).toInt().coerceIn(1_500_000, 60_000_000)
  }
}

/**
 * The microphone's finer settings, in the order the core takes them (native/core/denoise.h, record.h
 * nc_rec_gate_shape). presets: by the noise reduction's strength, the same as nc_denoise_preset's; unit: a
 * number's worth to the core.
 */
enum class VoiceTune(
  val title: String, val sub: String, val ofNoise: Boolean, val values: List<Int>, val presets: List<Int>, val unit: Float,
  val shown: (Int) -> String,
) {
  REDUCE(
    "Reduction Amount", "How far the steady noise goes down. 6 to 12 dB sounds the most natural.", true,
    listOf(0, 3, 6, 9, 12, 15, 18, 22, 26, 30, 40), listOf(0, 6, 12, 18, 26), 1f, { if (it == 0) "Off" else "$it dB" },
  ),
  OVER(
    "Sensitivity", "How readily something is taken for noise. More removes more of it, and more of a quiet voice.", true,
    listOf(20, 30, 40, 50, 60, 80, 100, 130, 160, 200, 300), listOf(50, 50, 50, 60, 80), 0.01f, { "$it%" },
  ),
  BANDS(
    "Frequency Smoothing", "More takes away watery and glassy sounds. Less follows the voice more closely.", true,
    listOf(0, 1, 2, 3, 4, 6, 8, 12), listOf(2, 2, 2, 2, 3), 1f, { if (it == 0) "Off" else "$it bands" },
  ),
  RELEASE(
    "Release", "How gently the noise comes down again after each sound. More is smoother.", true,
    listOf(0, 20, 40, 60, 100, 150, 250, 400), listOf(40, 40, 40, 40, 40), 1f, { "$it ms" },
  ),
  DEESS(
    "De-Esser", "Softens sharp s, sh and ch sounds.", false, listOf(0, 3, 6, 9, 12), listOf(0, 0, 0, 0, 0), 1f,
    { mapOf(0 to "Off", 3 to "Light (3 dB)", 6 to "Medium (6 dB)", 9 to "Strong (9 dB)")[it] ?: "Maximum ($it dB)" },
  ),
  HOLD(
    "Gate Hold", "How long the gate stays open after you stop. More if the ends of words are cut off.", false,
    listOf(100, 200, 300, 400, 600, 800, 1200, 2000), listOf(400, 400, 400, 400, 400), 1f, { "$it ms" },
  ),
  FADE(
    "Gate Fade", "How slowly the gate shuts.", false, listOf(20, 50, 100, 200, 400, 800), listOf(100, 100, 100, 100, 100), 1f, { "$it ms" },
  ),
  DOWN(
    "Gate Depth", "How quiet it is while the gate is shut. A few dB is gentler than silence.", false,
    listOf(6, 8, 12, 20, 30, 0), listOf(0, 0, 0, 0, 0), 1f, { if (it == 0) "Silent" else "-$it dB" },
  ),
}
