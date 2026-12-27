// Part of Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.requestahack.questpad.cheats.MenuPage
import com.requestahack.questpad.cheats.MenuRow
import com.requestahack.questpad.cheats.RetroMenu
import com.requestahack.questpad.overlay.ControlPainter
import com.requestahack.questpad.overlay.Steer
import com.requestahack.questpad.overlay.SteerLevel
import com.requestahack.questpad.overlay.SteerOptions
import com.requestahack.questpad.overlay.SteerTune
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** The menu's Controller Sensitivity: the D-pad's and the analog's, each with a place to try it. */
class SteerMenu(private val options: SteerOptions, private val pad: OnScreenController) {
  fun root(menu: RetroMenu) = MenuPage("Controller Sensitivity") {
    fun tighten(v: Int) {
      options.tightness = v
      pad.retune()
      menu.refresh()
    }
    listOf(MenuRow("Control Tightness", "How closely Link follows your thumb. Tighter: he turns and stops at once. Looser: he keeps going a little.",
      "${options.tightness}%", step = { tighten(options.tightness + it * 10) }) {
      menu.choose("Control Tightness", (0..10).map { "${it * 10}%" + when (it) { 0 -> "  Loosest"; Steer.TIGHTNESS / 10 -> "  Usual"; 10 -> "  Tightest"; else -> "" } }, options.tightness / 10) { tighten(it * 10) }
    }) + listOf(false, true).map { stick ->
      MenuRow(if (stick) "Analog" else "D-Pad", "Tap to set it and to try it out.", options.level(stick)?.title ?: "Custom") {
        menu.open(page(menu, stick))
      }
    } + MenuRow("In use now: ${if (pad.usesAnalog) "Analog" else "D-Pad"}", "The round button in the top row changes over.")
  }

  private fun page(menu: RetroMenu, stick: Boolean): MenuPage = MenuPage(if (stick) "Analog Sensitivity" else "D-Pad Sensitivity") {
    val t = options.tune(stick)
    fun set(n: SteerTune) {
      options.set(stick, n)
      pad.retune()
      menu.refresh()
    }
    fun row(title: String, sub: String, values: List<Int>, now: Int, unit: String, to: (Int) -> SteerTune): MenuRow {
      val at = values.indices.minByOrNull { kotlin.math.abs(values[it] - now) } ?: 0
      return MenuRow(title, sub, "$now$unit", step = { set(to(values[(at + it).coerceIn(values.indices)])) }) {
        menu.choose(title, values.map { "$it$unit" }, at) { set(to(values[it])) }
      }
    }
    val levels = SteerLevel.entries
    val level = options.level(stick)
    fun pick(i: Int) = levels[i.coerceIn(levels.indices)].let { set(if (stick) it.stick else it.pad) }
    listOfNotNull(
      MenuRow("Try It", "Shows which way your thumb counts as, without moving Link.") { menu.open(TryPage(stick)) },
      MenuRow("Sensitivity", "Low needs clearer thumb moves. High reacts to the smallest.", level?.title ?: "Custom",
        step = { pick((level?.ordinal ?: 1) + it) }) { menu.choose("Sensitivity", levels.map { it.title }, level?.ordinal ?: 1, ::pick) },
      row("Start Distance", "How far from the middle Link starts to move. More: small touches do nothing.", (10..70 step 4).toList(), t.start, "%") { t.copy(start = it) },
      row("Hold Direction", "How far past a corner your thumb may drift before Link turns. More: fewer turns you didn't mean.", (0..36 step 4).toList(), t.keep, "°") { t.copy(keep = it) },
      row("Turn Delay", "How long a new direction must be held before Link turns.", (0..150 step 10).toList(), t.delay, " ms") { t.copy(delay = it) },
      if (stick) row("Thumb Travel", "How far your thumb moves for a full push. More: turning around takes a bigger move.", (40..100 step 5).toList(), t.travel, "%") { t.copy(travel = it) } else null,
      if (pad.fourWays) MenuRow("Diagonals", "This quest has none. D-Pad Directions in the menu can change that.", "OFF")
      else row("Diagonal Size", "How wide the diagonals are. Less: easier to walk straight.", (10..60 step 5).toList(), t.diagonal, "°") { t.copy(diagonal = it) },
      if (options.tightness > 0) MenuRow("Control Tightness is ${options.tightness}%", "It makes the hold, the delay and the travel here shorter in play.") else null,
    )
  }

  private inner class TryPage(private val stick: Boolean) : MenuPage({ if (stick) "Try the Analog" else "Try the D-Pad" }) {
    override fun view(menu: RetroMenu): View = TryView(menu.activity, stick)
  }

  /** The control as large as on the pad, what counts as the middle, and the way it goes. */
  @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
  private inner class TryView(context: Context, private val stick: Boolean) : View(context) {
    private val steer = Steer(options.used(stick))
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val d = resources.displayMetrics.density
    private var fx = 0f
    private var fy = 0f
    private var px = 0f
    private var py = 0f
    private var down = false
    private var turns = 0
    private val again = Runnable { feed() }

    private fun r() = min(pad.steerRadius(), min(width * 0.42f, height * 0.3f))
    private fun mx() = width / 2f
    private fun my() = height * 0.56f

    private fun feed() {
      val was = steer.bits
      val r = r()
      steer.step((px - fx) / r, (py - fy) / r, pad.fourWays, SystemClock.uptimeMillis())
      if (steer.bits != was && steer.bits != 0) turns++
      if (steer.waiting) postDelayed(again, 8)
      invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
      removeCallbacks(again)
      when (e.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          down = true
          turns = 0
          fx = mx()
          fy = my()
          if (stick && hypot(e.x - fx, e.y - fy) <= OnScreenController.STICK_MIDDLE * r()) { // as the pad's (landStick)
            fx = e.x
            fy = e.y
          }
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          down = false
          steer.reset()
          invalidate()
          return true
        }
      }
      px = e.x
      py = e.y
      if (stick) {
        val push = steer.tune.travel / 100f * r()
        val m = hypot(px - fx, py - fy)
        if (m > push) {
          fx = px - (px - fx) / m * push
          fy = py - (py - fy) / m * push
        }
      }
      feed()
      return true
    }

    override fun onDetachedFromWindow() {
      removeCallbacks(again)
      super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
      val r = r()
      val x = if (down && stick) fx else mx()
      val y = if (down && stick) fy else my()
      val t = steer.tune
      p.style = Paint.Style.FILL
      p.color = 0x30FFFFFF
      c.drawCircle(x, y, r, p)
      // the directions, the held one lit
      val four = pad.fourWays
      box.set(x - r, y - r, x + r, y + r)
      p.color = 0xB08BC34A.toInt()
      for (s in 0 until 8) {
        if (four && s % 2 == 1) continue
        val half = if (four) 45f else if (s % 2 == 1) t.diagonal / 2f else 45f - t.diagonal / 2f
        if (steer.bits == WAYS[s].first) c.drawArc(box, s * 45f - half, half * 2, true, p)
      }
      p.style = Paint.Style.STROKE
      p.strokeWidth = d
      p.color = 0x90FFFFFF.toInt()
      for (s in 0 until 4) {
        val edges = if (four) listOf(45f) else listOf(45f - t.diagonal / 2f, 45f + t.diagonal / 2f)
        for (e in edges) {
          val a = Math.toRadians((s * 90f + e).toDouble())
          c.drawLine(x, y, x + r * cos(a).toFloat(), y + r * sin(a).toFloat(), p)
        }
      }
      c.drawCircle(x, y, r, p)
      p.style = Paint.Style.FILL
      p.color = 0xFF303030.toInt()
      c.drawCircle(x, y, r * t.start / 100f, p)
      if (down) {
        p.color = Color.WHITE
        c.drawCircle(px, py, 9 * d, p)
      }
      p.textAlign = Paint.Align.CENTER
      p.color = Color.WHITE
      p.textSize = 26 * d
      c.drawText(WAYS.firstOrNull { it.first == steer.bits }?.second ?: if (down) "Middle" else "Hold and move your thumb", width / 2f, height * 0.12f, p)
      p.textSize = 14 * d
      p.color = 0xFFB0B0B0.toInt()
      c.drawText("Changes of direction in this touch: $turns", width / 2f, height * 0.12f + 26 * d, p)
      c.drawText("The dark middle does nothing.", width / 2f, height * 0.12f + 46 * d, p)
    }
  }

  private companion object {
    val WAYS = listOf(
      ControlPainter.DPAD_RIGHT to "Right", (ControlPainter.DPAD_RIGHT or ControlPainter.DPAD_DOWN) to "Down and right",
      ControlPainter.DPAD_DOWN to "Down", (ControlPainter.DPAD_DOWN or ControlPainter.DPAD_LEFT) to "Down and left",
      ControlPainter.DPAD_LEFT to "Left", (ControlPainter.DPAD_LEFT or ControlPainter.DPAD_UP) to "Up and left",
      ControlPainter.DPAD_UP to "Up", (ControlPainter.DPAD_UP or ControlPainter.DPAD_RIGHT) to "Up and right",
    )
  }
}
