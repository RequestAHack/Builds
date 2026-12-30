// Part of Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad

import android.content.Context
import com.requestahack.questpad.cheats.MenuPage
import com.requestahack.questpad.cheats.MenuRow
import com.requestahack.questpad.cheats.RetroMenu

/** What a finger beside the controls does to the quest's mouse. */
enum class MouseWay(val title: String, val what: String) {
  OFF("Off", "Touches beside the buttons do nothing."),
  FINGER("Follow Finger", "The pointer goes where you touch the game."),
  DRAG("Drag", "Like a laptop's touchpad: slide anywhere beside the buttons, and the pointer moves as much. Your finger needn't cover it."),
  CLICK("Touch and Click", "Every touch also clicks, except in the inventory. In most quests a click stops the game and opens the engine's menu."),
}

/** Where the pointer is to the finger that it follows; in shares of the game's picture, which is 320 by 240. */
enum class MouseSpot(val title: String, val left: Float, val up: Float) {
  CENTER("Centered", 8 / 320f, 8 / 240f), // a quest draws a tile of 16 from the pointer on
  ABOVE("Above Finger", 8 / 320f, 32 / 240f),
  EXACT("Exact Point", 0f, 0f),
}

/**
 * The mouse for the few quests that use it, such as the Sprite of Panoply of Calatia: moved by a finger, the
 * other fingers staying on the pad, and never clicked. On or off is kept for each quest, the rest for all.
 */
class TouchMouse(
  context: Context, private val pad: OnScreenController, private val quest: () -> String,
  private val send: (String, Map<String, Any>) -> Unit, private val changed: () -> Unit,
) {
  private val prefs = context.getSharedPreferences("mouse", Context.MODE_PRIVATE)
  private val old = context.getSharedPreferences("touch", Context.MODE_PRIVATE) // up to 1.9: only on or off, and it clicked

  var way: MouseWay
    get() = MouseWay.entries.firstOrNull { it.name == prefs.getString("way " + quest(), null) }
      ?: if (old.getBoolean(quest(), false)) MouseWay.CLICK else MouseWay.OFF
    set(v) {
      prefs.edit().putString("way " + quest(), v.name).apply()
      use()
      changed()
    }

  private var spot: MouseSpot
    get() = MouseSpot.entries.firstOrNull { it.name == prefs.getString("spot", null) } ?: MouseSpot.CENTER
    set(v) = prefs.edit().putString("spot", v.name).apply()

  /** Drag: how far the pointer goes for the finger's way, in percent. */
  private var speed: Int
    get() = prefs.getInt("speed", 150)
    set(v) = prefs.edit().putInt("speed", v.coerceIn(SPEEDS)).apply()

  /** The inventory is there at once, and gone at once. */
  var instant: Boolean
    get() = prefs.getBoolean("instant", true)
    private set(v) {
      prefs.edit().putBoolean("instant", v).apply()
      changed()
    }

  /** In the inventory a touch puts the cursor on an item. */
  var items: Boolean
    get() = prefs.getBoolean("items", true)
    private set(v) {
      prefs.edit().putBoolean("items", v).apply()
      use()
      changed()
    }

  private var lastX = 0f
  private var lastY = 0f
  // what the page wasn't told yet: once for each picture is enough
  private var toX = 0f
  private var toY = 0f
  private var waiting = false
  private val tell = Runnable {
    waiting = false
    if (way == MouseWay.FINGER) spot.let { send("mouse", mapOf("x" to toX.toDouble(), "y" to toY.toDouble(), "left" to it.left.toDouble(), "up" to it.up.toDouble())) }
    else send("mouse", mapOf("dx" to toX.toDouble(), "dy" to toY.toDouble()))
    toX = 0f
    toY = 0f
  }

  /** The quest or the setting is another one: the pad hands its free fingers over, or keeps them. */
  fun use() {
    pad.onFreeFinger = if (way == MouseWay.FINGER || way == MouseWay.DRAG || way == MouseWay.OFF && items) ::finger else null
  }

  private fun finger(landed: Boolean, x: Float, y: Float) {
    if (landed && items) send("pick", mapOf("x" to x.toDouble(), "y" to y.toDouble()))
    if (way == MouseWay.OFF) return
    if (way == MouseWay.FINGER) {
      toX = x
      toY = y
    } else if (!landed) {
      toX += (x - lastX) * speed / 100f
      toY += (y - lastY) * speed / 100f
    }
    lastX = x
    lastY = y
    if (waiting || way == MouseWay.DRAG && toX == 0f && toY == 0f) return
    waiting = true
    pad.postOnAnimation(tell)
  }

  fun root(menu: RetroMenu) = MenuPage("Touch") {
    fun set(change: () -> Unit) {
      change()
      menu.refresh()
    }
    val now = way
    fun <T : Enum<T>> next(all: List<T>, at: T, by: Int) = all[(at.ordinal + by).coerceIn(all.indices)]
    val flip = { set { items = !items } }
    val quick = { set { instant = !instant } }
    listOfNotNull(
      MenuRow("Instant Inventory", "START opens and closes it at once. Off: it slides, as in the original.", if (instant) "ON" else "OFF", step = { quick() }) { quick() },
      MenuRow("Touch Items in the Inventory", "Touch an item to choose it, and again to put it on B. A works as usual.", if (items) "ON" else "OFF", step = { flip() }) { flip() },
      MenuRow("Touch Mouse", now.what, now.title, step = { set { way = next(MouseWay.entries, now, it) } }) {
        menu.choose("Touch Mouse", MouseWay.entries.map { it.title }, now.ordinal) { set { way = MouseWay.entries[it] } }
      },
      if (now == MouseWay.FINGER) MenuRow("Pointer Position", "Where the pointer is to your finger.", spot.title,
        step = { set { spot = next(MouseSpot.entries, spot, it) } }) {
        menu.choose("Pointer Position", MouseSpot.entries.map { it.title }, spot.ordinal) { set { spot = MouseSpot.entries[it] } }
      } else null,
      if (now == MouseWay.DRAG) MenuRow("Drag Speed", "More: the pointer goes further for the same slide.", "$speed%",
        step = { set { speed += it * 25 } }) {
        menu.choose("Drag Speed", SPEEDS.step(25).map { "$it%" }, (speed - SPEEDS.first) / 25) { set { speed = SPEEDS.first + it * 25 } }
      } else null,
      MenuRow("For quests that use a mouse.", "Panoply of Calatia's Sprite follows it. This is kept for each quest."),
    )
  }

  private companion object {
    val SPEEDS = 50..400
  }
}
