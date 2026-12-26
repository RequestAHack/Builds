package com.requestahack.questpad.capture

import android.content.Context
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build

/** A way to compress the picture that this phone can do: its format, and a profile of it (0: the encoder's choice). */
class VideoFormat(val mime: String, val profile: Int, val level: Int, val format: String, val profileName: String)

/** What the player chose for recordings, and what the phone offers. */
class CaptureSettings(context: Context) {
  private val prefs = context.getSharedPreferences("capture", Context.MODE_PRIVATE)

  val formats: List<VideoFormat> by lazy(::offered)
  val formatNames get() = formats.map { it.format }.distinct()

  var format: String
    get() = prefs.getString("format", null)?.takeIf { it in formatNames } ?: formatNames.first()
    set(v) = prefs.edit().putString("format", v).remove("profile").apply()
  val profiles get() = formats.filter { it.format == format }
  var profile: VideoFormat
    get() = profiles.firstOrNull { it.profileName == prefs.getString("profile", null) } ?: profiles.last()
    set(v) = prefs.edit().putString("profile", v.profileName).apply()

  var height: Int
    get() = prefs.getInt("height", 720).let { h -> heights.lastOrNull { it <= h } ?: heights.first() }
    set(v) = prefs.edit().putInt("height", v).apply()
  var wide: Boolean
    get() = prefs.getBoolean("wide", false)
    set(v) = prefs.edit().putBoolean("wide", v).apply()
  val width get() = widthOf(height)
  private fun widthOf(h: Int) = if (wide) (h * 16 / 9 + 7) / 8 * 8 else h * 4 / 3

  var fps: Int
    get() = prefs.getInt("fps", 60)
    set(v) = prefs.edit().putInt("fps", v).apply()
  var quality: Int
    get() = prefs.getInt("quality", 1).coerceIn(QUALITIES.indices)
    set(v) = prefs.edit().putInt("quality", v).apply()
  var gameSound: Boolean
    get() = prefs.getBoolean("sound", true)
    set(v) = prefs.edit().putBoolean("sound", v).apply()
  var mic: Boolean
    get() = prefs.getBoolean("mic", false)
    set(v) = prefs.edit().putBoolean("mic", v).apply()

  /** Bits a second: this kind of picture is flat, but its edges are hard. */
  val bitrate: Int
    get() {
      val perPixel = floatArrayOf(0.06f, 0.11f, 0.2f, 0.35f)[quality]
      val better = if (profile.mime == MediaFormat.MIMETYPE_VIDEO_AVC) 1f else 0.65f
      return (width * height * fps * perPixel * better).toInt().coerceIn(600_000, 60_000_000)
    }

  /** The sizes the chosen format's encoder takes. */
  val heights: List<Int>
    get() {
      val can = encoder(profiles.first().mime)?.getCapabilitiesForType(profiles.first().mime)?.videoCapabilities
      return HEIGHTS.filter { h -> can == null || runCatching { can.isSizeSupported(widthOf(h), h) }.getOrDefault(false) }.ifEmpty { listOf(480) }
    }

  private fun encoder(mime: String) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
    .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }
    .maxByOrNull { if (Build.VERSION.SDK_INT >= 29 && it.isHardwareAccelerated) 1 else 0 }

  private fun offered(): List<VideoFormat> {
    val out = mutableListOf<VideoFormat>()
    fun add(mime: String, name: String, known: List<Pair<Int, String>>) {
      val has = encoder(mime)?.getCapabilitiesForType(mime)?.profileLevels ?: return
      val found = known.mapNotNull { (p, title) ->
        has.filter { it.profile == p }.maxByOrNull { it.level }?.let { VideoFormat(mime, p, it.level, name, title) }
      }
      out += found.ifEmpty { listOf(VideoFormat(mime, 0, 0, name, "Automatic")) }
    }
    add(MediaFormat.MIMETYPE_VIDEO_AVC, "H.264 (AVC)", listOf(
      CodecProfileLevel.AVCProfileBaseline to "Baseline", CodecProfileLevel.AVCProfileMain to "Main", CodecProfileLevel.AVCProfileHigh to "High"))
    add(MediaFormat.MIMETYPE_VIDEO_HEVC, "H.265 (HEVC)", listOf(CodecProfileLevel.HEVCProfileMain to "Main"))
    // an .mp4 may hold AV1 from Android 14 on
    if (Build.VERSION.SDK_INT >= 34) add(MediaFormat.MIMETYPE_VIDEO_AV1, "AV1", listOf(CodecProfileLevel.AV1ProfileMain8 to "Main"))
    return out
  }

  companion object {
    val HEIGHTS = listOf(480, 720, 1080, 1440)
    val QUALITIES = listOf("Small File", "Good", "High", "Highest")
  }
}
