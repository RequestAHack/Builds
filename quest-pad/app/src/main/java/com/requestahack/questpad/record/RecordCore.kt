package com.requestahack.questpad.record

import android.view.Surface
import java.nio.ByteBuffer

/**
 * What a recording is made of: its clock, which stands still while the game
 * does, and its sound are native (cpp/record_jni.c, over hakuX's record.c and
 * denoise.c as they are); its picture is GamePicture's. Times are
 * System.nanoTime's.
 */
internal object RecordCore {
  init {
    System.loadLibrary("questrecord")
  }

  private var paused = false

  /**
   * The game's picture into surface from now on, at most fps a second. live: a stream: the clock goes on while the
   * game is paused, and its last frame is drawn again and again.
   */
  @Synchronized
  fun begin(surface: Surface, size: VideoSize, fps: Int, live: Boolean): Boolean {
    beginSound(paused, live)
    GamePicture.begin(surface, size, fps, live, paused)
    return true
  }

  /** The game stopped or went on at that time, which may be a moment ago. */
  @Synchronized
  fun gamePaused(on: Boolean, at: Long) {
    if (on == paused) return
    paused = on
    pause(on, at)
    GamePicture.still = on
  }

  /** No more frames; false: the surface is let go of later. */
  fun endPicture(): Boolean = GamePicture.end()

  @JvmStatic private external fun beginSound(paused: Boolean, live: Boolean)
  @JvmStatic private external fun pause(on: Boolean, at: Long)
  @JvmStatic external fun endSound()

  /** The game's: 16-bit stereo at that rate, made at that time. */
  @JvmStatic external fun gameSound(pcm: ByteArray, rate: Int, at: Long)

  /** A time of System.nanoTime's as the recording's, in ns. */
  @JvmStatic external fun time(mono: Long): Long

  /** What of the microphone's goes in: everything (0), only speech (1), or what is as loud as so many dB (under 0); aloud: it hears the game from the loudspeaker. */
  @JvmStatic external fun voiceWhen(gate: Int, aloud: Boolean)

  /** {the room's level, the voice's} in dB lately, null: nothing heard yet. */
  @JvmStatic external fun voiceLevels(): FloatArray?

  /** The microphone's: n frames, 48 kHz mono, the first heard at that time, so loud; tune: RecordOptions.voiceTune's. */
  @JvmStatic external fun voice(pcm: ShortArray, n: Int, percent: Int, at: Long, tune: FloatArray)

  /** Before a microphone's first. */
  @JvmStatic external fun voiceNew()

  /**
   * The video's sound as far as it is at mono, 48 kHz stereo into a direct buffer: how many frames, up to max.
   * game: the game's in it; last: right up to mono, nothing more is waited for.
   */
  @JvmStatic external fun sound(buffer: ByteBuffer, max: Int, game: Boolean, last: Boolean, mono: Long): Int

  /** {frames drawn, frames left out, 1: the picture failed}. */
  fun stats() = GamePicture.stats()

  /** Why the picture failed, null: it hasn't. */
  fun why(): String? = GamePicture.why

  /** {the game's picture's width, its height, the shape it is shown in}, null before the first. */
  fun shape(): FloatArray? = GamePicture.shape()
}
