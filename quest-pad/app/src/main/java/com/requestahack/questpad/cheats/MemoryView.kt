// From hakuX Cheats (based on hakuX, https://github.com/rfandango/hakuX), changed for Quest Pad.
// GPL-3.0-or-later.
package com.requestahack.questpad.cheats

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * The console's memory in hexadecimal and text: dragged up and down, a byte
 * chosen by a tap (the whole value there, by the size) and edited by another.
 */
class MemoryView(context: Context, start: Int, private val onChange: () -> Unit, private val onEdit: () -> Unit) :
  View(context) {
  private val sp = resources.displayMetrics.scaledDensity
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Typeface.MONOSPACE
    textSize = 14f * sp
  }
  private val charW = paint.measureText("0")
  private val lineH = 23f * sp
  private val left = 16f * sp
  private var cols = 16
  private var top = 0L                       /* the first line's address */
  private var drag = 0f
  private var bytes = IntArray(0)

  var size = ItemSize.BIT8
    set(v) {
      field = v
      moved()
    }
  var selected = start.toLong() and MASK
    private set

  init {
    isFocusable = true
    isFocusableInTouchMode = true
    show(selected)
  }

  /* memory comes a moment after it is asked for */
  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    CheatCore.onMemory = { moved() }
  }

  override fun onDetachedFromWindow() {
    CheatCore.onMemory = null
    super.onDetachedFromWindow()
  }

  private fun show(address: Long) {
    top = maxOf(0, address / cols * cols - 4L * cols)
  }

  fun goTo(address: Int) {
    selected = address.toLong() and MASK
    show(selected)
    moved()
  }

  /** Memory read again: written to, or another part of it shown. */
  fun reload() {
    bytes = CheatCore.peek(top.toInt(), lines() * cols)
    invalidate()
  }

  private fun moved() {
    reload()
    onChange()
  }

  private fun lines() = (height / lineH).toInt() + 1

  /** The value chosen, or null where there's no memory. */
  fun value(): Int? = size.ofBytes(CheatCore.peek(selected.toInt(), size.bytes).toList(), false)

  fun scroll(by: Int) {
    val last = MASK + 1 - cols * maxOf(1, lines() - 1)
    val to = (top + by.toLong() * cols).coerceIn(0, last / cols * cols)
    if (to != top) {
      top = to
      reload()
    }
  }

  fun page(by: Int) = scroll(by * maxOf(1, lines() - 2))

  private fun select(address: Long) {
    selected = address.coerceIn(0, MASK)
    if (selected < top) scroll(((selected - top - cols + 1) / cols).toInt())
    val end = top + (lines() - 1L) * cols
    if (selected >= end) scroll(((selected - end) / cols + 1).toInt())
    moved()
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    cols = if (left * 2 + charW * (10 + 16 * 3 + 2 + 16) <= w) 16 else 8
    goTo(selected.toInt())
  }

  private fun hexX(c: Int) = left + charW * (10 + c * 3)
  private fun textX(c: Int) = left + charW * (10 + cols * 3 + 1 + c)

  override fun onDraw(canvas: Canvas) {
    for (l in 0 until lines()) {
      val y = l * lineH + lineH * 0.72f
      paint.color = RetroMenu.ACCENT
      canvas.drawText("%08X".format(top + l * cols), left, y, paint)
      for (c in 0 until cols) {
        val v = bytes.getOrElse(l * cols + c) { -1 }
        val at = top + l * cols + c
        if (at in selected until selected + size.bytes) {
          paint.color = Color.argb(150, 90, 140, 40)
          canvas.drawRect(hexX(c) - charW * 0.5f, l * lineH, hexX(c) + charW * 2.5f, (l + 1) * lineH, paint)
          canvas.drawRect(textX(c), l * lineH, textX(c) + charW, (l + 1) * lineH, paint)
        }
        paint.color = if (v > 0) Color.WHITE else Color.argb(110, 255, 255, 255)
        canvas.drawText(if (v < 0) "--" else "%02X".format(v), hexX(c), y, paint)
        canvas.drawText(if (v in 0x20..0x7E) v.toChar().toString() else "·", textX(c), y, paint)
      }
    }
  }

  private val gestures: GestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
    override fun onDown(e: MotionEvent): Boolean {
      drag = 0f
      return true
    }

    override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
      drag += dy
      val n = (drag / lineH).toInt()
      if (n != 0) {
        drag -= n * lineH
        scroll(n)
      }
      return true
    }

    override fun onSingleTapUp(e: MotionEvent): Boolean {
      val l = (e.y / lineH).toInt()
      val text = e.x >= textX(0)
      val c = (if (text) (e.x - textX(0)) / charW else (e.x - hexX(0) + charW * 0.5f) / (charW * 3)).toInt()
      if (c !in 0 until cols || (!text && e.x < hexX(0) - charW)) return true
      val at = top + l * cols + c
      if (at in selected until selected + size.bytes) onEdit() else select(at - at % size.bytes)
      return true
    }
  })

  override fun onTouchEvent(e: MotionEvent) = gestures.onTouchEvent(e)

  override fun onKeyDown(key: Int, e: KeyEvent): Boolean {
    when (key) {
      KeyEvent.KEYCODE_DPAD_LEFT -> select(selected - size.bytes)
      KeyEvent.KEYCODE_DPAD_RIGHT -> select(selected + size.bytes)
      KeyEvent.KEYCODE_DPAD_UP -> if (selected < cols) return false else select(selected - cols)
      KeyEvent.KEYCODE_DPAD_DOWN -> select(selected + cols)
      KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> onEdit()
      else -> return super.onKeyDown(key, e)
    }
    return true
  }

  private companion object {
    const val MASK = 0xFFFFFFFFL
  }
}

/** The memory editor: the view, the value chosen, and what can be done with it. */
class MemoryPage(private val start: Int, private val size: ItemSize, private val addCheat: (Int, ItemSize, Int) -> Unit) :
  MenuPage({ "Memory Editor" }) {

  override fun view(menu: RetroMenu): View {
    val context = menu.activity
    val d = context.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).roundToInt()
    val status = TextView(context).apply {
      setTextColor(Color.WHITE)
      typeface = Typeface.MONOSPACE
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
      maxLines = 1
    }
    lateinit var mem: MemoryView
    fun edit() {
      val now = mem.value()
      if (now == null) {
        menu.say("There is no memory at that address.")
        return
      }
      val at = mem.selected.toInt()
      menu.askValue("%08X".format(at), mem.size, now) { v ->
        if (!CheatCore.poke(at, mem.size.toBytes(v, false))) menu.say("That address can't be written.")
        mem.goTo(at)
      }
    }
    fun say() {
      val v = mem.value()
      status.text = "%08X  ".format(mem.selected) + when {
        v == null -> "no memory here"
        mem.size.bits == 32 -> "${Integer.toUnsignedString(v)}  (${"%X".format(v)})  float ${Float.fromBits(v)}"
        else -> mem.size.show(v)
      }
    }
    mem = MemoryView(context, start, { say() }, { edit() })
    mem.size = if (size.bits < 8) ItemSize.BIT8 else size

    fun button(label: String, tap: (TextView) -> Unit) = TextView(context).apply {
      text = label
      setTextColor(RetroMenu.ACCENT)
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
      typeface = Typeface.DEFAULT_BOLD
      gravity = Gravity.CENTER
      minimumWidth = dp(48)
      minimumHeight = dp(46)
      setPadding(dp(10), 0, dp(10), 0)
      isFocusable = true
      setOnClickListener { tap(this) }
    }
    val names = mapOf(ItemSize.BIT8 to "8-Bit", ItemSize.BIT16 to "16-Bit", ItemSize.BIT32 to "32-Bit", ItemSize.FLOAT to "Float")
    val tools = LinearLayout(context).apply {
      gravity = Gravity.CENTER_VERTICAL
      setPadding(dp(16), 0, dp(8), 0)
      addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
      addView(button("Go To") { menu.askAddress(mem.selected.toInt()) { mem.goTo(it) } })
      addView(button(names.getValue(mem.size)) { b ->
        val sizes = names.keys.toList()
        mem.size = sizes[(sizes.indexOf(mem.size) + 1) % sizes.size]
        b.text = names.getValue(mem.size)
      })
      addView(button("▲") { mem.page(-1) }.apply { contentDescription = "Page up" })
      addView(button("▼") { mem.page(1) }.apply { contentDescription = "Page down" })
      addView(button("Edit") { edit() })
      addView(button("Add Cheat") {
        val v = mem.value()
        if (v == null) menu.say("There is no memory at that address.") else addCheat(mem.selected.toInt(), mem.size, v)
      })
    }
    return LinearLayout(context).apply {
      orientation = LinearLayout.VERTICAL
      addView(tools)
      addView(mem, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }
  }
}
