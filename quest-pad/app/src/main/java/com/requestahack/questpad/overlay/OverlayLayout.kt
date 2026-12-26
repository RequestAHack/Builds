// From hakuX Cheats (based on hakuX, https://github.com/rfandango/hakuX), changed for Quest Pad.
// GPL-3.0-or-later.
package com.requestahack.questpad.overlay

import android.content.Context
import org.json.JSONObject
import java.io.File

/** How a control is drawn and how it takes touches. */
enum class ControlKind { FACE, GEM, PILL, STICK, DPAD, TRIGGER, CLICK, MENU, FAST, HIDE, CHEATS, MODE, RECORD, MIC, LIVE }

/**
 * The overlay's looks and arrangements, each with a layout of its own:
 * retropad-fast-forward, after RetroArch's overlay preset of that name, flat,
 * with its fast-forward and hide buttons; duke, the original Xbox controller.
 */
enum class OverlayPreset(val title: String, val file: String) {
  RETROPAD("retropad-fast-forward", "overlay_layout_retropad.json"),
  DUKE("duke", "overlay_layout.json"),
  /** The Duke's look with a player's own places: the left stick further in, the face buttons a diamond. */
  DUKE_CUSTOM("duke-custom", "overlay_layout_duke_custom.json"),
}

/** The on-screen controller's controls, laid out like the original Xbox controller (the "Duke"). */
enum class ControlId(val kind: ControlKind, val label: String, val title: String) {
  A(ControlKind.FACE, "A", "A button"),
  B(ControlKind.FACE, "B", "B button"),
  X(ControlKind.FACE, "X", "X button"),
  Y(ControlKind.FACE, "Y", "Y button"),
  WHITE(ControlKind.GEM, "L", "L button"),
  BLACK(ControlKind.GEM, "R", "R button"),
  BACK(ControlKind.PILL, "MAP", "Map (Select)"),
  START(ControlKind.PILL, "START", "Start"),
  LEFT_TRIGGER(ControlKind.TRIGGER, "L2", "L2 button"),
  RIGHT_TRIGGER(ControlKind.TRIGGER, "R2", "R2 button"),
  LEFT_STICK(ControlKind.STICK, "", "Left stick"),
  RIGHT_STICK(ControlKind.STICK, "", "Right stick"),
  LEFT_STICK_CLICK(ControlKind.CLICK, "LS", "Left stick click"),
  RIGHT_STICK_CLICK(ControlKind.CLICK, "RS", "Right stick click"),
  DPAD(ControlKind.DPAD, "", "D-pad"),
  MENU(ControlKind.MENU, "", "Menu"),
  FAST_FORWARD(ControlKind.FAST, "", "Fast-forward"),
  /** The controls away and back (RetroArch's overlay_next to its hidden overlay). */
  HIDE(ControlKind.HIDE, "", "Hide controls"),
  /** The Cheats menu, where it was left. */
  CHEATS(ControlKind.CHEATS, "", "Cheats shortcut"),
  /** The D-pad becomes an analog stick in the same place, and back. */
  MODE(ControlKind.MODE, "", "D-pad / analog"),
  RECORD(ControlKind.RECORD, "", "Record video"),
  MIC(ControlKind.MIC, "", "Microphone"),
  LIVE(ControlKind.LIVE, "", "Go live"),
}

/**
 * One control's place on screen, in pixels of the overlay; radius is its
 * size, opacity how much of the game it hides (0.1-1).
 */
class ControlSpec(
  val id: ControlId,
  var cx: Float,
  var cy: Float,
  var radius: Float,
  var visible: Boolean = true,
  var opacity: Float = OverlayStore.DEFAULT_OPACITY,
) {
  fun copy() = ControlSpec(id, cx, cy, radius, visible, opacity)
}

/** All the preset's controls. */
class OverlayLayout(val controls: MutableMap<ControlId, ControlSpec>, val preset: OverlayPreset) {
  operator fun get(id: ControlId): ControlSpec = controls.getValue(id)
  fun copy() = OverlayLayout(controls.mapValuesTo(LinkedHashMap()) { it.value.copy() }, preset)
}

/**
 * The layout the user made, kept as a file in the app's storage so the
 * settings (main process) and the game (the core's process) read the same
 * one: positions as fractions of the overlay's width and height, sizes as
 * fractions of its height. Missing: the defaults for the screen at hand.
 */
object OverlayStore {
  private const val PRESET_FILE = "overlay_preset"
  /** Half see-through: the game stays visible under the controls. */
  const val DEFAULT_OPACITY = 0.5f

  /** The preset chosen (a file, as the layouts: both processes read it). */
  fun preset(context: Context): OverlayPreset {
    val name = runCatching { File(context.filesDir, PRESET_FILE).readText().trim() }.getOrNull()
    return OverlayPreset.entries.firstOrNull { it.title == name } ?: OverlayPreset.RETROPAD
  }

  fun setPreset(context: Context, preset: OverlayPreset) {
    File(context.filesDir, PRESET_FILE).writeText(preset.title)
  }

  fun load(context: Context, w: Float, h: Float, preset: OverlayPreset = preset(context)): OverlayLayout {
    val layout = defaults(w, h, preset)
    val file = File(context.filesDir, name(preset, w, h))
    if (!file.isFile) {
      return layout
    }
    try {
      val root = JSONObject(file.readText())
      val controls = root.optJSONObject("controls") ?: return layout
      // kept by a version without the record button: upright, the small ones have moved together for it
      val before = h > w && !controls.has(ControlId.RECORD.name)
      for (id in ControlId.entries) {
        val c = controls.optJSONObject(id.name) ?: continue
        val spec = layout.controls[id] ?: continue
        val was = when (id) {
          ControlId.CHEATS -> 0.22
          ControlId.MODE -> 0.5
          ControlId.HIDE -> 0.78
          else -> -1.0
        }
        if (before && was > 0 && kotlin.math.abs(c.optDouble("x") - was) < 0.02) {
          c.remove("x")
          c.remove("y")
        }
        spec.cx = (c.optDouble("x", (spec.cx / w).toDouble()).toFloat() * w).coerceIn(0f, w)
        spec.cy = (c.optDouble("y", (spec.cy / h).toDouble()).toFloat() * h).coerceIn(0f, h)
        spec.radius = (c.optDouble("r", (spec.radius / h).toDouble()).toFloat() * h).coerceIn(minRadius(h), maxRadius(h))
        spec.visible = id == ControlId.MENU || c.optBoolean("v", true)
        spec.opacity = c.optDouble("o", spec.opacity.toDouble()).toFloat().coerceIn(MIN_OPACITY, 1f)
      }
    } catch (_: Exception) {
      return defaults(w, h, preset)
    }
    return layout
  }

  fun save(context: Context, layout: OverlayLayout, w: Float, h: Float) {
    val controls = JSONObject()
    for ((id, spec) in layout.controls) {
      controls.put(id.name, JSONObject().apply {
        put("x", (spec.cx / w).toDouble())
        put("y", (spec.cy / h).toDouble())
        put("r", (spec.radius / h).toDouble())
        put("v", spec.visible)
        put("o", spec.opacity.toDouble())
      })
    }
    val root = JSONObject().apply {
      put("version", 2)
      put("controls", controls)
    }
    val file = File(context.filesDir, name(layout.preset, w, h))
    val tmp = File(context.filesDir, "${file.name}.tmp")
    tmp.writeText(root.toString())
    tmp.renameTo(file)
  }

  /** Every preset's layout and which is chosen, as one text to keep: another phone's, or after a reinstall. */
  fun export(context: Context): String = JSONObject().apply {
    put("hakux_controls", 1)
    put("preset", preset(context).title)
    for (p in OverlayPreset.entries) {
      val f = File(context.filesDir, p.file)
      if (f.isFile) runCatching { put(p.title, JSONObject(f.readText())) }
      val t = File(context.filesDir, "tall_${p.file}")
      if (t.isFile) runCatching { put("${p.title} upright", JSONObject(t.readText())) }
    }
  }.toString(1)

  /** The layouts in such a text, in place of these (one it doesn't have stays); false: it isn't one. */
  fun import(context: Context, text: String): Boolean {
    val root = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.has("hakux_controls") } ?: return false
    for (p in OverlayPreset.entries) {
      root.optJSONObject(p.title)?.let { File(context.filesDir, p.file).writeText(it.toString()) }
      root.optJSONObject("${p.title} upright")?.let { File(context.filesDir, "tall_${p.file}").writeText(it.toString()) }
    }
    OverlayPreset.entries.firstOrNull { it.title == root.optString("preset") }?.let { setPreset(context, it) }
    return true
  }

  /** Upright and on its side the screen has a layout each. */
  private fun name(p: OverlayPreset, w: Float, h: Float) = if (h > w) "tall_${p.file}" else p.file

  const val MIN_OPACITY = 0.1f
  fun minRadius(h: Float) = h * 0.015f
  fun maxRadius(h: Float) = h * 0.35f

  fun defaults(w: Float, h: Float, preset: OverlayPreset): OverlayLayout = if (h > w) tall(w, h, preset) else when (preset) {
    OverlayPreset.DUKE -> duke(w, h)
    OverlayPreset.DUKE_CUSTOM -> dukeCustom(w, h)
    OverlayPreset.RETROPAD -> retropad(w, h)
  }

  /** Upright: the game on top (its picture is 4:3), the controls below it. */
  private fun tall(w: Float, h: Float, preset: OverlayPreset): OverlayLayout {
    val c = LinkedHashMap<ControlId, ControlSpec>()
    val top = w * 0.75f
    val room = h - top
    val u = minOf(w, room / 1.15f)
    fun put(id: ControlId, x: Float, y: Float, r: Float, shown: Boolean = true) {
      c[id] = ControlSpec(id, x, y, r, shown, 0.8f)
    }
    val cy = h - u * 0.36f
    val fx = w - u * 0.24f
    val d = u * 0.14f
    put(ControlId.A, fx + d, cy, u * 0.082f)
    put(ControlId.B, fx, cy + d, u * 0.082f)
    put(ControlId.X, fx, cy - d, u * 0.082f)
    put(ControlId.Y, fx - d, cy, u * 0.082f)
    put(ControlId.DPAD, u * 0.24f, cy, u * 0.2f)
    put(ControlId.LEFT_STICK, u * 0.24f, cy, u * 0.2f)
    put(ControlId.RIGHT_STICK, w / 2, cy, u * 0.1f, false)
    val row = cy - u * 0.33f
    put(ControlId.WHITE, u * 0.12f, row, u * 0.07f)
    put(ControlId.LEFT_TRIGGER, u * 0.3f, row, u * 0.07f)
    put(ControlId.RIGHT_TRIGGER, w - u * 0.3f, row, u * 0.07f)
    put(ControlId.BLACK, w - u * 0.12f, row, u * 0.07f)
    put(ControlId.BACK, w / 2 - u * 0.11f, h - u * 0.08f, u * 0.055f)
    put(ControlId.START, w / 2 + u * 0.11f, h - u * 0.08f, u * 0.055f)
    put(ControlId.LEFT_STICK_CLICK, u * 0.24f, h - u * 0.08f, u * 0.04f, false)
    put(ControlId.RIGHT_STICK_CLICK, w - u * 0.24f, h - u * 0.08f, u * 0.04f, false)
    val y = maxOf(top + u * 0.07f, row - u * 0.2f)
    put(ControlId.FAST_FORWARD, u * 0.08f, y, u * 0.05f)
    put(ControlId.CHEATS, u * 0.2f, y, u * 0.05f)
    put(ControlId.MODE, w / 2 - u * 0.18f, y, u * 0.05f)
    put(ControlId.RECORD, w / 2 - u * 0.06f, y, u * 0.05f)
    put(ControlId.MIC, w / 2 + u * 0.06f, y, u * 0.05f)
    put(ControlId.LIVE, w / 2 + u * 0.18f, y, u * 0.05f)
    put(ControlId.HIDE, w - u * 0.2f, y, u * 0.05f)
    put(ControlId.MENU, w - u * 0.08f, y, u * 0.05f)
    return OverlayLayout(c, preset)
  }

  /** Measured on a 2340 by 1080 screen; on others the sides keep to their edges. */
  private fun dukeCustom(w: Float, h: Float): OverlayLayout {
    val c = duke(w, h).controls
    val u = h / 1080f
    for (spec in c.values) spec.visible = false
    fun put(id: ControlId, x: Float, y: Float) = c.getValue(id).run {
      cx = when {
        x < 800f -> x * u
        x > 1540f -> w - (2340f - x) * u
        else -> w / 2 + (x - 1170f) * u
      }
      cy = y * u
      visible = true
    }
    put(ControlId.MENU, 340.5f, 48f)
    put(ControlId.LEFT_TRIGGER, 424f, 424f)
    put(ControlId.RIGHT_TRIGGER, 1991.5f, 431.5f)
    put(ControlId.LEFT_STICK, 635.5f, 628f)
    put(ControlId.RIGHT_STICK, 130.5f, 484f)
    put(ControlId.Y, 1823f, 610f)
    put(ControlId.X, 1690.5f, 743f)
    put(ControlId.A, 1967f, 727f)
    put(ControlId.B, 1832.5f, 871.5f)
    put(ControlId.BACK, 1061f, 976.5f)
    put(ControlId.START, 1280f, 976f)
    return OverlayLayout(c, OverlayPreset.DUKE_CUSTOM)
  }

  /**
   * RetroArch's flat retropad-fast-forward, its landscape overlay with the
   * left stick: that one's places, given for a 16:9 screen, measured from
   * the near edge so that a longer screen only widens the middle. Its L2 and
   * R2 are the triggers, L and R white and black, and the D-pad and the right
   * stick, which it has no room for or no need of, stand inside the stick
   * and the face buttons.
   */
  private fun retropad(w: Float, h: Float): OverlayLayout {
    val c = LinkedHashMap<ControlId, ControlSpec>()
    val wide = minOf(w, h * 16f / 9f)
    fun put(id: ControlId, x: Float, y: Float, r: Float) {
      val cx = when {
        x < 0.4f -> x * wide
        x > 0.6f -> w - (1f - x) * wide
        else -> w / 2f + (x - 0.5f) * wide
      }
      c[id] = ControlSpec(id, cx, y * h, r * wide * 9f / 16f, opacity = 0.7f) // smaller on a 4:3 screen
    }
    val face = 0.0889f
    // RetroArch's own places for the letters, and the D-pad where the stick was
    put(ControlId.B, 0.85f, 0.9f, face)
    put(ControlId.A, 0.925f, 0.77f, face)
    put(ControlId.Y, 0.775f, 0.77f, face)
    put(ControlId.X, 0.85f, 0.64f, face)
    put(ControlId.LEFT_STICK, 0.13f, 0.75f, 0.17f)
    put(ControlId.DPAD, 0.13f, 0.75f, 0.17f)
    put(ControlId.RIGHT_STICK, 0.652f, 0.77f, 0.115f)
    put(ControlId.BACK, 0.45f, 0.95f, 0.042f)
    put(ControlId.START, 0.55f, 0.95f, 0.042f)
    put(ControlId.LEFT_TRIGGER, 0.055f, 0.2f, 0.082f)
    put(ControlId.RIGHT_TRIGGER, 0.945f, 0.2f, 0.082f)
    put(ControlId.WHITE, 0.055f, 0.4f, 0.082f)
    put(ControlId.BLACK, 0.945f, 0.4f, 0.082f)
    put(ControlId.LEFT_STICK_CLICK, 0.235f, 0.93f, 0.045f)
    put(ControlId.RIGHT_STICK_CLICK, 0.747f, 0.945f, 0.045f)
    val small = 0.0463f
    put(ControlId.FAST_FORWARD, 0.03f, 0.055f, small)
    put(ControlId.CHEATS, 0.095f, 0.055f, small)
    put(ControlId.MODE, 0.16f, 0.055f, small)
    put(ControlId.RECORD, 0.225f, 0.055f, small)
    put(ControlId.MIC, 0.29f, 0.055f, small)
    put(ControlId.LIVE, 0.355f, 0.055f, small)
    put(ControlId.MENU, 0.9f, 0.055f, small)
    put(ControlId.HIDE, 0.97f, 0.055f, small)
    // a quest has no use for these; the editor can show them
    for (id in listOf(ControlId.RIGHT_STICK, ControlId.LEFT_STICK_CLICK, ControlId.RIGHT_STICK_CLICK)) {
      c.getValue(id).visible = false
    }
    return OverlayLayout(c, OverlayPreset.RETROPAD)
  }

  /**
   * The Duke's arrangement on a landscape screen: left stick up and left with
   * the D-pad below and inside it; the face buttons in two offset columns
   * (Y over X, B over A, the right column half a row lower) with white and
   * black above them; the right stick below and inside them; back, the jewel
   * (the menu) and start at the bottom centre; the triggers in the top corners.
   */
  private fun duke(w: Float, h: Float): OverlayLayout {
    val c = LinkedHashMap<ControlId, ControlSpec>()
    fun put(id: ControlId, x: Float, y: Float, r: Float) {
      c[id] = ControlSpec(id, x, y, r)
    }
    val face = h * 0.072f
    val sx = face * 2.15f
    val sy = face * 2.3f
    val fx = w - h * 0.27f
    val fy = h * 0.47f
    put(ControlId.Y, fx - sx / 2, fy - sy * 0.75f, face)
    put(ControlId.X, fx - sx / 2, fy + sy * 0.25f, face)
    put(ControlId.B, fx + sx / 2, fy - sy * 0.25f, face)
    put(ControlId.A, fx + sx / 2, fy + sy * 0.75f, face)
    val gem = h * 0.05f
    put(ControlId.WHITE, fx - sx * 0.05f, fy - sy * 1.55f, gem)
    put(ControlId.BLACK, fx + sx * 0.95f, fy - sy * 1.15f, gem)

    put(ControlId.LEFT_STICK, h * 0.27f, h * 0.43f, h * 0.135f)
    put(ControlId.DPAD, h * 0.58f, h * 0.78f, h * 0.125f)
    put(ControlId.RIGHT_STICK, w - h * 0.58f, h * 0.78f, h * 0.125f)
    put(ControlId.LEFT_STICK_CLICK, h * 0.10f, h * 0.72f, h * 0.045f)
    put(ControlId.RIGHT_STICK_CLICK, w - h * 0.33f, h * 0.92f, h * 0.045f)

    val pill = h * 0.05f
    put(ControlId.MENU, w / 2, h * 0.86f, h * 0.06f)
    put(ControlId.BACK, w / 2 - h * 0.2f, h * 0.9f, pill)
    put(ControlId.START, w / 2 + h * 0.2f, h * 0.9f, pill)

    put(ControlId.LEFT_TRIGGER, h * 0.12f, h * 0.12f, h * 0.075f)
    put(ControlId.RIGHT_TRIGGER, w - h * 0.12f, h * 0.12f, h * 0.075f)
    /* off until the editor shows it: this one is the real controller's look */
    put(ControlId.FAST_FORWARD, w * 0.62f, h * 0.06f, h * 0.045f)
    c.getValue(ControlId.FAST_FORWARD).visible = false
    put(ControlId.CHEATS, w * 0.56f, h * 0.06f, h * 0.045f)
    c.getValue(ControlId.CHEATS).visible = false
    put(ControlId.RECORD, w * 0.5f, h * 0.06f, h * 0.045f)
    c.getValue(ControlId.RECORD).visible = false
    put(ControlId.MIC, w * 0.44f, h * 0.06f, h * 0.045f)
    c.getValue(ControlId.MIC).visible = false
    put(ControlId.LIVE, w * 0.38f, h * 0.06f, h * 0.045f)
    c.getValue(ControlId.LIVE).visible = false
    return OverlayLayout(c, OverlayPreset.DUKE)
  }
}
