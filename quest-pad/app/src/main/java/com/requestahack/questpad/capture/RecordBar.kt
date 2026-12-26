package com.requestahack.questpad.capture

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** While recording: the time, the microphone and stop. It lies over the game and is never in the picture. */
class RecordBar(context: Context, private val onMic: () -> Unit, private val onStop: () -> Unit) : View(context) {
  private val d = resources.displayMetrics.density
  private val p = Paint(Paint.ANTI_ALIAS_FLAG)
  private val r = RectF()
  var time = 0L
    set(v) {
      if (field / 1000 != v / 1000) contentDescription = "Recording ${text(v)}"
      if (field / 1000 != v / 1000) invalidate()
      field = v
    }
  var mic = false
    set(v) {
      field = v
      invalidate()
    }
  var live = false

  private fun text(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

  override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((176 * d).toInt(), (40 * d).toInt())

  override fun onDraw(c: Canvas) {
    val h = height.toFloat()
    p.style = Paint.Style.FILL
    p.color = Color.argb(190, 20, 20, 24)
    r.set(0f, 0f, width.toFloat(), h)
    c.drawRoundRect(r, h / 2, h / 2, p)
    p.color = 0xFFE5392F.toInt()
    c.drawCircle(18 * d, h / 2, 5 * d, p)
    p.color = Color.WHITE
    p.textSize = 15 * d
    c.drawText(if (live) "LIVE ${text(time)}" else text(time), 30 * d, h / 2 + 5.4f * d, p)
    // the microphone, struck out when it is off
    val x = width - 66 * d
    p.color = if (mic) 0xFF8BD450.toInt() else 0xFF9A9A9A.toInt()
    r.set(x - 4 * d, h / 2 - 11 * d, x + 4 * d, h / 2 + 3 * d)
    c.drawRoundRect(r, 4 * d, 4 * d, p)
    p.style = Paint.Style.STROKE
    p.strokeWidth = 2 * d
    r.set(x - 8 * d, h / 2 - 8 * d, x + 8 * d, h / 2 + 7 * d)
    c.drawArc(r, 10f, 160f, false, p)
    c.drawLine(x, h / 2 + 7 * d, x, h / 2 + 11 * d, p)
    if (!mic) c.drawLine(x - 9 * d, h / 2 - 10 * d, x + 9 * d, h / 2 + 10 * d, p)
    p.style = Paint.Style.FILL
    p.color = Color.WHITE
    val s = width - 24 * d
    r.set(s - 7 * d, h / 2 - 7 * d, s + 7 * d, h / 2 + 7 * d)
    c.drawRoundRect(r, 2 * d, 2 * d, p)
  }

  override fun onTouchEvent(e: MotionEvent): Boolean {
    if (e.actionMasked == MotionEvent.ACTION_UP) {
      if (e.x > width - 45 * d) onStop() else if (e.x > width - 90 * d) onMic()
    }
    return true
  }
}
