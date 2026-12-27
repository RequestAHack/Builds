// Part of Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.overlay

import android.content.Context
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** How readily a thumb turns into a direction. */
data class SteerTune(
  /** How far from the middle a direction begins, in percent of the control's radius. */
  val start: Int,
  /** How many degrees past the border to the next direction the held one is kept. */
  val keep: Int,
  /** How wide a diagonal is, in degrees, where the quest has them. */
  val diagonal: Int,
  /** How long, in milliseconds, a new direction must be held before Link turns. */
  val delay: Int,
  /** The analog's only: how far the thumb travels for a full push, in percent of the radius. Turning back takes as much. */
  val travel: Int,
  /** Once going: how far back towards the middle he still goes on, in percent of the start distance. */
  val stay: Int = 75,
) {
  /**
   * How closely Link follows the thumb: 0 as set, 100 without any give. He then turns the moment the
   * thumb does, stops as it comes back, and the analog turns around on a much shorter way. How far a
   * push has to go to count at all is the sensitivity's, and stays.
   */
  fun tight(percent: Int): SteerTune {
    val k = percent.coerceIn(0, 100) / 100f
    fun to(from: Int, end: Int) = (from + (end - from) * k).roundToInt()
    return copy(
      keep = to(keep, minOf(keep, 5)), // some is left, or he would tremble on a corner
      delay = to(delay, 0),
      travel = to(travel, minOf(travel, start + 6)),
      stay = to(stay, maxOf(stay, 95)),
    )
  }
}

/** The levels to pick from, HIGH as it was before they came. */
enum class SteerLevel(val title: String, val pad: SteerTune, val stick: SteerTune) {
  LOW("Low", SteerTune(32, 22, 26, 50, 0), SteerTune(45, 22, 26, 50, 90)),
  MEDIUM("Medium", SteerTune(26, 16, 34, 20, 0), SteerTune(32, 16, 34, 20, 75)),
  HIGH("High", SteerTune(22, 10, 45, 0, 0), SteerTune(20, 10, 45, 0, 50)),
}

/** Turns where the thumb is into the arrows held (ControlPainter's DPAD_ bits). */
class Steer(var tune: SteerTune) {
  var bits = 0
    private set
  private var want = 0
  private var since = 0L
  private var sector = -1

  /** A new direction waits for its time: ask again even if the thumb rests. */
  val waiting: Boolean get() = bits != 0 && want != bits

  fun reset() {
    bits = 0
    want = 0
    sector = -1
  }

  /** x, y: from the middle, in radii; down is positive. */
  fun step(x: Float, y: Float, fourWays: Boolean, now: Long): Int {
    // once going, it goes on till the thumb is well back in the middle: at the edge of it nothing stutters
    if (hypot(x, y) * 100 < tune.start * (if (bits != 0) tune.stay / 100f else 1f)) {
      reset()
      return 0
    }
    val s = nearest(((atan2(y, x) * 180 / PI).toFloat() + 360f) % 360f, fourWays)
    val b = BITS[s]
    if (bits == 0 || b == bits || tune.delay == 0) {
      sector = s
      bits = b
      want = b
      return b
    }
    if (b != want) {
      want = b
      since = now
    }
    if (now - since >= tune.delay) {
      sector = s
      bits = b
    }
    return bits
  }

  /** The direction at that angle, in eighths of a turn from the right on; the held one keeps a little of its neighbours'. */
  private fun nearest(deg: Float, fourWays: Boolean): Int {
    fun half(s: Int) = if (fourWays) 45f else if (s % 2 == 1) tune.diagonal / 2f else 45f - tune.diagonal / 2f
    val held = sector
    if (held >= 0 && !(fourWays && held % 2 == 1)) {
      val off = abs((deg - held * 45f + 540f) % 360f - 180f)
      // among eight they are narrow: not so much that a neighbour can't be reached
      if (off <= half(held) + minOf(tune.keep.toFloat(), if (fourWays) 40f else tune.diagonal * 0.4f)) return held
    }
    if (fourWays) return ((deg + 45f) / 90f).toInt() % 4 * 2
    val quarter = (deg / 90f).toInt() % 4
    val into = deg - quarter * 90f
    return when {
      abs(into - 45f) <= half(1) -> quarter * 2 + 1
      into < 45f -> quarter * 2
      else -> (quarter * 2 + 2) % 8
    }
  }

  companion object {
    const val TIGHTNESS = 80
    private const val R = ControlPainter.DPAD_RIGHT
    private const val D = ControlPainter.DPAD_DOWN
    private const val L = ControlPainter.DPAD_LEFT
    private const val U = ControlPainter.DPAD_UP
    private val BITS = intArrayOf(R, R or D, D, D or L, L, L or U, U, U or R)
  }
}

/** What the player set, kept on the phone for all quests. */
class SteerOptions(context: Context) {
  private val prefs = context.getSharedPreferences("steer", Context.MODE_PRIVATE)

  fun tune(stick: Boolean): SteerTune {
    val n = if (stick) "stick" else "pad"
    val d = SteerLevel.MEDIUM.let { if (stick) it.stick else it.pad }
    return SteerTune(
      prefs.getInt("${n}_start", d.start), prefs.getInt("${n}_keep", d.keep), prefs.getInt("${n}_diagonal", d.diagonal),
      prefs.getInt("${n}_delay", d.delay), prefs.getInt("${n}_travel", d.travel),
    )
  }

  fun set(stick: Boolean, t: SteerTune) {
    val n = if (stick) "stick" else "pad"
    prefs.edit().putInt("${n}_start", t.start).putInt("${n}_keep", t.keep).putInt("${n}_diagonal", t.diagonal)
      .putInt("${n}_delay", t.delay).putInt("${n}_travel", t.travel).apply()
  }

  /** In percent, for both controls. */
  var tightness: Int
    get() = prefs.getInt("tightness", Steer.TIGHTNESS)
    set(v) = prefs.edit().putInt("tightness", v.coerceIn(0, 100)).apply()

  /** As the pad is to steer by: what is set, and as tight as is set. */
  fun used(stick: Boolean): SteerTune = tune(stick).tight(tightness)

  /** null: set by hand. */
  fun level(stick: Boolean): SteerLevel? = SteerLevel.entries.firstOrNull { (if (stick) it.stick else it.pad) == tune(stick) }
}
