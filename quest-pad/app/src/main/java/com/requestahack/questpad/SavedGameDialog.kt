// Part of Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Goes on with a saved game at a tap. A new one can't be begun by mistake: SELECT three times
 * brings out an arrow beside the saved game, and that, pressed, begins it.
 */
object SavedGameDialog {
  private const val PRESSES = 3
  /** Longer than this between two presses, and they count from the start again. */
  private const val APART_MS = 3000L

  @JvmStatic
  fun show(activity: Activity, title: String, goOn: String, onGoOn: Runnable, onNew: Runnable): AlertDialog {
    val d = activity.resources.displayMetrics.density
    fun px(dp: Int) = (dp * d).toInt()
    fun box(line: Int, fill: Int) = GradientDrawable().apply {
      cornerRadius = 8 * d
      setStroke(px(2), line)
      setColor(fill)
    }
    fun text(s: String, sp: Float) = TextView(activity).apply {
      text = s
      textSize = sp
      setTextColor(Color.WHITE)
      gravity = Gravity.CENTER_VERTICAL
    }

    lateinit var dialog: AlertDialog
    var pressed = 0
    var last = 0L

    val hint = text("", 14f).apply { setTextColor(0xFFBDBDBD.toInt()) }
    val saved = text(goOn, 18f).apply {
      setPadding(px(14), px(12), px(14), px(12))
      minHeight = px(56)
      background = box(0xFF8BC34A.toInt(), 0x00000000)
      isFocusable = true
      setOnClickListener { dialog.dismiss(); onGoOn.run() }
    }
    val arrow = text("New game  ▶", 18f).apply {
      setPadding(px(14), px(12), px(14), px(12))
      minHeight = px(56)
      background = box(0xFFFFB300.toInt(), 0x33FFB300)
      contentDescription = "Right: new game"
      visibility = View.GONE
      setOnClickListener { dialog.dismiss(); onNew.run() }
    }
    fun say() {
      hint.text = when {
        arrow.visibility == View.VISIBLE -> "Press right (▶) to start a new game."
        pressed == 0 -> "For a new game, press SELECT $PRESSES times."
        else -> "SELECT ${PRESSES - pressed} more ${if (PRESSES - pressed == 1) "time" else "times"} for a new game."
      }
    }
    fun select() {
      if (arrow.visibility == View.VISIBLE) return
      val now = SystemClock.uptimeMillis()
      pressed = if (now - last > APART_MS) 1 else pressed + 1
      last = now
      if (pressed >= PRESSES) arrow.visibility = View.VISIBLE
      say()
    }
    val select = text("SELECT", 15f).apply {
      gravity = Gravity.CENTER
      setPadding(px(18), px(8), px(18), px(8))
      minHeight = px(48)
      background = box(0xFFBDBDBD.toInt(), 0x66000000)
      isFocusable = true
      setOnClickListener { select() }
    }
    say()

    val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
    val view = LinearLayout(activity).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(px(24), px(16), px(24), px(20))
      addView(LinearLayout(activity).apply {
        isBaselineAligned = false
        addView(saved, LinearLayout.LayoutParams(0, wrap, 1f))
        addView(arrow, LinearLayout.LayoutParams(wrap, LinearLayout.LayoutParams.MATCH_PARENT).apply { marginStart = px(10) })
      })
      addView(LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(select)
        addView(hint, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = px(14) })
      }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, wrap).apply { topMargin = px(28) })
    }
    dialog = AlertDialog.Builder(activity).setTitle(title).setView(view).create()
    dialog.setOnKeyListener { _, code, e -> // a real controller's
      when {
        code == KeyEvent.KEYCODE_BUTTON_SELECT -> {
          if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) select()
          true
        }
        code == KeyEvent.KEYCODE_DPAD_RIGHT && arrow.visibility == View.VISIBLE -> {
          if (e.action == KeyEvent.ACTION_UP) arrow.performClick() // after a touch, Android keeps the first press for itself
          true
        }
        else -> false
      }
    }
    dialog.show()
    return dialog
  }
}
