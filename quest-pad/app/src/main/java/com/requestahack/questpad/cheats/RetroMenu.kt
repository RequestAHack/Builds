// From hakuX Cheats (based on hakuX, https://github.com/rfandango/hakuX), changed for Quest Pad.
// GPL-3.0-or-later.
package com.requestahack.questpad.cheats

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A line of the menu: its name and note, its value on the right. tap: chosen;
 * step: its value one down or up (the arrows, or left and right on a pad).
 */
class MenuRow(
  val label: String,
  val sub: String? = null,
  val value: String? = null,
  val step: ((Int) -> Unit)? = null,
  val tap: (() -> Unit)? = null,
)

/** A screen of the menu: its lines, made again each time it is shown, or a view of its own. */
open class MenuPage(val title: () -> String, val rows: () -> List<MenuRow> = { emptyList() }) {
  constructor(title: String, rows: () -> List<MenuRow>) : this({ title }, rows)

  open fun view(menu: RetroMenu): View? = null
  internal var at = 0
  internal var offset = 0
}

/**
 * The in-game Cheats and On-Screen Overlay menus: full screen over the
 * stopped game, lists that open lists, as RetroArch's touch menu.
 */
class RetroMenu(val activity: Activity, root: (RetroMenu) -> MenuPage) :
  Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen) {
  private val density = activity.resources.displayMetrics.density
  private val stack = ArrayList<MenuPage>()
  private var rows: List<MenuRow> = emptyList()
  private val title = TextView(activity)
  private val body = FrameLayout(activity)
  private val list = ListView(activity)
  private val busy = TextView(activity)
  private var working = false

  init {
    val back = TextView(activity).apply {
      text = "←"
      setTextColor(Color.WHITE)
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
      gravity = Gravity.CENTER
      contentDescription = "Back"
      setOnClickListener { back() }
    }
    title.setTextColor(Color.WHITE)
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
    title.maxLines = 1
    title.ellipsize = TextUtils.TruncateAt.END
    val bar = LinearLayout(activity).apply {
      gravity = Gravity.CENTER_VERTICAL
      setBackgroundColor(BAR)
      elevation = dp(4).toFloat()
      addView(back, LinearLayout.LayoutParams(dp(56), dp(56)))
      addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    list.divider = null
    list.selector = ColorDrawable(Color.argb(60, 255, 255, 255))
    list.adapter = Rows()
    list.setOnItemClickListener { _, _, i, _ -> if (!working) rows.getOrNull(i)?.let { r -> r.tap?.invoke() } }
    list.setOnKeyListener { _, key, e ->
      val by = when (key) {
        KeyEvent.KEYCODE_DPAD_LEFT -> -1
        KeyEvent.KEYCODE_DPAD_RIGHT -> 1
        else -> 0
      }
      val step = rows.getOrNull(list.selectedItemPosition)?.step
      if (by == 0 || step == null) return@setOnKeyListener false
      if (e.action == KeyEvent.ACTION_DOWN && !working) step(by)
      true
    }
    busy.setTextColor(Color.WHITE)
    busy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    busy.gravity = Gravity.CENTER
    busy.setBackgroundColor(Color.argb(170, 0, 0, 0))
    busy.isClickable = true
    busy.visibility = View.GONE
    val fill = ViewGroup.LayoutParams.MATCH_PARENT
    val frame = FrameLayout(activity).apply {
      addView(body, FrameLayout.LayoutParams(fill, fill))
      addView(busy, FrameLayout.LayoutParams(fill, fill))
    }
    val screen = LinearLayout(activity).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(BACKDROP)
      addView(bar, LinearLayout.LayoutParams(fill, dp(56)))
      addView(frame, LinearLayout.LayoutParams(fill, 0, 1f))
    }
    setContentView(FrameLayout(activity).apply {
      addView(screen, FrameLayout.LayoutParams(fill, fill))
      if (returnButton(activity)) addView(backToGame(), FrameLayout.LayoutParams(dp(56), dp(56)))
    })
    list.clipToPadding = false
    list.setPadding(0, 0, 0, dp(72)) // the last line can be scrolled clear of the button
    setCanceledOnTouchOutside(false)
    window?.apply {
      setLayout(fill, fill)
      attributes = attributes.apply {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
      }
      setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
    }
    open(root(this))
  }

  /** The screens open now, to resume from another time. */
  fun screens(): List<MenuPage> {
    stack.lastOrNull()?.let {
      it.at = list.firstVisiblePosition
      it.offset = list.getChildAt(0)?.top ?: 0
    }
    return stack.toList()
  }

  /** On the screens of the last time, the one that was on top shown. */
  fun resume(screens: List<MenuPage>) {
    if (screens.isEmpty()) return
    stack.clear()
    stack += screens
    showTop()
  }

  /** Straight back to the game from any screen: tapped; dragged, it stays where it is put. */
  private fun backToGame(): View {
    val prefs = prefs(activity)
    val icon = object : View(activity) {
      private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
      private val path = Path()
      override fun onDraw(c: Canvas) {
        val r = width / 2f
        paint.color = ACCENT
        c.drawCircle(r, r, r * 0.92f, paint)
        paint.color = Color.WHITE
        path.reset()
        path.moveTo(r * 0.74f, r * 0.55f)
        path.lineTo(r * 1.46f, r)
        path.lineTo(r * 0.74f, r * 1.45f)
        path.close()
        c.drawPath(path, paint)
      }
    }
    icon.contentDescription = "Return to game"
    icon.isFocusable = false // a pad has its own way back
    icon.setOnClickListener { if (!working) dismiss() }
    fun place() {
      val area = icon.parent as? View ?: return
      icon.x = (area.width - icon.width) * prefs.getFloat("return_x", 0.86f).coerceIn(0f, 1f)
      icon.y = (area.height - icon.height) * prefs.getFloat("return_y", 0.96f).coerceIn(0f, 1f)
    }
    icon.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }
    val slop = ViewConfiguration.get(activity).scaledTouchSlop
    var fromX = 0f
    var fromY = 0f
    var dragged = false
    icon.setOnTouchListener { v, e ->
      val area = v.parent as View
      when (e.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          fromX = e.rawX - v.x
          fromY = e.rawY - v.y
          dragged = false
        }
        MotionEvent.ACTION_MOVE -> {
          val x = e.rawX - fromX
          val y = e.rawY - fromY
          if (dragged || hypot(x - v.x, y - v.y) > slop) {
            dragged = true
            v.x = x.coerceIn(0f, (area.width - v.width).toFloat())
            v.y = y.coerceIn(0f, (area.height - v.height).toFloat())
          }
        }
        MotionEvent.ACTION_UP -> if (dragged) {
          prefs.edit()
            .putFloat("return_x", v.x / maxOf(1, area.width - v.width))
            .putFloat("return_y", v.y / maxOf(1, area.height - v.height)).apply()
        } else {
          v.performClick()
        }
        MotionEvent.ACTION_CANCEL -> place()
      }
      true
    }
    return icon
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) hideBars()
  }

  private fun hideBars() {
    val w = window ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      w.insetsController?.let {
        it.hide(WindowInsets.Type.systemBars())
        it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      }
    } else {
      @Suppress("DEPRECATION")
      w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN
    }
  }

  @Deprecated("The framework still calls it for a dialog.")
  override fun onBackPressed() = back()

  /** One screen up; the first one: the menu closes. */
  fun back() {
    if (working) return
    if (stack.size <= 1) {
      dismiss()
      return
    }
    stack.removeAt(stack.lastIndex)
    showTop()
  }

  fun open(page: MenuPage) {
    stack.lastOrNull()?.let {
      it.at = list.firstVisiblePosition
      it.offset = list.getChildAt(0)?.top ?: 0
    }
    stack += page
    showTop()
  }

  /** The screen on top drawn afresh, where it was scrolled to. */
  fun refresh() {
    val page = stack.lastOrNull() ?: return
    title.text = page.title()
    if (list.parent != null) {
      rows = page.rows()
      (list.adapter as BaseAdapter).notifyDataSetChanged()
    }
  }

  private fun showTop() {
    val page = stack.last()
    title.text = page.title()
    body.removeAllViews()
    val own = page.view(this)
    if (own != null) {
      body.addView(own)
      own.requestFocus()
      return
    }
    rows = page.rows()
    android.util.Log.i("QuestPad", "menu ${page.title()} rows ${rows.size}")
    body.addView(list)
    list.adapter = Rows() // a new one: the old keeps the last screen's place
    list.setSelectionFromTop(page.at, page.offset)
    list.requestFocus()
  }

  /** Work off the UI thread, the menu held meanwhile. */
  fun <T> work(text: String, job: () -> T, done: (T) -> Unit) {
    if (working) return
    working = true
    busy.text = text
    busy.visibility = View.VISIBLE
    Thread {
      val result = runCatching(job)
      activity.runOnUiThread {
        working = false
        busy.visibility = View.GONE
        if (isShowing) result.onSuccess(done).onFailure { say(it.message ?: "It didn't work.") }
      }
    }.start()
  }

  fun say(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

  // ----------------------------------------------------- what the lists ask

  private fun dialog() = AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)

  /** Text typed (accept: false keeps it open). */
  fun ask(what: String, now: String, number: Boolean, accept: (String) -> Boolean) {
    val edit = EditText(activity).apply {
      setTextColor(Color.WHITE)
      setText(now)
      setSelectAllOnFocus(true)
      isSingleLine = true
      // not a number pad: hexadecimal is typed too
      inputType = InputType.TYPE_CLASS_TEXT or
        if (number) InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
      imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    }
    // low, and at the top: beside a phone's keyboard in landscape an alert's own text box has no room left
    val d = Dialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar)
    fun done() {
      if (accept(edit.text.toString())) d.dismiss()
    }
    fun button(label: Int, tap: () -> Unit) = TextView(activity).apply {
      setText(label)
      setTextColor(ACCENT)
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
      gravity = Gravity.CENTER
      minimumWidth = dp(64)
      minimumHeight = dp(48)
      isFocusable = true
      setOnClickListener { tap() }
    }
    edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    val line = LinearLayout(activity).apply {
      gravity = Gravity.CENTER_VERTICAL
      addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
      addView(button(android.R.string.cancel) { d.dismiss() })
      addView(button(android.R.string.ok) { done() })
    }
    d.setContentView(LinearLayout(activity).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(BAR)
      setPadding(dp(16), dp(8), dp(8), dp(4))
      addView(TextView(activity).apply {
        text = what
        setTextColor(DIM)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
      })
      addView(line)
    })
    d.window?.apply {
      setGravity(Gravity.TOP)
      setLayout(minOf(dp(560), activity.resources.displayMetrics.widthPixels), ViewGroup.LayoutParams.WRAP_CONTENT)
      @Suppress("DEPRECATION")
      setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
      )
    }
    d.show()
    edit.setOnEditorActionListener { _, _, _ ->
      done()
      true
    }
    edit.requestFocus()
  }

  /** A value of an item's size: decimal, or hexadecimal with 0x. */
  fun askValue(what: String, size: ItemSize, now: Int, set: (Int) -> Unit) =
    ask("$what (decimal, or 0x…)", size.plain(now), true) { t ->
      val v = size.parse(t)
      if (v == null) say("That isn't a value from ${if (size == ItemSize.FLOAT) "a float" else "0 to ${size.max}"}.") else set(v)
      v != null
    }

  /** An address: hexadecimal, with or without 0x. */
  fun askAddress(now: Int, set: (Int) -> Unit) = askHex("Memory Address", now, "%08X", set)

  fun askHex(what: String, now: Int, format: String, set: (Int) -> Unit) =
    ask("$what (hexadecimal)", format.format(now), true) { t ->
      val v = t.trim().removePrefix("0x").removePrefix("0X").toLongOrNull(16)?.takeIf { it in 0..0xFFFFFFFF }
      if (v == null) say("That isn't a hexadecimal number.") else set(v.toInt())
      v != null
    }

  fun choose(what: String, options: List<String>, now: Int, set: (Int) -> Unit) {
    dialog().setTitle(what).setSingleChoiceItems(options.toTypedArray(), now) { d, i ->
      d.dismiss()
      set(i)
    }.show()
  }

  fun pick(what: String, options: List<Pair<String, () -> Unit>>) {
    dialog().setTitle(what).setItems(options.map { it.first }.toTypedArray()) { _, i -> options[i].second() }.show()
  }

  fun confirm(what: String, yes: () -> Unit) {
    dialog().setMessage(what).setPositiveButton(android.R.string.ok) { _, _ -> yes() }
      .setNegativeButton(android.R.string.cancel, null).show()
  }

  // ------------------------------------------------------------- the lines

  private class Holder(val label: TextView, val sub: TextView, val value: TextView, val less: TextView, val more: TextView)

  private inner class Rows : BaseAdapter() {
    override fun getCount() = rows.size
    override fun getItem(i: Int) = rows[i]
    override fun getItemId(i: Int) = i.toLong()

    override fun getView(i: Int, old: View?, parent: ViewGroup): View {
      val v = old ?: line()
      val h = v.tag as Holder
      val r = rows[i]
      h.label.text = r.label
      h.sub.text = r.sub
      h.sub.visibility = if (r.sub.isNullOrEmpty()) View.GONE else View.VISIBLE
      h.value.text = r.value.orEmpty()
      h.label.setTextColor(if (r.tap == null && r.step == null) DIM else Color.WHITE)
      for ((arrow, by) in listOf(h.less to -1, h.more to 1)) {
        arrow.visibility = if (r.step == null) View.GONE else View.VISIBLE
        arrow.setOnClickListener { if (!working) r.step?.invoke(by) }
      }
      return v
    }

    private fun line(): View {
      fun text(sp: Float, color: Int) = TextView(activity).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
      }
      fun arrow(t: String, what: String) = text(18f, ACCENT).apply {
        text = t
        contentDescription = what
        gravity = Gravity.CENTER
        isFocusable = false // the line keeps the focus and the taps
        minimumWidth = dp(48)
        minimumHeight = dp(48)
      }
      val h = Holder(text(16f, Color.WHITE), text(12f, DIM), text(15f, Color.WHITE), arrow("◀", "Less"), arrow("▶", "More"))
      h.value.gravity = Gravity.END
      h.value.maxWidth = minOf(dp(330), activity.resources.displayMetrics.widthPixels * 2 / 5)
      val names = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(h.label)
        addView(h.sub)
      }
      return LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPadding(dp(20), dp(6), dp(16), dp(6))
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(h.less)
        addView(h.value)
        addView(h.more)
        tag = h
      }
    }
  }

  private fun dp(v: Int) = (v * density).roundToInt()

  companion object {
    private val BAR = 0xFF383838.toInt()
    private val BACKDROP = 0xE61F1F1F.toInt()
    private val DIM = 0xFFB0B0B0.toInt()
    val ACCENT = 0xFF8BC34A.toInt()

    private fun prefs(context: Context) = context.getSharedPreferences("cheat_menu", Context.MODE_PRIVATE)
    /** Whether the menus have the button that goes straight back to the game. */
    fun returnButton(context: Context) = prefs(context).getBoolean("return_button", true)
    fun setReturnButton(context: Context, on: Boolean) = prefs(context).edit().putBoolean("return_button", on).apply()
  }
}
