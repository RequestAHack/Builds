// From hakuX Cheats (based on hakuX, https://github.com/rfandango/hakuX), changed for Quest Pad.
// GPL-3.0-or-later.
package com.requestahack.questpad.overlay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

/**
 * The retropad-fast-forward preset's controls: flat see-through shapes with a
 * white edge, filled lighter while held. Drawn here (none of RetroArch's
 * pictures are used).
 */
internal class FlatPainter {
  private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    strokeJoin = Paint.Join.ROUND
    strokeCap = Paint.Cap.ROUND
  }
  private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
  }
  private val path = Path()
  private val rect = RectF()

  fun draw(c: Canvas, s: ControlSpec, pressed: Boolean, kx: Float, ky: Float, dpad: Int) {
    val r = s.radius
    when (s.id.kind) {
      ControlKind.FACE -> {
        disc(c, s.cx, s.cy, r, pressed)
        word(c, s.id.label, s.cx, s.cy, r * 1.05f, FACES.getValue(s.id))
      }
      ControlKind.CLICK -> {
        disc(c, s.cx, s.cy, r, pressed)
        word(c, s.id.label, s.cx, s.cy, r * 0.8f, Color.WHITE)
      }
      ControlKind.TRIGGER -> plate(c, s, pressed, 1.05f, 0.8f, s.id.label, 0.72f)
      ControlKind.GEM -> plate(c, s, pressed, 1.05f, 0.72f, s.id.label, 0.72f)
      ControlKind.PILL -> plate(c, s, pressed, 1.6f, 0.85f, s.id.label, 0.72f)
      ControlKind.STICK -> stick(c, s, pressed, kx, ky)
      ControlKind.DPAD -> arrows(c, s, dpad)
      ControlKind.MENU -> {
        disc(c, s.cx, s.cy, r, pressed)
        line(r * 0.13f)
        for (i in -1..1) c.drawLine(s.cx - r * 0.42f, s.cy + i * r * 0.32f, s.cx + r * 0.42f, s.cy + i * r * 0.32f, p)
      }
      ControlKind.FAST -> fast(c, s, pressed)
      ControlKind.CHEATS -> {
        // a magnifying glass
        disc(c, s.cx, s.cy, r, false)
        line(r * 0.14f)
        c.drawCircle(s.cx - r * 0.12f, s.cy - r * 0.12f, r * 0.32f, p)
        c.drawLine(s.cx + r * 0.13f, s.cy + r * 0.13f, s.cx + r * 0.46f, s.cy + r * 0.46f, p)
      }
      ControlKind.MODE -> {
        // what a tap changes to: pressed (analog now) a small D-pad, else a stick
        disc(c, s.cx, s.cy, r, false)
        line(r * 0.12f)
        if (pressed) {
          val a = r * 0.17f
          val b = r * 0.5f
          path.reset()
          path.moveTo(s.cx - a, s.cy - b)
          for ((x, y) in listOf(a to -b, a to -a, b to -a, b to a, a to a, a to b, -a to b, -a to a, -b to a, -b to -a, -a to -a)) {
            path.lineTo(s.cx + x, s.cy + y)
          }
          path.close()
          c.drawPath(path, p)
        } else {
          c.drawCircle(s.cx, s.cy, r * 0.5f, p)
          p.style = Paint.Style.FILL
          c.drawCircle(s.cx, s.cy, r * 0.24f, p)
        }
      }
      ControlKind.RECORD -> {
        // a red dot; recording, a white square in red, that beats
        disc(c, s.cx, s.cy, r, false)
        if (pressed) beat(c, s, kx)
        p.style = Paint.Style.FILL
        p.color = RED
        c.drawCircle(s.cx, s.cy, if (pressed) r * (0.78f + 0.2f * kx) else r * 0.46f, p)
        if (pressed) {
          p.color = Color.WHITE
          rect.set(s.cx - r * 0.34f, s.cy - r * 0.34f, s.cx + r * 0.34f, s.cy + r * 0.34f)
          c.drawRoundRect(rect, r * 0.08f, r * 0.08f, p)
        }
      }
      ControlKind.MIC -> {
        // a microphone, green while it is on; off, struck through
        disc(c, s.cx, s.cy, r, false)
        if (pressed) {
          p.style = Paint.Style.FILL
          p.color = LIT
          c.drawCircle(s.cx, s.cy, r * 0.9f, p)
        }
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        rect.set(s.cx - r * 0.17f, s.cy - r * 0.56f, s.cx + r * 0.17f, s.cy + r * 0.12f)
        c.drawRoundRect(rect, r * 0.17f, r * 0.17f, p)
        line(r * 0.1f)
        rect.set(s.cx - r * 0.33f, s.cy - r * 0.36f, s.cx + r * 0.33f, s.cy + r * 0.3f)
        c.drawArc(rect, 0f, 180f, false, p)
        c.drawLine(s.cx, s.cy + r * 0.3f, s.cx, s.cy + r * 0.54f, p)
        c.drawLine(s.cx - r * 0.2f, s.cy + r * 0.54f, s.cx + r * 0.2f, s.cy + r * 0.54f, p)
        if (!pressed) c.drawLine(s.cx - r * 0.48f, s.cy - r * 0.48f, s.cx + r * 0.48f, s.cy + r * 0.48f, p)
      }
      ControlKind.LIVE -> {
        // the word; on the air, on red, that beats
        disc(c, s.cx, s.cy, r, false)
        if (pressed) {
          beat(c, s, kx)
          p.style = Paint.Style.FILL
          p.color = RED
          c.drawCircle(s.cx, s.cy, r * (0.8f + 0.18f * kx), p)
        }
        word(c, "LIVE", s.cx, s.cy, r * 0.6f, Color.WHITE)
      }
      ControlKind.HIDE -> {
        disc(c, s.cx, s.cy, r, false)
        // a chevron: down, the controls go; up, they come back
        val up = if (pressed) -1f else 1f
        line(r * 0.15f)
        path.reset()
        path.moveTo(s.cx - r * 0.42f, s.cy - r * 0.18f * up)
        path.lineTo(s.cx, s.cy + r * 0.24f * up)
        path.lineTo(s.cx + r * 0.42f, s.cy - r * 0.18f * up)
        c.drawPath(path, p)
      }
    }
  }

  /** A ring that grows out of the button and fades, by how far a beat is. */
  private fun beat(c: Canvas, s: ControlSpec, at: Float) {
    p.style = Paint.Style.STROKE
    p.strokeWidth = s.radius * 0.12f
    p.color = Color.argb((200 * (1 - at * 0.6f)).toInt(), Color.red(RED), Color.green(RED), Color.blue(RED))
    c.drawCircle(s.cx, s.cy, s.radius * (1.02f + 0.26f * at), p)
  }

  private fun fill(pressed: Boolean) {
    p.style = Paint.Style.FILL
    p.color = if (pressed) Color.argb(170, 255, 255, 255) else Color.argb(120, 20, 20, 24)
  }

  private fun line(width: Float) {
    p.style = Paint.Style.STROKE
    p.strokeWidth = width
    p.color = Color.WHITE
  }

  private fun disc(c: Canvas, x: Float, y: Float, r: Float, pressed: Boolean) {
    val edge = r * 0.07f
    fill(pressed)
    c.drawCircle(x, y, r - edge, p)
    line(edge)
    c.drawCircle(x, y, r - edge, p)
  }

  /** A word in the middle, with a dark edge that keeps it readable over a held button. */
  private fun word(c: Canvas, t: String, x: Float, y: Float, size: Float, color: Int) {
    text.textSize = size
    val base = y + size * 0.36f
    text.style = Paint.Style.STROKE
    text.strokeWidth = size * 0.12f
    text.color = Color.argb(190, 0, 0, 0)
    c.drawText(t, x, base, text)
    text.style = Paint.Style.FILL
    text.color = color
    c.drawText(t, x, base, text)
  }

  private fun plate(c: Canvas, s: ControlSpec, pressed: Boolean, w: Float, h: Float, t: String, size: Float) {
    val r = s.radius
    val edge = r * 0.07f
    rect.set(s.cx - r * w + edge, s.cy - r * h + edge, s.cx + r * w - edge, s.cy + r * h - edge)
    val round = r * 0.3f
    fill(pressed)
    c.drawRoundRect(rect, round, round, p)
    line(edge)
    c.drawRoundRect(rect, round, round, p)
    word(c, t, s.cx, s.cy, r * size, Color.WHITE)
  }

  private fun stick(c: Canvas, s: ControlSpec, held: Boolean, kx: Float, ky: Float) {
    val r = s.radius
    p.style = Paint.Style.FILL
    p.color = Color.argb(70, 20, 20, 24)
    c.drawCircle(s.cx, s.cy, r * 0.97f, p)
    line(r * 0.035f)
    c.drawCircle(s.cx, s.cy, r * 0.97f, p)
    val cap = r * 0.5f
    val x = s.cx + kx * (r - cap * 0.8f)
    val y = s.cy + ky * (r - cap * 0.8f)
    fill(held)
    c.drawCircle(x, y, cap, p)
    line(r * 0.045f)
    c.drawCircle(x, y, cap, p)
    c.drawCircle(x, y, cap * 0.66f, p)
  }

  /** Four arrows pointing out, as four buttons round an empty middle. */
  private fun arrows(c: Canvas, s: ControlSpec, bits: Int) {
    val r = s.radius
    val half = r * 0.27f // an arm's half width
    val near = r * 0.14f // its point's distance from the middle
    for ((i, bit) in ARMS.withIndex()) {
      c.save()
      c.rotate(90f * i, s.cx, s.cy)
      path.reset()
      path.moveTo(s.cx, s.cy - near)
      path.lineTo(s.cx + half, s.cy - near - half)
      path.lineTo(s.cx + half, s.cy - r * 0.95f)
      path.lineTo(s.cx - half, s.cy - r * 0.95f)
      path.lineTo(s.cx - half, s.cy - near - half)
      path.close()
      fill(bits and bit != 0)
      c.drawPath(path, p)
      line(r * 0.045f)
      c.drawPath(path, p)
      path.reset()
      path.moveTo(s.cx, s.cy - r * 0.8f)
      path.lineTo(s.cx + half * 0.5f, s.cy - r * 0.62f)
      path.lineTo(s.cx - half * 0.5f, s.cy - r * 0.62f)
      path.close()
      p.style = Paint.Style.FILL
      p.color = Color.WHITE
      c.drawPath(path, p)
      c.restore()
    }
  }

  /** Two triangles; green while the game runs fast. */
  private fun fast(c: Canvas, s: ControlSpec, on: Boolean) {
    val r = s.radius
    disc(c, s.cx, s.cy, r, false)
    if (on) {
      p.style = Paint.Style.FILL
      p.color = LIT
      c.drawCircle(s.cx, s.cy, r * 0.9f, p)
    }
    p.style = Paint.Style.FILL
    p.color = Color.WHITE
    val h = r * 0.42f
    for (x in floatArrayOf(s.cx - r * 0.5f, s.cx + r * 0.05f)) {
      path.reset()
      path.moveTo(x, s.cy - h)
      path.lineTo(x + r * 0.55f, s.cy)
      path.lineTo(x, s.cy + h)
      path.close()
      c.drawPath(path, p)
    }
  }

  private companion object {
    val LIT = 0xFF5FA82E.toInt()
    val RED = 0xFFE5352B.toInt()
    val FACES = mapOf(
      ControlId.A to 0xFF7BD35F.toInt(),
      ControlId.B to 0xFFFF6B5E.toInt(),
      ControlId.X to 0xFF6FB4FF.toInt(),
      ControlId.Y to 0xFFFFD84A.toInt(),
    )
    val ARMS = intArrayOf(
      ControlPainter.DPAD_UP, ControlPainter.DPAD_RIGHT, ControlPainter.DPAD_DOWN, ControlPainter.DPAD_LEFT,
    )
  }
}
