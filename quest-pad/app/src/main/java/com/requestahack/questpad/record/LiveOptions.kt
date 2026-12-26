// From hakuX Cheats, changed for Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.record

import android.content.Context

/**
 * Where a stream goes. server: its address, null: the player's own; most: the kbit/s it takes;
 * keyAt: where its page shows the channel's key.
 */
enum class LiveService(val title: String, val server: String?, val most: Int, val keyAt: String) {
  TWITCH("Twitch", "rtmps://live.twitch.tv:443/app", 6000, "On twitch.tv: Creator Dashboard, Settings, Stream."),
  KICK(
    "Kick", "rtmps://fa723fc1b171.global-contribute.live-video.net:443/app", 8000,
    "On kick.com: Creator Dashboard, Channel, Stream URL and Key.",
  ),
  CUSTOM("Custom", null, 20000, "The server's, for any that takes RTMP or RTMPS."),
}

/** What the player chose for live streams. The keys stay in the app's own storage on the phone. */
class LiveOptions(context: Context) {
  private val prefs = context.getSharedPreferences("live", Context.MODE_PRIVATE)

  var service: LiveService
    get() = LiveService.entries.firstOrNull { it.name == prefs.getString("service", null) } ?: LiveService.TWITCH
    set(v) = prefs.edit().putString("service", v.name).apply()

  /** The service's address, or the one typed in its place; empty: none. */
  var server: String
    get() = prefs.getString("server_${service.name}", null) ?: service.server ?: ""
    set(v) {
      val t = v.trim()
      prefs.edit().putString("server_${service.name}", t.takeIf { it.isNotEmpty() && it != service.server }).apply()
    }

  var key: String
    get() = prefs.getString("key_${service.name}", null) ?: ""
    set(v) = prefs.edit().putString("key_${service.name}", v.filterNot { it.isWhitespace() }.ifEmpty { null }).apply()

  /** Twitch takes the stream, and shows it to nobody. */
  var test: Boolean
    get() = service == LiveService.TWITCH && prefs.getBoolean("test", false)
    set(v) = prefs.edit().putBoolean("test", v).apply()

  var height: Int
    get() = prefs.getInt("height", 720)
    set(v) = prefs.edit().putInt("height", v).apply()

  var fps: Int
    get() = if (prefs.getInt("fps", 60) == 30) 30 else 60
    set(v) = prefs.edit().putInt("fps", v).apply()

  /** In kbit/s; 0: by the size and the frame rate. */
  var kilobits: Int
    get() = prefs.getInt("kilobits", 0)
    set(v) = prefs.edit().putInt("kilobits", v).apply()

  var sound: Boolean
    get() = prefs.getBoolean("sound", true)
    set(v) = prefs.edit().putBoolean("sound", v).apply()

  /** The stream as a video on the phone too. */
  var save: Boolean
    get() = prefs.getBoolean("save", false)
    set(v) = prefs.edit().putBoolean("save", v).apply()

  /** What is sent, the picture's: never more than the service takes. */
  val picture: Int get() = minOf(if (kilobits > 0) kilobits else automatic(height, fps), service.most)

  /** The key as it is sent. */
  val sentKey: String get() = key + if (test) "?bandwidthtest=true" else ""

  companion object {
    val HEIGHTS = listOf(480, 720, 1080)
    val KILOBITS = listOf(0, 1500, 2500, 3500, 4500, 6000, 8000)
    /** The sound's, in kbit/s. */
    const val SOUND = 160

    fun automatic(height: Int, fps: Int): Int = when {
      height <= 480 -> if (fps > 30) 2500 else 1500
      height <= 720 -> if (fps > 30) 4500 else 3000
      else -> if (fps > 30) 8000 else 4500
    }
  }
}
