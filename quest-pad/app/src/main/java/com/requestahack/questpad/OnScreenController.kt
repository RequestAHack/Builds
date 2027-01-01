// From hakuX Cheats (based on hakuX, https://github.com/rfandango/hakuX), changed for Quest Pad.
// GPL-3.0-or-later.
package com.requestahack.questpad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.annotation.RequiresApi
import com.requestahack.questpad.overlay.ControlId
import com.requestahack.questpad.overlay.ControlKind
import com.requestahack.questpad.overlay.ControlPainter
import com.requestahack.questpad.overlay.ControlSpec
import com.requestahack.questpad.overlay.OverlayLayout
import com.requestahack.questpad.overlay.OverlayPreset
import com.requestahack.questpad.overlay.OverlayStore
import com.requestahack.questpad.overlay.Steer
import com.requestahack.questpad.overlay.SteerOptions
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The on-screen controller, drawn like the original Xbox controller, each
 * control where and as large as the user put it (OverlayStore).
 *
 * Playing, touches drive the controls (ControllerListener). Editing, a
 * control is dragged to move it and resized by its corner handle or a pinch;
 * the editor bar (OverlayEditorBar) sizes, hides and resets, and saves.
 */
class OnScreenController @JvmOverloads constructor(
  context: Context,
  attrs: AttributeSet? = null,
  defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

  enum class Button {
    A, B, X, Y,
    DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT,
    LEFT_TRIGGER, RIGHT_TRIGGER,
    START, BACK,
    LEFT_STICK_BUTTON, RIGHT_STICK_BUTTON,
    BLACK, WHITE,
  }

  enum class Stick { LEFT, RIGHT }

  interface ControllerListener {
    fun onButtonPressed(button: Button)
    fun onButtonReleased(button: Button)
    fun onStickMoved(stick: Stick, x: Float, y: Float)
    fun onStickPressed(stick: Stick)
    fun onStickReleased(stick: Stick)
  }

  /** The jewel was tapped, or the swipe up from the lower screen. */
  var onMenuButtonTapped: (() -> Unit)? = null
  /** The fast-forward button: tapped, on or off; held, on till let go. */
  var onFastForward: ((Boolean) -> Unit)? = null
  /** The cheats shortcut was tapped. */
  var onCheatsButton: (() -> Unit)? = null
  /** Fast-forward is on: its button is lit. */
  var fastForward = false
    set(value) {
      if (field != value) {
        field = value
        invalidate()
      }
    }
  /** Editing: the selected control changed (null: none). */
  var onSelectionChanged: ((ControlId?) -> Unit)? = null
  /** Editing: a size, visibility or the opacity changed. */
  var onLayoutChanged: (() -> Unit)? = null
  /**
   * Playing: whether the controls may redraw now, wanted since the given
   * uptime (ms); else they look as they did a while longer, the input already
   * sent (OverlayPacer). Null: at once.
   */
  var drawGate: ((Long) -> Boolean)? = null

  /** The quest walks four ways only: the D-pad then gives one direction at a time. */
  var fourWays = false
    set(value) {
      if (field != value) {
        field = value
        resetAllInputs()
      }
    }

  /** The record button was tapped. */
  var onRecordButton: (() -> Unit)? = null
  /** A recording runs: its button shows it. */
  var recording = false
    set(value) {
      if (field != value) {
        field = value
        beat()
        invalidate()
      }
    }
  /** The microphone button was tapped. */
  var onMicButton: (() -> Unit)? = null
  /** The player's voice goes into recordings: its button is lit. */
  var micOn = false
    set(value) {
      if (field != value) {
        field = value
        invalidate()
      }
    }
  /** The live button was tapped. */
  var onLiveButton: (() -> Unit)? = null
  /** On the air: its button shows it. */
  var streaming = false
    set(value) {
      if (field != value) {
        field = value
        beat()
        invalidate()
      }
    }
  /** The record or live button beats while it runs: 0 to 1, some steps of it. */
  private var pulse = 0f
  private val beating = Runnable { beat() }

  private fun beat() {
    removeCallbacks(beating)
    if (!recording && !streaming) {
      pulse = 0f
      return
    }
    val t = SystemClock.uptimeMillis() % BEAT_MS / BEAT_MS.toFloat()
    val now = ((0.5 - 0.5 * cos(2 * Math.PI * t)) * 8).roundToInt() / 8f
    if (now != pulse) {
      pulse = now
      if (place(ControlId.RECORD) != null || place(ControlId.LIVE) != null) redrawWanted()
    }
    postDelayed(beating, BEAT_STEP_MS)
  }

  /** Where a control is, while it shows. */
  fun place(id: ControlId): ControlSpec? = layout?.controls?.get(id)?.takeIf { !off(it) && !editing }

  /** Touches that land on no control go to what is below. */
  var passTouches = false

  enum class Free { LANDED, MOVED, LIFTED }

  /** Playing: the finger that is on no control, one at a time. */
  var onFreeFinger: ((Free, Float, Float) -> Unit)? = null
    set(value) {
      freeLifted()
      field = value
    }
  private var freePointer = -1
  private val freeAt = PointF()

  private fun freeFinger(landed: Boolean, x: Float, y: Float) {
    if (!landed && x == freeAt.x && y == freeAt.y) return // another finger moved
    freeAt.set(x, y)
    onFreeFinger?.invoke(if (landed) Free.LANDED else Free.MOVED, x, y)
  }

  private fun freeLifted() {
    if (freePointer == -1) return
    freePointer = -1
    onFreeFinger?.invoke(Free.LIFTED, freeAt.x, freeAt.y)
  }

  private var listener: ControllerListener? = null
  private val painter = ControlPainter()
  private var layout: OverlayLayout? = null
  private var defaults: OverlayLayout? = null
  private val density = resources.displayMetrics.density

  // ---------------------------------------------------------------- playing
  private val held = HashMap<ControlId, Int>()          /* button controls: the pointer holding each */
  private val stickPointer = intArrayOf(-1, -1)
  private val stickPos = arrayOf(PointF(), PointF())
  /** What each stick's thumb is measured from: see landStick. */
  private val stickFrom = arrayOf(PointF(), PointF())
  private var dpadPointer = -1
  private var dpadBits = 0
  private var menuPointer = -1
  private var menuPressed = false

  /** Only the jewel shows (a gamepad is attached, or the user hid the controls). */
  var minimal = false
    set(value) {
      if (field != value) {
        field = value
        resetAllInputs()
      }
    }

  /** Minimal, not even the jewel (a gamepad is attached): the swipe up and back open the menu. */
  var jewelHidden = false
    set(value) {
      if (field != value) {
        field = value
        resetAllInputs()
      }
    }

  /** Not drawn and not touchable while playing. */
  private fun off(s: ControlSpec) = !s.visible || otherMode(s) || (minimal && (s.id != ControlId.MENU || jewelHidden)) ||
    (tucked && s.id != ControlId.HIDE)

  /** The analog stick stands where the D-pad was; the mode button changes over, and it is kept. */
  private val padPrefs = context.getSharedPreferences("pad", Context.MODE_PRIVATE)
  private var analog = padPrefs.getBoolean("analog", false)
    set(value) {
      field = value
      padPrefs.edit().putBoolean("analog", value).apply()
      resetAllInputs()
      invalidate()
    }

  /** In a layout with the mode button: the one of the two that isn't in use. Editing, the D-pad stands for both. */
  private fun otherMode(s: ControlSpec): Boolean {
    if (s.id != ControlId.LEFT_STICK && s.id != ControlId.DPAD) return false
    if (layout?.controls?.containsKey(ControlId.MODE) != true) return false
    return if (editing || !analog) s.id == ControlId.LEFT_STICK else s.id == ControlId.DPAD
  }

  /** There the stick has the D-pad's place, size and look. */
  private fun pairSticks() {
    val c = layout?.controls ?: return
    val pad = c[ControlId.DPAD] ?: return
    val stick = c[ControlId.LEFT_STICK] ?: return
    if (ControlId.MODE !in c) return
    stick.cx = pad.cx
    stick.cy = pad.cy
    stick.radius = pad.radius
    stick.visible = pad.visible
    stick.opacity = pad.opacity
  }

  /** The overlay's own hide button was tapped: only it shows, to bring the rest back. */
  private var tucked = false
    set(value) {
      if (field != value) {
        field = value
        resetAllInputs()
      }
    }

  /** The controls go and only the hide button stays (retropad-fast-forward; without the button, nothing). */
  private fun tuck() {
    tucked = !tucked && layout?.controls?.get(ControlId.HIDE)?.visible == true && !minimal
  }

  /** The overlay's preset: its look and its controls' places. */
  val preset: OverlayPreset get() = layout?.preset ?: OverlayStore.preset(context)

  /** Another preset, with the layout kept for it; editing, the edits of the one before are kept too. */
  fun setPreset(p: OverlayPreset) {
    if (p == preset) return
    if (editing) saveLayout()
    OverlayStore.setPreset(context, p)
    tucked = false
    resetAllInputs()
    looks.clear()
    if (width > 0 && height > 0) defaults = OverlayStore.defaults(width.toFloat(), height.toFloat(), p)
    reloadLayout()
  }

  /** The layouts were replaced (OverlayStore.import): read again, the preset too. */
  fun layoutsReplaced() {
    tucked = false
    resetAllInputs()
    looks.clear()
    if (width > 0 && height > 0) {
      defaults = OverlayStore.defaults(width.toFloat(), height.toFloat(), OverlayStore.preset(context))
    }
    reloadLayout()
  }

  fun nextPreset() = setPreset(OverlayPreset.entries[(preset.ordinal + 1) % OverlayPreset.entries.size])

  private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
  // ---------------------------------------------------------------- editing
  /** Editing the layout instead of playing: touches move and size the controls. */
  var editing = false
    set(value) {
      if (field == value) return
      field = value
      tucked = false
      resetAllInputs()
      select(null)
      invalidate()
    }
  private var selected: ControlId? = null
  private var dragPointer = -1
  private var dragMode = Drag.NONE
  private val dragOffset = PointF()
  private var pinchStart = 0f
  private var pinchStartRadius = 0f

  private enum class Drag { NONE, MOVE, RESIZE, PINCH }

  private val editPaint = Paint(Paint.ANTI_ALIAS_FLAG)
  private val dash = DashPathEffect(floatArrayOf(10f * density, 6f * density), 0f)
  private val box = RectF()

  init {
    setBackgroundColor(Color.TRANSPARENT)
  }

  fun setControllerListener(listener: ControllerListener) {
    this.listener = listener
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    if (w == 0 || h == 0) return
    val current = layout
    if (current == null || oldw == 0 || oldh == 0 || (w > h) != (oldw > oldh)) {
      resetAllInputs()
      looks.clear()
      layout = OverlayStore.load(context, w.toFloat(), h.toFloat())
    } else {
      // Keep (unsaved) edits through a size change: everything scales with the view.
      val sx = w.toFloat() / oldw
      val sy = h.toFloat() / oldh
      for (s in current.controls.values) {
        s.cx *= sx
        s.cy *= sy
        s.radius *= sy
      }
    }
    defaults = OverlayStore.defaults(w.toFloat(), h.toFloat(), preset)
  }

  // =========================================================== drawing

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val l = layout ?: return
    pairSticks()
    if (editing) {
      drawEditBackdrop(canvas)
    }
    val cached = !editing && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && canvas.isHardwareAccelerated
    for (s in l.controls.values) {
      if (if (editing) otherMode(s) else off(s)) {
        continue
      }
      // Each control at its own opacity; editing, a hidden one stays faint
      // where it is, so it can be selected and shown again.
      val opacity = if (s.visible) s.opacity else 0.25f
      if (cached) {
        drawCached(canvas, s, opacity)
        continue
      }
      val b = s.radius * ControlPainter.reach(s.id.kind) * 1.3f
      canvas.saveLayerAlpha(s.cx - b, s.cy - b, s.cx + b, s.cy + b, (opacity * 255).roundToInt())
      drawControl(canvas, s)
      canvas.restore()
    }
    if (editing) {
      val sel = selected
      if (sel != null) {
        drawSelection(canvas, l[sel])
      } else {
        editPaint.style = Paint.Style.FILL
        editPaint.textSize = 15f * density
        editPaint.textAlign = Paint.Align.CENTER
        editPaint.color = Color.argb(220, 255, 255, 255)
        editPaint.setShadowLayer(3f * density, 0f, 1f * density, Color.BLACK)
        // upright it takes more than one line
        val lines = mutableListOf("")
        for (word in hint.split(' ')) {
          if (editPaint.measureText("${lines.last()} $word") > width * 0.92f) lines += word
          else lines[lines.lastIndex] = "${lines.last()} $word".trim()
        }
        lines.forEachIndexed { i, l -> canvas.drawText(l, width / 2f, height * 0.42f + i * editPaint.textSize * 1.3f, editPaint) }
        editPaint.clearShadowLayer()
      }
    }
  }

  private val hint by lazy { context.getString(R.string.overlay_editor_hint) }

  /*
   * Playing: each control in its own display list and GPU layer, recorded
   * again only when it looks different (its state, its place), its opacity
   * applied as the layer is composited. Drawn whole at every touch event,
   * each through an offscreen layer with its gradients made anew, the
   * controls took the Galaxy Tab S9's render thread ~80% of a core while a
   * stick was held.
   */
  private data class Look(
    val cx: Float, val cy: Float, val r: Float,
    val pressed: Boolean, val kx: Float, val ky: Float, val dpad: Int,
  )

  private val nodes = HashMap<ControlId, RenderNode>()
  private val looks = HashMap<ControlId, Look>()

  private fun look(s: ControlSpec): Look = when (s.id.kind) {
    ControlKind.STICK -> {
      val i = stickIndex(s.id)
      Look(s.cx, s.cy, s.radius, stickPointer[i] != -1, stickPos[i].x, stickPos[i].y, 0)
    }
    ControlKind.DPAD -> Look(s.cx, s.cy, s.radius, dpadBits != 0, 0f, 0f, dpadBits)
    ControlKind.MENU -> Look(s.cx, s.cy, s.radius, menuPressed, 0f, 0f, 0)
    ControlKind.FAST -> Look(s.cx, s.cy, s.radius, fastForward, 0f, 0f, 0)
    ControlKind.MODE -> Look(s.cx, s.cy, s.radius, analog, 0f, 0f, 0)
    ControlKind.RECORD -> Look(s.cx, s.cy, s.radius, recording, pulse, 0f, 0)
    ControlKind.MIC -> Look(s.cx, s.cy, s.radius, micOn, 0f, 0f, 0)
    ControlKind.LIVE -> Look(s.cx, s.cy, s.radius, streaming, pulse, 0f, 0)
    ControlKind.HIDE -> Look(s.cx, s.cy, s.radius, tucked, 0f, 0f, 0)
    else -> Look(s.cx, s.cy, s.radius, s.id in held, 0f, 0f, 0)
  }

  @RequiresApi(Build.VERSION_CODES.Q)
  private fun drawCached(canvas: Canvas, s: ControlSpec, opacity: Float) {
    val node = nodes.getOrPut(s.id) { RenderNode(s.id.name).apply { setUseCompositingLayer(true, null) } }
    val look = look(s)
    if (looks[s.id] != look || !node.hasDisplayList()) {
      looks[s.id] = look
      val b = s.radius * ControlPainter.reach(s.id.kind) * 1.3f
      val left = floor(s.cx - b).toInt()
      val top = floor(s.cy - b).toInt()
      node.setPosition(left, top, ceil(s.cx + b).toInt(), ceil(s.cy + b).toInt())
      val c = node.beginRecording()
      c.translate(-left.toFloat(), -top.toFloat())
      drawControl(c, s)
      node.endRecording()
    }
    node.setAlpha(opacity)
    canvas.drawRenderNode(node)
  }

  /* What the controls show while playing: a touch that changes none of it draws nothing. */
  private fun shown(): Int {
    var h = held.keys.hashCode()
    h = 31 * h + dpadBits
    h = 31 * h + if (menuPressed) 1 else 0
    for (i in 0..1) {
      h = 31 * h + if (stickPointer[i] != -1) 1 else 0
      h = 31 * h + stickPos[i].x.toRawBits()
      h = 31 * h + stickPos[i].y.toRawBits()
    }
    return h
  }

  private fun drawControl(canvas: Canvas, s: ControlSpec) {
    val p = preset
    when (s.id.kind) {
      ControlKind.STICK -> {
        val i = stickIndex(s.id)
        painter.draw(canvas, s, stickPointer[i] != -1, stickPos[i].x, stickPos[i].y, preset = p)
      }
      ControlKind.DPAD -> painter.draw(canvas, s, dpadBits != 0, dpad = dpadBits, preset = p)
      ControlKind.MENU -> painter.draw(canvas, s, menuPressed, preset = p)
      ControlKind.FAST -> painter.draw(canvas, s, fastForward, preset = p)
      ControlKind.MODE -> painter.draw(canvas, s, analog, preset = p)
      ControlKind.RECORD -> painter.draw(canvas, s, recording, pulse, preset = p)
      ControlKind.MIC -> painter.draw(canvas, s, micOn, preset = p)
      ControlKind.LIVE -> painter.draw(canvas, s, streaming, pulse, preset = p)
      ControlKind.HIDE -> painter.draw(canvas, s, tucked, preset = p)
      else -> painter.draw(canvas, s, s.id in held, preset = p)
    }
  }

  private fun drawEditBackdrop(canvas: Canvas) {
    canvas.drawColor(Color.argb(110, 0, 0, 0))
    editPaint.style = Paint.Style.STROKE
    editPaint.pathEffect = null
    editPaint.strokeWidth = 1f
    editPaint.color = Color.argb(30, 255, 255, 255)
    val step = height / 10f
    var x = width / 2f % step
    while (x < width) {
      canvas.drawLine(x, 0f, x, height.toFloat(), editPaint)
      x += step
    }
    var y = step
    while (y < height) {
      canvas.drawLine(0f, y, width.toFloat(), y, editPaint)
      y += step
    }
  }

  private fun drawSelection(canvas: Canvas, s: ControlSpec) {
    val b = s.radius * ControlPainter.reach(s.id.kind)
    box.set(s.cx - b, s.cy - b, s.cx + b, s.cy + b)
    editPaint.style = Paint.Style.STROKE
    editPaint.strokeWidth = 2f * density
    editPaint.pathEffect = dash
    editPaint.color = ACCENT
    canvas.drawRoundRect(box, 8f * density, 8f * density, editPaint)
    editPaint.pathEffect = null

    // The resize handle on the bottom-right corner, with a diagonal double arrow.
    val hr = handleRadius()
    editPaint.style = Paint.Style.FILL
    editPaint.color = ACCENT
    canvas.drawCircle(box.right, box.bottom, hr, editPaint)
    editPaint.style = Paint.Style.STROKE
    editPaint.strokeWidth = 2f * density
    editPaint.color = Color.WHITE
    canvas.drawCircle(box.right, box.bottom, hr, editPaint)
    val a = hr * 0.45f
    val hx = box.right
    val hy = box.bottom
    canvas.drawLine(hx - a, hy - a, hx + a, hy + a, editPaint)
    canvas.drawLine(hx + a, hy + a, hx + a * 0.1f, hy + a, editPaint)
    canvas.drawLine(hx + a, hy + a, hx + a, hy + a * 0.1f, editPaint)
    canvas.drawLine(hx - a, hy - a, hx - a * 0.1f, hy - a, editPaint)
    canvas.drawLine(hx - a, hy - a, hx - a, hy - a * 0.1f, editPaint)

    editPaint.style = Paint.Style.FILL
    editPaint.textSize = 14f * density
    editPaint.textAlign = Paint.Align.CENTER
    editPaint.color = Color.WHITE
    editPaint.setShadowLayer(3f * density, 0f, 1f * density, Color.BLACK)
    val title = if (s.visible) s.id.title else "${s.id.title} (hidden)"
    val ty = if (box.top - 8f * density > 20f * density) box.top - 8f * density else box.bottom + 22f * density
    canvas.drawText(title, s.cx, ty, editPaint)
    editPaint.clearShadowLayer()
  }

  private fun handleRadius() = max(14f * density, height * 0.03f)

  // =========================================================== touches

  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (layout == null) return false
    if (editing) {
      editTouch(event)
      invalidate()
    } else {
      if (event.actionMasked == MotionEvent.ACTION_DOWN && hit(event.x, event.y) == null) {
        // beside the controls: the page's only when its own bar or menu is to be used
        if (passTouches) return false
      }
      val before = shown()
      // each move at once, not gathered up till the next picture
      if (event.actionMasked == MotionEvent.ACTION_DOWN) requestUnbufferedDispatch(event)
      playTouch(event)
      if (shown() != before) {
        redrawWanted()
      }
    }
    return true
  }

  /* Playing: a look changed, drawn once the gate lets it (drawGate), tried
   * again each display frame till then. */
  private var wantedSince = 0L

  private fun redrawWanted() {
    if (wantedSince == 0L) {
      wantedSince = SystemClock.uptimeMillis()
    }
    tryRedraw()
  }

  private val retryRedraw = Runnable { tryRedraw() }

  private fun tryRedraw() {
    if (wantedSince == 0L) {
      return
    }
    removeCallbacks(retryRedraw)
    if (drawGate?.invoke(wantedSince) == false) {
      postOnAnimation(retryRedraw)
      return
    }
    wantedSince = 0L
    invalidate()
  }

  // ---------------------------------------------------------------- playing

  private fun playTouch(event: MotionEvent) {
    val index = event.actionIndex
    val pointer = event.getPointerId(index)
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> down(event.getX(index), event.getY(index), pointer)
      MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
        move(event.getX(i), event.getY(i), event.getPointerId(i))
      }
      MotionEvent.ACTION_POINTER_UP -> up(pointer)
      MotionEvent.ACTION_UP -> {
        up(pointer)
        releaseAll() // the last finger: nothing can still be held
      }
      MotionEvent.ACTION_CANCEL -> releaseAll()
    }
  }

  /** The control a touch at (x, y) lands on: the nearest in reach, by the share of its reach. */
  private fun hit(x: Float, y: Float): ControlId? {
    val l = layout ?: return null
    var best: ControlId? = null
    var bestScore = Float.MAX_VALUE
    for (s in l.controls.values) {
      if (off(s)) continue
      val reach = s.radius * ControlPainter.reach(s.id.kind)
      val score = hypot(x - s.cx, y - s.cy) / reach
      if (score <= 1f && score < bestScore) {
        best = s.id
        bestScore = score
      }
    }
    return best
  }

  private fun down(x: Float, y: Float, pointer: Int) {
    val id = hit(x, y)
    if (id == null) {
      if (onFreeFinger != null && freePointer == -1) {
        freePointer = pointer
        freeFinger(true, x, y)
      }
      return
    }
    when (id.kind) {
      ControlKind.MENU -> if (menuPointer == -1) {
        menuPointer = pointer
        menuPressed = true
      }
      ControlKind.STICK -> {
        val i = stickIndex(id)
        if (stickPointer[i] == -1) {
          stickPointer[i] = pointer
          landStick(i, x, y)
          moveStick(i, x, y)
        }
      }
      ControlKind.DPAD -> if (dpadPointer == -1) {
        dpadPointer = pointer
        moveDpad(x, y)
      }
      ControlKind.FAST -> if (fastPointer == -1) {
        fastPointer = pointer
        fastSince = SystemClock.uptimeMillis()
        fastWas = fastForward
        onFastForward?.invoke(true)
      }
      ControlKind.MODE -> analog = !analog
      ControlKind.HIDE -> tuck()
      ControlKind.CHEATS -> post { onCheatsButton?.invoke() }
      ControlKind.RECORD -> post { onRecordButton?.invoke() }
      ControlKind.MIC -> post { onMicButton?.invoke() }
      ControlKind.LIVE -> post { onLiveButton?.invoke() }
      ControlKind.FACE -> pressFaces(pointer, facesAt(x, y).ifEmpty { listOf(id) })
      else -> if (id !in held) press(id, pointer)
    }
  }

  /* The fast-forward button: the finger on it, since when, and how it was. */
  private var fastPointer = -1
  private var fastSince = 0L
  private var fastWas = false

  private fun fastUp() {
    fastPointer = -1
    if (fastWas || SystemClock.uptimeMillis() - fastSince > FAST_HOLD_MS) onFastForward?.invoke(false)
  }

  /**
   * The face buttons under a touch: one, or in retropad-fast-forward two
   * where the finger lies between neighbours (its a|b, x|y ... spots).
   */
  private fun facesAt(x: Float, y: Float): List<ControlId> {
    val l = layout ?: return emptyList()
    val near = l.controls.values.filter { it.id.kind == ControlKind.FACE && !off(it) }
      .map { it.id to hypot(x - it.cx, y - it.cy) / it.radius }
      .sortedBy { it.second }
    val first = near.firstOrNull() ?: return emptyList()
    val second = near.getOrNull(1)
    val both = l.preset == OverlayPreset.RETROPAD && second != null &&
      second.second < FACES_REACH && second.second - first.second < FACES_SHARED
    return when {
      both -> listOf(first.first, second!!.first)
      first.second <= ControlPainter.reach(ControlKind.FACE) -> listOf(first.first)
      else -> emptyList()
    }
  }

  /** The finger's face buttons are these now: the others it held let go. */
  private fun pressFaces(pointer: Int, ids: List<ControlId>) {
    held.entries.filter { it.value == pointer && it.key !in ids }.map { it.key }.forEach(::release)
    for (id in ids) if (id !in held) press(id, pointer)
  }

  private fun move(x: Float, y: Float, pointer: Int) {
    val l = layout ?: return
    if (pointer == freePointer) {
      freeFinger(false, x, y)
      return
    }
    if (pointer == menuPointer) {
      val s = l[ControlId.MENU]
      menuPressed = hypot(x - s.cx, y - s.cy) <= s.radius * ControlPainter.reach(ControlKind.MENU)
      return
    }
    for (i in 0..1) {
      if (stickPointer[i] == pointer) {
        moveStick(i, x, y)
        return
      }
    }
    if (pointer == dpadPointer) {
      moveDpad(x, y)
      return
    }
    val id = held.entries.firstOrNull { it.value == pointer }?.key ?: return
    if (id.kind == ControlKind.FACE && l.preset == OverlayPreset.RETROPAD) {
      val ids = facesAt(x, y)
      if (ids.isNotEmpty()) {
        pressFaces(pointer, ids)
        return
      }
      /* off them all: as RetroArch's, a finger down on one keeps it a while further */
      if (held.any { (k, p) -> p == pointer && hypot(x - l[k].cx, y - l[k].cy) <= l[k].radius * FACES_KEEP }) return
      held.entries.filter { it.value == pointer && it.key != id }.map { it.key }.forEach(::release)
    }
    val s = l[id]
    if (hypot(x - s.cx, y - s.cy) <= s.radius * ControlPainter.reach(id.kind)) {
      return
    }
    // Sliding off a button releases it; onto another free one presses that (A to B and so on).
    release(id)
    val next = hit(x, y) ?: return
    if (next.kind != ControlKind.STICK && next.kind != ControlKind.DPAD && next.kind != ControlKind.MENU &&
      next.kind != ControlKind.FAST && next.kind != ControlKind.HIDE && next.kind != ControlKind.CHEATS && next.kind != ControlKind.MODE &&
      next.kind != ControlKind.RECORD && next.kind != ControlKind.MIC && next.kind != ControlKind.LIVE && next !in held
    ) {
      press(next, pointer)
    }
  }

  private fun up(pointer: Int) {
    if (pointer == freePointer) freeLifted()
    if (pointer == menuPointer) {
      if (menuPressed) {
        onMenuButtonTapped?.invoke()
      }
      menuPressed = false
      menuPointer = -1
    }
    for (i in 0..1) {
      if (stickPointer[i] == pointer) {
        releaseStick(i)
      }
    }
    if (pointer == dpadPointer) {
      dpadPointer = -1
      setDpad(0)
    }
    if (pointer == fastPointer) fastUp()
    held.entries.filter { it.value == pointer }.map { it.key }.forEach(::release)
  }

  private fun releaseAll() {
    freeLifted()
    menuPressed = false
    menuPointer = -1
    for (i in 0..1) {
      if (stickPointer[i] != -1) releaseStick(i)
    }
    dpadPointer = -1
    setDpad(0)
    if (fastPointer != -1) fastUp()
    held.keys.toList().forEach(::release)
  }

  fun resetAllInputs() {
    releaseAll()
    invalidate()
  }

  override fun onDetachedFromWindow() {
    removeCallbacks(beating)
    removeCallbacks(turnDpad)
    removeCallbacks(turnStick)
    removeCallbacks(retryRedraw)
    wantedSince = 0L
    resetAllInputs()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      nodes.values.forEach { it.discardDisplayList() }
    }
    nodes.clear()
    looks.clear()
    super.onDetachedFromWindow()
  }

  override fun onVisibilityChanged(changedView: View, visibility: Int) {
    super.onVisibilityChanged(changedView, visibility)
    if (changedView === this && visibility != VISIBLE) {
      resetAllInputs()
    }
  }

  private fun press(id: ControlId, pointer: Int) {
    held[id] = pointer
    buttonOf(id)?.let { listener?.onButtonPressed(it) }
  }

  private fun release(id: ControlId) {
    if (held.remove(id) != null) {
      buttonOf(id)?.let { listener?.onButtonReleased(it) }
    }
  }

  /**
   * What the thumb's moves are measured from. Landing about the middle, it is right there: nobody hits
   * the middle exactly, and what they are off isn't a push. Landing further out, it is a push that way.
   */
  private fun throwOf(i: Int) = if (i == 0) stickSteer.tune.travel / 100f else STICK_THROW

  private fun landStick(i: Int, x: Float, y: Float) {
    val s = layout?.get(if (i == 0) ControlId.LEFT_STICK else ControlId.RIGHT_STICK) ?: return
    val dx = x - s.cx
    val dy = y - s.cy
    val m = hypot(dx, dy)
    if (m <= s.radius * STICK_MIDDLE) {
      stickFrom[i].set(x, y)
      return
    }
    val push = minOf(m, s.radius * throwOf(i)) // a full one at most: turning back takes hold at once
    stickFrom[i].set(x - dx / m * push, y - dy / m * push)
  }

  private fun moveStick(i: Int, x: Float, y: Float) {
    val s = layout?.get(if (i == 0) ControlId.LEFT_STICK else ControlId.RIGHT_STICK) ?: return
    val from = stickFrom[i]
    val push = s.radius * throwOf(i)
    var dx = (x - from.x) / push
    var dy = (y - from.y) / push
    val m = hypot(dx, dy)
    if (m > 1f) {
      // past a full push: what it is measured from comes along, so turning back takes hold at once
      dx /= m
      dy /= m
      from.set(x - dx * push, y - dy * push)
    }
    if (i == 1 && m < STICK_DEAD_ZONE) {
      dx = 0f
      dy = 0f
    }
    stickPos[i].set(dx, dy)
    if (i == 0) steerStick() else listener?.onStickMoved(Stick.RIGHT, dx, dy)
  }

  private fun releaseStick(i: Int) {
    stickPointer[i] = -1
    stickPos[i].set(0f, 0f)
    if (i == 1) {
      listener?.onStickMoved(Stick.RIGHT, 0f, 0f)
      return
    }
    removeCallbacks(turnStick)
    stickSteer.reset()
    arrows(stickBits, 0)
    stickBits = 0
  }

  /* The D-pad's and the left stick's arrows, as the player set their sensitivity. */
  private val steerOptions = SteerOptions(context)
  private val dpadSteer = Steer(steerOptions.used(false))
  private val stickSteer = Steer(steerOptions.used(true))
  private var dpadAt = PointF()
  private val turnDpad = Runnable { steerDpad() }
  private val turnStick = Runnable { steerStick() }
  private var stickBits = 0

  /** The settings have changed. */
  fun retune() {
    resetAllInputs()
    dpadSteer.tune = steerOptions.used(false)
    stickSteer.tune = steerOptions.used(true)
  }

  /** The analog stands where the D-pad does, or in a layout without that button is the only one. */
  val usesAnalog: Boolean get() = place(ControlId.LEFT_STICK) != null && place(ControlId.DPAD) == null

  fun steerRadius(): Float = (layout?.controls?.get(ControlId.DPAD) ?: layout?.controls?.get(ControlId.LEFT_STICK))?.radius ?: (width * 0.2f)

  private fun moveDpad(x: Float, y: Float) {
    dpadAt.set(x, y)
    steerDpad()
  }

  private fun steerDpad() {
    removeCallbacks(turnDpad)
    val s = layout?.get(ControlId.DPAD) ?: return
    val was = dpadBits
    setDpad(dpadSteer.step((dpadAt.x - s.cx) / s.radius, (dpadAt.y - s.cy) / s.radius, fourWays, SystemClock.uptimeMillis()))
    if (dpadBits != was) redrawWanted()
    if (dpadSteer.waiting) postDelayed(turnDpad, 8)
  }

  private fun steerStick() {
    removeCallbacks(turnStick)
    val k = stickSteer.tune.travel / 100f
    val now = stickSteer.step(stickPos[0].x * k, stickPos[0].y * k, fourWays, SystemClock.uptimeMillis())
    arrows(stickBits, now)
    stickBits = now
    if (stickSteer.waiting) postDelayed(turnStick, 8)
  }

  private fun setDpad(bits: Int) {
    if (bits == 0) {
      removeCallbacks(turnDpad)
      dpadSteer.reset()
    }
    arrows(dpadBits, bits)
    dpadBits = bits
  }

  /** The old ones up first: never two that the thumb isn't on. */
  private fun arrows(was: Int, now: Int) {
    if (was == now) return
    for ((bit, button) in DPAD_BUTTONS) if (was and bit != 0 && now and bit == 0) listener?.onButtonReleased(button)
    for ((bit, button) in DPAD_BUTTONS) if (now and bit != 0 && was and bit == 0) listener?.onButtonPressed(button)
  }

  private fun stickIndex(id: ControlId) = if (id == ControlId.LEFT_STICK) 0 else 1

  private fun buttonOf(id: ControlId): Button? = when (id) {
    ControlId.A -> Button.A
    ControlId.B -> Button.B
    ControlId.X -> Button.X
    ControlId.Y -> Button.Y
    ControlId.WHITE -> Button.WHITE
    ControlId.BLACK -> Button.BLACK
    ControlId.BACK -> Button.BACK
    ControlId.START -> Button.START
    ControlId.LEFT_TRIGGER -> Button.LEFT_TRIGGER
    ControlId.RIGHT_TRIGGER -> Button.RIGHT_TRIGGER
    ControlId.LEFT_STICK_CLICK -> Button.LEFT_STICK_BUTTON
    ControlId.RIGHT_STICK_CLICK -> Button.RIGHT_STICK_BUTTON
    else -> null
  }

  // ---------------------------------------------------------------- editing

  private fun editTouch(event: MotionEvent) {
    val l = layout ?: return
    val index = event.actionIndex
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        val x = event.getX(index)
        val y = event.getY(index)
        dragPointer = event.getPointerId(index)
        val sel = selected
        if (sel != null && onHandle(l[sel], x, y)) {
          dragMode = Drag.RESIZE
          return
        }
        val id = editHit(x, y)
        select(id)
        if (id != null) {
          dragMode = Drag.MOVE
          dragOffset.set(l[id].cx - x, l[id].cy - y)
        } else {
          dragMode = Drag.NONE
        }
      }
      MotionEvent.ACTION_POINTER_DOWN -> {
        val sel = selected ?: return
        if (event.pointerCount == 2) {
          pinchStart = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
          pinchStartRadius = l[sel].radius
          dragMode = Drag.PINCH
        }
      }
      MotionEvent.ACTION_MOVE -> {
        val sel = selected ?: return
        val s = l[sel]
        when (dragMode) {
          Drag.MOVE -> {
            val i = event.findPointerIndex(dragPointer)
            if (i < 0) return
            s.cx = (event.getX(i) + dragOffset.x).coerceIn(0f, width.toFloat())
            s.cy = (event.getY(i) + dragOffset.y).coerceIn(0f, height.toFloat())
            onLayoutChanged?.invoke()
          }
          Drag.RESIZE -> {
            val i = event.findPointerIndex(dragPointer)
            if (i < 0) return
            val b = max(abs(event.getX(i) - s.cx), abs(event.getY(i) - s.cy))
            setRadius(s, b / ControlPainter.reach(s.id.kind))
          }
          Drag.PINCH -> if (event.pointerCount >= 2 && pinchStart > 0f) {
            val d = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
            setRadius(s, pinchStartRadius * d / pinchStart)
          }
          Drag.NONE -> {}
        }
      }
      MotionEvent.ACTION_POINTER_UP -> if (dragMode == Drag.PINCH) {
        dragMode = Drag.NONE
      }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
        dragMode = Drag.NONE
        dragPointer = -1
      }
    }
  }

  /* Editing reaches hidden controls too, so they can be shown again. */
  private fun editHit(x: Float, y: Float): ControlId? {
    val l = layout ?: return null
    var best: ControlId? = null
    var bestScore = Float.MAX_VALUE
    for (s in l.controls.values) {
      if (otherMode(s)) continue
      val reach = s.radius * ControlPainter.reach(s.id.kind)
      val score = max(abs(x - s.cx), abs(y - s.cy)) / reach
      if (score <= 1f && score < bestScore) {
        best = s.id
        bestScore = score
      }
    }
    return best
  }

  private fun onHandle(s: ControlSpec, x: Float, y: Float): Boolean {
    val b = s.radius * ControlPainter.reach(s.id.kind)
    return hypot(x - (s.cx + b), y - (s.cy + b)) <= handleRadius() * 1.6f
  }

  private fun setRadius(s: ControlSpec, r: Float) {
    s.radius = r.coerceIn(OverlayStore.minRadius(height.toFloat()), OverlayStore.maxRadius(height.toFloat()))
    onLayoutChanged?.invoke()
  }

  private fun select(id: ControlId?) {
    if (selected != id) {
      selected = id
      onSelectionChanged?.invoke(id)
    }
  }

  /** The control being edited, or null. */
  fun selectedControl(): ControlId? = selected

  /**
   * The selected control's size against its default, in percent; none
   * selected, every control's if they share one, else null (they differ).
   */
  fun scalePercent(): Int? {
    val l = layout ?: return null
    val d = defaults ?: return null
    fun percent(id: ControlId) = (l[id].radius / d[id].radius * 100f).roundToInt()
    val id = selected
    if (id != null) {
      return percent(id)
    }
    return l.controls.keys.map(::percent).distinct().singleOrNull()
  }

  fun isSelectedVisible(): Boolean = selected?.let { layout?.get(it)?.visible } ?: true

  /** Grows or shrinks the selected control (none selected: every control, each in place). */
  fun resize(factor: Float) {
    val l = layout ?: return
    val targets = selected?.let { listOf(l[it]) } ?: l.controls.values
    for (s in targets) {
      setRadius(s, s.radius * factor)
    }
    invalidate()
  }

  /** Hides the selected control, or shows it again (the jewel always stays: it opens the menu). */
  fun toggleSelectedVisible() {
    val l = layout ?: return
    val id = selected ?: return
    if (id == ControlId.MENU) return
    l[id].visible = !l[id].visible
    onLayoutChanged?.invoke()
    invalidate()
  }

  /**
   * The selected control's opacity in percent; none selected, every
   * control's if they share one, else null (they differ).
   */
  fun opacityPercent(): Int? {
    val l = layout ?: return null
    val id = selected
    if (id != null) {
      return (l[id].opacity * 100f).roundToInt()
    }
    val all = l.controls.values.map { (it.opacity * 100f).roundToInt() }.distinct()
    return all.singleOrNull()
  }

  /** Makes the selected control (none selected: every control) more or less see-through. */
  fun changeOpacity(delta: Float) {
    val l = layout ?: return
    val targets = selected?.let { listOf(l[it]) } ?: l.controls.values
    for (s in targets) {
      // In whole steps, so the controls changed together stay equal.
      val v = ((s.opacity + delta) * 10f).roundToInt() / 10f
      s.opacity = v.coerceIn(OverlayStore.MIN_OPACITY, 1f)
    }
    onLayoutChanged?.invoke()
    invalidate()
  }

  /** Keeps the layout for the next game and the next edit. */
  fun saveLayout() {
    pairSticks()
    val l = layout ?: return
    OverlayStore.save(context, l, width.toFloat(), height.toFloat())
  }

  /** The default layout (kept once saved). */
  fun resetLayout() {
    if (width == 0 || height == 0) return
    layout = OverlayStore.defaults(width.toFloat(), height.toFloat(), preset)
    select(null)
    onLayoutChanged?.invoke()
    invalidate()
  }

  /** Where the controls are on the screen (for the tests). */
  fun places(): String {
    val at = IntArray(2).also(::getLocationOnScreen)
    return layout?.controls?.values?.filter { it.visible }?.joinToString(" ") {
      "${it.id}=${(it.cx + at[0]).roundToInt()},${(it.cy + at[1]).roundToInt()}"
    }.orEmpty()
  }

  /** Drops unsaved edits. */
  fun reloadLayout() {
    if (width == 0 || height == 0) return
    layout = OverlayStore.load(context, width.toFloat(), height.toFloat())
    select(null)
    onLayoutChanged?.invoke()
    invalidate()
  }

  companion object {
    private const val STICK_DEAD_ZONE = 0.15f
    /** How far the thumb goes for a full push (the left stick's is set by the player), and how large the middle is, in the stick's radii. */
    private const val STICK_THROW = 0.5f
    const val STICK_MIDDLE = 0.4f
    /** The record button's beat, and how often it is drawn. */
    private const val BEAT_MS = 1400L
    private const val BEAT_STEP_MS = 80L
    /** Longer on the fast-forward button: it was held, not tapped. */
    private const val FAST_HOLD_MS = 400L
    /** Two face buttons at once: the farther one's distance (in radii), and how evenly the finger lies. */
    private const val FACES_REACH = 1.5f
    private const val FACES_SHARED = 0.3f
    private const val FACES_KEEP = 1.7f
    private val ACCENT = 0xFF8BC34A.toInt()
    private val DPAD_BUTTONS = listOf(
      ControlPainter.DPAD_UP to Button.DPAD_UP,
      ControlPainter.DPAD_DOWN to Button.DPAD_DOWN,
      ControlPainter.DPAD_LEFT to Button.DPAD_LEFT,
      ControlPainter.DPAD_RIGHT to Button.DPAD_RIGHT,
    )
  }
}
