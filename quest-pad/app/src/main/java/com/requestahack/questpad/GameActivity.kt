package com.requestahack.questpad

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import com.requestahack.questpad.OnScreenController.Button
import com.requestahack.questpad.OnScreenController.Stick
import com.requestahack.questpad.cheats.CheatCore
import com.requestahack.questpad.cheats.CheatMenu
import com.requestahack.questpad.cheats.CheatSession
import com.requestahack.questpad.cheats.MenuPage
import com.requestahack.questpad.cheats.MenuRow
import com.requestahack.questpad.cheats.RetroMenu
import com.requestahack.questpad.overlay.ControlId
import com.requestahack.questpad.overlay.OverlayEditorBar
import com.requestahack.questpad.overlay.OverlayPreset
import com.requestahack.questpad.overlay.OverlayStore
import com.requestahack.questpad.overlay.SteerOptions
import com.requestahack.questpad.record.GamePicture
import com.requestahack.questpad.record.GameRecorder
import com.requestahack.questpad.record.LiveMenu
import com.requestahack.questpad.record.LiveOptions
import com.requestahack.questpad.record.LiveStream
import com.requestahack.questpad.record.Microphone
import com.requestahack.questpad.record.PageClock
import com.requestahack.questpad.record.RecordCore
import com.requestahack.questpad.record.RecordMenu
import com.requestahack.questpad.record.RecordOptions
import com.requestahack.questpad.record.VoiceRows
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension

/** ZQuest Classic's web player with the pad and the cheats over it. */
class GameActivity : Activity(), OnScreenController.ControllerListener {
  private lateinit var frame: FrameLayout
  private lateinit var view: GeckoView
  private lateinit var pad: OnScreenController
  private var session: GeckoSession? = null
  private var port: WebExtension.Port? = null
  private var quest: String? = null
  private var bar = false
  private var paused = false
  private var menus = 0
  private var editor: OverlayEditorBar? = null
  private var fast = false

  private val cheats by lazy { CheatSession(this) }
  private var cheatMenu: CheatMenu? = null
  private var cheatScreens: List<MenuPage> = emptyList()

  override fun onCreate(state: Bundle?) {
    super.onCreate(state)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    if (Build.VERSION.SDK_INT >= 28) {
      window.attributes = window.attributes.apply {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
      }
    }
    view = GeckoView(this)
    pad = OnScreenController(this)
    pad.setControllerListener(this)
    pad.onMenuButtonTapped = ::showMenu
    pad.onCheatsButton = { showCheats(cheatScreens) }
    pad.onFastForward = ::setFast
    pad.onRecordButton = ::toggleRecording
    pad.onLiveButton = ::toggleLive
    pad.onMicButton = { setVoice(!voiceOn()) { Toast.makeText(this, if (voiceOn()) "Microphone on." else "Microphone off.", Toast.LENGTH_SHORT).show() } }
    pad.micOn = voiceOn()
    frame = object : FrameLayout(this) {
      override fun onMeasure(w: Int, h: Int) {
        // Upright, the game has the top of the screen and the pad the rest.
        val sw = MeasureSpec.getSize(w)
        val sh = MeasureSpec.getSize(h) - paddingTop
        view.layoutParams.height =
          if (sh > sw) (sw * 0.75f).roundToInt() + (if (bar) sw / 5 else 0) else LayoutParams.MATCH_PARENT
        super.onMeasure(w, h)
      }
    }
    frame.setBackgroundColor(0xFF000000.toInt())
    frame.addView(view, FrameLayout.LayoutParams(-1, -1))
    frame.addView(pad, FrameLayout.LayoutParams(-1, -1))
    frame.setOnApplyWindowInsetsListener { v, insets ->
      if (Build.VERSION.SDK_INT >= 30) {
        val tall = resources.displayMetrics.run { heightPixels > widthPixels }
        v.setPadding(0, if (tall) insets.getInsets(WindowInsets.Type.displayCutout()).top else 0, 0, 0)
      }
      insets
    }
    pad.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.post { Log.i(TAG, "pad ${pad.places()} .") } }
    setContentView(frame)
    start(intent)
  }

  override fun onNewIntent(i: Intent) {
    super.onNewIntent(i)
    setIntent(i)
    start(i)
  }

  private fun start(i: Intent) {
    quest = i.getStringExtra("quest")
    val online = i.getStringExtra("online")?.takeIf { BrowseActivity.QUEST.matcher(it).matches() }
    bar = quest == null && online == null
    session?.let {
      view.releaseSession()
      it.close()
    }
    port = null
    finishRecording()
    GamePicture.place = Rect()
    pageClock.reset()
    asked = 0
    answered = 0
    states.clear()
    questWays = 0
    setWays()
    mouse.use()
    if (mouse.clicked && mouse.way == MouseWay.CLICK) Toast.makeText(this, "Touch the game to click. Clicks count once the opening talk is over.", Toast.LENGTH_LONG).show()
    CheatCore.reset()
    CheatCore.send = null
    cheatScreens = emptyList()
    setFast(false)
    val s = GeckoSession()
    session = s
    s.contentDelegate = object : GeckoSession.ContentDelegate {
      override fun onCrash(s: GeckoSession) = died()
      override fun onKill(s: GeckoSession) = died()
    }
    s.permissionDelegate = object : GeckoSession.PermissionDelegate {
      override fun onContentPermissionRequest(
        s: GeckoSession, p: GeckoSession.PermissionDelegate.ContentPermission,
      ): GeckoResult<Int> = GeckoResult.fromValue(
        when (p.permission) {
          GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
          GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
          GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
          -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
          else -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
        }
      )
    }
    s.navigationDelegate = object : GeckoSession.NavigationDelegate {
      override fun onLoadRequest(
        s: GeckoSession, r: GeckoSession.NavigationDelegate.LoadRequest,
      ): GeckoResult<AllowOrDeny> {
        if (r.uri.startsWith("https://web.zquestclassic.com/")) return GeckoResult.allow()
        if (r.uri.startsWith("https://")) {
          try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.uri)))
          } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no browser")
          }
        }
        return GeckoResult.deny()
      }
    }
    val engine = runtime(this)
    s.open(engine)
    view.setSession(s)
    val name = quest
    val url = SITE + if (name != null) "?open=/questpad/" + Uri.encode(name) else if (online != null) "?open=" + Uri.encode(online, "/") else ""
    val anew = when {
      !url.contains("?open=") -> ""
      i.getBooleanExtra("new", false) -> "&new=1"
      getSharedPreferences("saves", MODE_PRIVATE).getInt(touchKey(), 0) > 1 -> "&list=1"
      else -> ""
    }
    saveCount = 0
    val title = name ?: online ?: "web"
    cheatMenu = CheatMenu(cheats, title.removeSuffix(".qst"), ::pickFile)
    engine.webExtensionController.ensureBuiltIn("resource://android/assets/ext/", "bridge@questpad.requestahack").accept({ ext ->
      if (s === session && ext != null) {
        s.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
          override fun onConnect(p: WebExtension.Port) = connected(p, title)
        }, "questpad")
        s.loadUri(url + anew)
      }
    }, { e -> Log.e(TAG, "bridge", e) })
  }

  private fun connected(p: WebExtension.Port, title: String) {
    port = p
    CheatCore.reset()
    CheatCore.send = null
    p.setDelegate(object : WebExtension.PortDelegate {
      override fun onPortMessage(message: Any, from: WebExtension.Port) {
        if (from === port && message is JSONObject) received(message, title)
      }

      override fun onDisconnect(gone: WebExtension.Port) {
        if (port === gone) {
          port = null
          CheatCore.reset()
          CheatCore.send = null
        }
      }
    })
    showBar()
    syncPause()
    val name = quest
    if (name == null) {
      send("t" to "quest", "name" to "")
      return
    }
    Thread {
      try {
        val all = File(Quests.dir(this), name).readBytes()
        for (at in all.indices step CHUNK) {
          val part = Base64.encodeToString(all, at, minOf(CHUNK, all.size - at), Base64.NO_WRAP)
          runOnUiThread { if (port === p) send("t" to "chunk", "data" to part) }
        }
        runOnUiThread { if (port === p) send("t" to "quest", "name" to name) }
      } catch (e: IOException) {
        Log.e(TAG, "quest", e)
        runOnUiThread { if (port === p) send("t" to "quest", "name" to "") }
      }
    }.start()
  }

  /** The page asks for one of the site's files: from the download, if there is one. "kept": the downloaded quests' list. */
  private fun giveFile(id: Int, path: String) {
    val p = port
    Thread {
      val all = try {
        if (path == "kept") Downloads.all(this, false).toString().toByteArray() else Downloads.file(this, path)?.readBytes()
      } catch (e: IOException) {
        Log.e(TAG, "file", e)
        null
      }
      if (all != null) for (at in all.indices step CHUNK) {
        val part = Base64.encodeToString(all, at, minOf(CHUNK, all.size - at), Base64.NO_WRAP)
        runOnUiThread { if (port === p) send("t" to "file", "id" to id, "data" to part) }
      }
      runOnUiThread { if (port === p) send("t" to "file", "id" to id, "found" to (all != null)) }
    }.start()
  }

  private fun received(m: JSONObject, title: String) {
    when (m.optString("t")) {
      "cheat" -> CheatCore.received(m)
      "file" -> giveFile(m.optInt("id"), m.optString("path"))
      "offline" -> getSharedPreferences("offline", MODE_PRIVATE).edit().putBoolean("engine", true).apply()
      "ways" -> {
        questWays = m.optInt("ways")
        setWays()
      }
      "state" -> stateDone(m)
      "saves" -> {
        saveCount = m.optInt("count")
        Log.i(TAG, "saves of this quest: $saveCount")
        getSharedPreferences("saves", MODE_PRIVATE).edit().putInt(touchKey(), saveCount).apply()
      }
      "states" -> {
        states.clear()
        val all = m.optJSONArray("all")
        for (i in 0 until (all?.length() ?: 0)) all?.optJSONObject(i)?.let { states[it.optInt("slot")] = Kept(it.optLong("at"), it.optBoolean("fits")) }
        Log.i(TAG, "states kept ${states.keys}")
        stateMenu?.takeIf { it.isShowing }?.refresh()
      }
      "pcm" -> {
        val at = pageClock.nanos(m.optDouble("sent"), m.optDouble("at"))
        RecordCore.gameSound(Base64.decode(m.optString("data"), Base64.DEFAULT), m.optInt("rate"), at + PICTURE_LATE_NS)
      }
      "paused" -> {
        answered++
        RecordCore.gamePaused(m.optBoolean("on"), pageClock.nanos(m.optDouble("sent"), m.optDouble("at")))
      }
      "rect" -> {
        // where the game's picture is on its surface
        GamePicture.view = surface(view)
        GamePicture.place = Rect(
          m.optInt("x"), m.optInt("y"), (m.optDouble("x") + m.optDouble("w")).toInt(), (m.optDouble("y") + m.optDouble("h")).toInt(),
        )
      }
      // the game's memory is there, and which build of the engine it is
      "engine" -> {
        CheatCore.send = { port?.postMessage(it) }
        flashes()
        Log.i(TAG, "engine ${m.optString("id")}")
        pad.postDelayed(::wakeSound, 1500)
        if (cheats.start(title, m.optString("id"))) {
          Toast.makeText(this, "The game engine was updated, so your cheats are off. Search for them again.", Toast.LENGTH_LONG).show()
        } else if (cheats.autoApply) {
          val now = session
          pad.postDelayed({ if (now === session) cheats.apply() }, AUTO_APPLY_MS)
        }
      }
    }
  }

  /**
   * The browser lets a page make sound only once it has been touched, and the
   * pad's touches never reach it. So it gets one, which the page is told to
   * keep from the game.
   */
  private fun wakeSound() {
    send("t" to "touch")
    val s = session
    val at = SystemClock.uptimeMillis() + 300
    for ((action, delay) in listOf(MotionEvent.ACTION_DOWN to 300L, MotionEvent.ACTION_UP to 360L)) {
      pad.postDelayed({
        if (s !== session) return@postDelayed
        val e = MotionEvent.obtain(at, SystemClock.uptimeMillis(), action, 4f, view.height - 4f, 0)
        e.source = InputDevice.SOURCE_TOUCHSCREEN
        s?.panZoomController?.onTouchEvent(e)
        e.recycle()
      }, delay)
    }
  }

  private fun send(vararg kv: Pair<String, Any>) {
    port?.postMessage(JSONObject().apply { for ((k, v) in kv) put(k, v) })
  }

  private val mouse by lazy { TouchMouse(this, pad, ::touchKey, { t, it -> send("t" to t, *it.toList().toTypedArray()) }, { engineMenu(false) }) }

  private fun touchKey() = quest ?: intent.getStringExtra("online") ?: "web"

  /** The engine's own menu is worked by touch; back on the pad, touches beside it do nothing again. */
  private fun engineMenu(open: Boolean) {
    pad.passTouches = open || bar
    send("t" to "slides", "instant" to mouse.instant)
  }

  private fun showBar() {
    engineMenu(false)
    send("t" to "bar", "show" to bar)
    view.requestLayout()
  }

  // ------------------------------------------------------------ the pad

  private fun key(code: String, down: Boolean) = Log.i(TAG, "key $code $down ${port != null}").let { send("t" to "key", "code" to code, "down" to down) }

  private fun codeOf(b: Button): String? = when (b) {
    Button.A -> "KeyZ"
    Button.B -> "KeyX"
    Button.X -> "KeyA"
    Button.Y -> "KeyS"
    Button.WHITE -> "KeyQ"
    Button.BLACK -> "KeyW"
    Button.LEFT_TRIGGER -> "KeyD"
    Button.RIGHT_TRIGGER -> "KeyC"
    Button.START -> "Enter"
    Button.BACK -> "Space"
    Button.DPAD_UP -> "ArrowUp"
    Button.DPAD_DOWN -> "ArrowDown"
    Button.DPAD_LEFT -> "ArrowLeft"
    Button.DPAD_RIGHT -> "ArrowRight"
    else -> null
  }

  override fun onButtonPressed(button: Button) {
    engineMenu(false)
    codeOf(button)?.let { key(it, true) }
  }

  override fun onButtonReleased(button: Button) {
    codeOf(button)?.let { key(it, false) }
  }

  /** The left stick comes as the D-pad's buttons; a quest has no use for the right one. */
  override fun onStickMoved(stick: Stick, x: Float, y: Float) = Unit

  /** How many ways the quest lets Link walk (0: not known yet), and what the player set for it (0: by the quest). */
  private var questWays = 0
  private var chosenWays: Int
    get() = getSharedPreferences("ways", MODE_PRIVATE).getInt(touchKey(), 0)
    set(v) = getSharedPreferences("ways", MODE_PRIVATE).edit().putInt(touchKey(), v).apply()

  private fun setWays() {
    pad.fourWays = (if (chosenWays != 0) chosenWays else questWays) == 4
    Log.i(TAG, "ways quest $questWays chosen $chosenWays four ${pad.fourWays}")
  }

  override fun onStickPressed(stick: Stick) = Unit
  override fun onStickReleased(stick: Stick) = Unit

  /** ZQuest Classic runs as fast as it can while its key is held; it has no speeds between. */
  private fun setFast(on: Boolean) {
    if (fast != on) key("Backquote", on)
    fast = on
    pad.fastForward = on
  }

  // ------------------------------------------------------------ the menus

  /** The game stops while a menu is open or the app isn't in front. */
  private fun syncPause() {
    // the page keeps running while a menu is open: the cheats' answers come through it
    val stop = paused || menus > 0
    if (paused) RecordCore.gamePaused(true, System.nanoTime()) // the page may not get round to answering
    if (!paused) session?.setActive(true)
    askPause(stop)
    if (paused) session?.setActive(false)
  }

  private fun opened() {
    pad.resetAllInputs()
    setFast(false)
    menus++
    syncPause()
  }

  private fun closed() {
    menus--
    syncPause()
    immersive()
  }

  private fun showRetroMenu(root: (RetroMenu) -> MenuPage, screens: List<MenuPage> = emptyList(), done: (RetroMenu) -> Unit = {}) {
    if (menus > 0 || isFinishing) return
    opened()
    val menu = RetroMenu(this, root)
    menu.resume(screens)
    menu.setOnDismissListener {
      CheatCore.onMemoryElse = null
      done(menu)
      closed()
    }
    menu.show()
    CheatCore.onMemoryElse = { if (menu.isShowing) menu.refresh() }
    CheatCore.update { if (menu.isShowing && CheatCore.onMemory == null) menu.refresh() }
  }

  private fun showCheats(screens: List<MenuPage>) {
    val m = cheatMenu ?: return
    if (CheatCore.send == null) {
      Toast.makeText(this, "The game hasn't started yet.", Toast.LENGTH_SHORT).show()
      return
    }
    showRetroMenu(m::root, screens) { cheatScreens = it.screens() }
  }

  private fun showMenu() {
    if (menus > 0 || isFinishing) return
    opened()
    val video = mutableListOf<Pair<String, () -> Unit>>()
    if (recorder?.live == null) {
      video += (if (recorder == null) "Record Video" else "Recording: Stop or Continue") to { pad.postDelayed(::showRecordMenu, 150) }
    }
    if (recorder == null || recorder?.live != null) {
      video += (if (recorder == null) "Go Live" else "Live: End or Continue") to { pad.postDelayed(::showLiveMenu, 150) }
    }
    val items = listOf<Pair<String, () -> Unit>>(
      "Resume" to {},
      "Save State" to { pad.postDelayed({ showStates(true) }, 150) },
      "Load State" to { pad.postDelayed({ showStates(false) }, 150) },
      "Continue, Save or Retry (F6)" to {
        pad.postDelayed({
          key("F6", true)
          pad.postDelayed({ key("F6", false) }, 120)
        }, 300)
      },
      "Touch: Inventory and Mouse" to { pad.postDelayed({ showRetroMenu(mouse::root) }, 150) },
      "Ask Before Saving or Loading States" to { pad.postDelayed(::showAsking, 150) },
      "Saved Games of This Quest" to { pad.postDelayed(::showSaves, 150) },
      *video.toTypedArray(),
      "Cheats" to { pad.postDelayed({ showCheats(emptyList()) }, 150) },
      "Move and Resize Buttons" to { pad.postDelayed(::editControls, 150) },
      "On-Screen Overlay" to { pad.postDelayed(::showOverlayMenu, 150) },
      "Engine's own menu" to {
        engineMenu(true)
        pad.postDelayed({
          key("Escape", true)
          pad.postDelayed({ key("Escape", false) }, 80)
        }, 300)
      },
      "Controller Sensitivity" to { pad.postDelayed({ showRetroMenu(SteerMenu(SteerOptions(this), pad)::root) }, 150) },
      ("D-Pad Directions: " + when (chosenWays) {
        4 -> "4"
        8 -> "8"
        else -> "Auto" + if (questWays != 0) " ($questWays)" else ""
      }) to {
        AlertDialog.Builder(this).setTitle("D-Pad Directions").setItems(arrayOf("Auto: as the quest walks", "4: no diagonals", "8: with diagonals")) { _, i ->
          chosenWays = listOf(0, 4, 8)[i]
          setWays()
        }.show()
      },
      (if (bar) "Hide website bar" else "Show website bar") to {
        bar = !bar
        showBar()
      },
      "Quit to quest list" to ::quit,
    )
    AlertDialog.Builder(this).setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
      .setOnDismissListener { closed() }.show()
  }

  // ------------------------------------------------------------ save states

  /** What is in this quest's slots, as the page says: when it was saved, and whether the engine still is the one it fits. */
  private class Kept(val at: Long, val fits: Boolean)
  private val states = java.util.TreeMap<Int, Kept>()
  private var stateMenu: RetroMenu? = null

  /** The game's own saves of this quest, as many as the player likes. */
  private var saveCount = 0

  private fun showSaves() {
    if (menus > 0 || isFinishing) return
    if (CheatCore.send == null) {
      Toast.makeText(this, "The game hasn't started yet.", Toast.LENGTH_SHORT).show()
      return
    }
    opened()
    fun go(how: String) = AlertDialog.Builder(this).setMessage("Leave this game? Save in it first, or progress since your last save is lost.")
      .setPositiveButton(if (how == "new") "New Game" else "Choose") { _, _ ->
        send("t" to "begin", "how" to how)
      }.setNegativeButton("Cancel", null).show()
    val title = if (saveCount == 1) "1 saved game" else "$saveCount saved games"
    SavedGameDialog.show(this, "$title of this quest", "Choose a saved game (three to a page: press right for more)", { go("list") }, { go("new") })
      .setOnDismissListener { closed() }
  }

  private fun showStates(save: Boolean) {
    if (CheatCore.send == null) {
      Toast.makeText(this, "The game hasn't started yet.", Toast.LENGTH_SHORT).show()
      return
    }
    send("t" to "state", "op" to "ready", "save" to save) // so that the tap finds its work done
    showRetroMenu({ menu ->
      stateMenu = menu
      MenuPage(if (save) "Save State" else "Load State") {
        (1..STATE_SLOTS).map { slot ->
          val there = states[slot]
          MenuRow("Slot $slot", when {
            there == null -> "Empty"
            there.fits -> "Saved " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(there.at))
            else -> "From before the game engine was updated: it can't be loaded any more."
          }, tap = if (!save && there == null) null else ({
            val what = when {
              there != null && save -> "Replace the state in slot $slot?"
              save -> "Save a state in slot $slot?"
              there?.fits == true -> "Load the state in slot $slot? The game goes back to when it was saved."
              else -> null // it can't be loaded, and says so
            }
            if (what != null && asks(save)) menu.confirm(what) { state(save, slot) } else state(save, slot)
          }))
        } + askRow(menu, save) + MenuRow("States stay when you close the app.", "An update of the game engine ends them, so use the game's own save as well.")
      }
    }) { stateMenu = null }
  }

  /** Whether a state is only saved, or loaded, after a yes: each has its own switch. */
  private fun asks(save: Boolean) = getSharedPreferences("states", MODE_PRIVATE).getBoolean(if (save) "ask_save" else "ask_load", true)

  private fun askRow(menu: RetroMenu, save: Boolean): MenuRow {
    val flip = {
      getSharedPreferences("states", MODE_PRIVATE).edit().putBoolean(if (save) "ask_save" else "ask_load", !asks(save)).apply()
      menu.refresh()
    }
    return MenuRow(
      if (save) "Ask Before Saving" else "Ask Before Loading",
      if (save) "OFF: a tap on a slot saves at once, also over a state that is there." else "OFF: a tap on a slot loads it at once.",
      if (asks(save)) "ON" else "OFF", step = { flip() },
    ) { flip() }
  }

  private fun showAsking() = showRetroMenu({ menu ->
    MenuPage("Save and Load States") { listOf(askRow(menu, true), askRow(menu, false)) }
  })

  private fun state(save: Boolean, slot: Int) = send("t" to "state", "op" to if (save) "save" else "load", "slot" to slot)

  private fun stateDone(m: JSONObject) {
    val slot = m.optInt("slot")
    val save = m.optString("op") == "save"
    val wrong = m.optString("error")
    Log.i(TAG, "state ${m.optString("op")} $slot $wrong")
    Toast.makeText(this, when {
      wrong.isNotEmpty() -> if (save) "Not saved. $wrong" else "Not loaded. $wrong"
      save -> "State saved in slot $slot."
      else -> "State loaded from slot $slot."
    }, Toast.LENGTH_SHORT).show()
    if (wrong.isEmpty()) stateMenu?.dismiss()
  }

  // ------------------------------------------------------------ recording and streaming: hakuX's

  /** What the page and the recorder have to know of each other. */
  private val pageClock = PageClock()
  /** Pauses and their ends asked for, and those the page has answered. */
  private var asked = 0
  private var answered = 0

  /** The page says when it really stopped or went on; should it never answer, the time it was asked. */
  private fun askPause(on: Boolean) {
    val at = System.nanoTime()
    val n = ++asked
    send("t" to "pause", "on" to on)
    if (on) pad.postDelayed({ if (answered < n && asked == n) RecordCore.gamePaused(true, at) }, PAUSE_ANSWER_MS)
  }

  private fun surface(v: View): SurfaceView? = when (v) {
    is SurfaceView -> v
    is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { surface(v.getChildAt(it)) }
    else -> null
  }

  /** The virtual phone's build only: the picture flashes and the sound beeps, to see how a recording keeps them together. */
  private fun flashes() {
    if (!File(getExternalFilesDir(null), "flash").exists()) return
    val code = runCatching { assets.open("test/" + File(getExternalFilesDir(null), "flash").readText().trim().ifEmpty { "flash" } + ".js").bufferedReader().readText() }.getOrNull() ?: return
    send("t" to "test", "code" to code)
  }

  private fun gameName() = (quest ?: intent.getStringExtra("name") ?: "Quest Pad").removeSuffix(".qst")

  /** The recording or the live stream that runs (record/GameRecorder.kt); it is set and cleared on the UI thread. */
  private var recorder: GameRecorder? = null
  /** Not to be seen: a recording that has only just started ends at once. */
  private var outOfSight = false
  /** The one being finished. */
  private var finishing: Thread? = null
  /** One is being started or finished. */
  private var recorderBusy = false
  private val recordOptions by lazy { RecordOptions(this) }
  private val recordMenu by lazy {
    RecordMenu(recordOptions, { recorder }, start = { m -> startRecording { m.dismiss() } }, stop = { m -> stopRecording { m.dismiss() } },
      voiceRows)
  }
  private val voiceRows by lazy { VoiceRows(recordOptions, ::voiceOn, ::setVoice) }
  private val liveOptions by lazy { LiveOptions(this) }
  private val liveMenu by lazy {
    LiveMenu(liveOptions, { recorder }, start = { m -> goLive { m.dismiss() } }, stop = { m -> stopRecording { m.dismiss() } }, voiceRows)
  }
  /** The stream's state the player was last told. */
  private var liveTold = LiveStream.State.CONNECTING

  private fun showLiveMenu() = showRetroMenu(liveMenu::root)

  /** The overlay's button: asks before it goes on the air, and before it leaves it. */
  private fun toggleLive() {
    if (menus > 0 || recorderBusy) return
    val r = recorder
    if (r != null && r.live == null || r == null && (liveOptions.key.isEmpty() || liveOptions.server.isEmpty())) {
      showLiveMenu()
      return
    }
    val b = AlertDialog.Builder(this).setNegativeButton(android.R.string.cancel, null)
    val where = liveOptions.service.title
    if (r != null) {
      b.setMessage("End the stream?").setPositiveButton("End Stream") { _, _ -> stopRecording() }
    } else {
      val mic = if (voiceOn()) "Your microphone is on." else "Your microphone is off."
      b.setMessage(if (liveOptions.test) "Start a test stream on $where? Nobody sees it. $mic" else "Go live on $where? $mic")
        .setPositiveButton(if (liveOptions.test) "Start Test" else "Go Live") { _, _ -> goLive() }
    }
    opened()
    b.setOnDismissListener { closed() }.show()
  }

  private fun goLive(done: () -> Unit = {}) {
    val agent = "QuestPad/" + packageManager.getPackageInfo(packageName, 0).versionName
    liveTold = LiveStream.State.CONNECTING
    startRecorder(done, { GameRecorder.goLive(this@GameActivity, liveOptions, recordOptions, gameName(), agent) }) { "Connecting to ${liveOptions.service.title}…" }
  }

  /** What became of the stream since: said once. */
  private fun tellLive(live: LiveStream) {
    val now = live.state
    if (now == liveTold) return
    when (now) {
      LiveStream.State.LIVE -> when {
        liveTold == LiveStream.State.AGAIN -> "Back on the air."
        liveOptions.test -> "The test stream runs."
        else -> "You're live on ${liveOptions.service.title}."
      }
      LiveStream.State.AGAIN -> "The connection was lost. Trying again…"
      else -> null
    }?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
    liveTold = now
  }

  private fun showRecordMenu() = showRetroMenu(recordMenu::root)

  /** The overlay's button: starts one as last set, or ends the one that runs; the game goes on. */
  private fun toggleRecording() {
    if (menus > 0) return
    when {
      recorder == null -> startRecording()
      recorder?.live != null -> Toast.makeText(this, "A live stream runs. Go Live can save it as a video too.", Toast.LENGTH_SHORT).show()
      else -> stopRecording()
    }
  }

  private fun startRecording(done: () -> Unit = {}) {
    val game = gameName()
    startRecorder(done, { GameRecorder.start(this@GameActivity, recordOptions, game) }) { "Recording at ${it.size}." }
  }

  private fun startRecorder(done: () -> Unit, start: () -> GameRecorder, said: (GameRecorder) -> String) {
    if (recorderBusy || recorder != null) return
    recorderBusy = true
    send("t" to "listen", "on" to true)
    Thread {
      val r = runCatching(start)
      runOnUiThread {
        recorderBusy = false
        r.onSuccess {
          recorder = it
          pad.recording = it.live == null
          pad.streaming = it.live != null
          pad.postDelayed(recordRunnable, RECORD_POLL_MS)
          pad.post(timerRunnable)
          Toast.makeText(this, said(it), Toast.LENGTH_SHORT).show()
          done()
          if (outOfSight) finishRecording()
        }.onFailure {
          send("t" to "listen", "on" to false)
          Log.e(TAG, "record: ${it.message}", it)
          Toast.makeText(this, it.message ?: "It didn't start.", Toast.LENGTH_LONG).show()
        }
      }
    }.start()
  }

  private fun stopRecording(done: () -> Unit = {}) {
    val r = recorder ?: return
    recorder = null
    recorderBusy = true
    recordOver()
    finishing = Thread {
      val result = r.stop()
      runOnUiThread {
        recorderBusy = false
        finishing = null
        Toast.makeText(applicationContext, result.text, Toast.LENGTH_LONG).show()
      }
    }.also { it.start() }
    done()
  }

  private fun voiceOn() = recordOptions.voice && Microphone.allowed(this)

  /** What waits for the player's answer to Android's question about the microphone. */
  private var voiceAsked: (() -> Unit)? = null

  /** The player's voice in recordings, the one that runs too; Android asks the player first, once. */
  private fun setVoice(on: Boolean, done: () -> Unit = {}) {
    if (on && !Microphone.allowed(this)) {
      voiceAsked = done
      requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MICROPHONE)
      return
    }
    recordOptions.voice = on
    recorder?.setVoice(on)
    pad.micOn = on
    done()
  }

  override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
    if (requestCode != ASK_MICROPHONE) {
      super.onRequestPermissionsResult(requestCode, permissions, grantResults)
      return
    }
    val done = voiceAsked ?: {}
    voiceAsked = null
    if (Microphone.allowed(this)) {
      setVoice(true, done)
    } else {
      Toast.makeText(this, "Without the microphone permission your voice can't be recorded. It is in Android's settings for this app.", Toast.LENGTH_LONG).show()
    }
  }

  /** How long the recording or the stream is so far, under its button (at the top with the button away). */
  private var timerView: TextView? = null
  private val timerRunnable = object : Runnable {
    override fun run() {
      val r = recorder ?: return
      val v = timerView ?: timerLine().also { timerView = it }
      val text = (if (r.live != null) "LIVE " else "REC ") + GameRecorder.clock(r.length)
      val at = pad.place(if (r.live != null) ControlId.LIVE else ControlId.RECORD)
      val w = v.paint.measureText(text) + v.paddingLeft + v.paddingRight
      val x = if (at != null) maxOf(0f, at.cx - w / 2) else ((frame.width) - w) / 2
      val y = if (at != null) at.cy + at.radius * 1.4f else 0f
      if (v.text.toString() != text || v.translationX != x || v.translationY != y || v.visibility != View.VISIBLE) {
        v.text = text
        v.translationX = x
        v.translationY = y
        v.visibility = View.VISIBLE
      }
      pad.postDelayed(this, TIMER_MS)
    }
  }

  private fun timerLine() = TextView(this).apply {
    setTextColor(Color.WHITE)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    typeface = Typeface.MONOSPACE
    setShadowLayer(2f, 1f, 1f, Color.BLACK)
    setPadding(14, 4, 14, 4)
    setBackgroundColor(Color.argb(150, 150, 20, 20))
    maxLines = 1
    visibility = View.GONE
    frame.addView(this, FrameLayout.LayoutParams(-2, -2))
  }

  private fun recordOver() {
    send("t" to "listen", "on" to false)
    pad.removeCallbacks(timerRunnable)
    timerView?.visibility = View.GONE
    pad.recording = false
    pad.streaming = false
    pad.removeCallbacks(recordRunnable)
  }

  /** The recording's end, waited for: this process is about to go, or may. */
  private fun finishRecording(): GameRecorder.Result? {
    finishing?.join(FINISH_MS)
    val r = recorder ?: return null
    recorder = null
    recordOver()
    return r.stop()
  }

  /** A recording that can't go on (no space left, no encoder any more) ends, with what it has. */
  private val recordRunnable = object : Runnable {
    override fun run() {
      val r = recorder ?: return
      r.voiceTrouble?.let {
        r.voiceTrouble = null
        setVoice(false)
        Toast.makeText(this@GameActivity, it, Toast.LENGTH_LONG).show()
      }
      r.live?.let(::tellLive)
      if (r.trouble != null) stopRecording() else pad.postDelayed(this, RECORD_POLL_MS)
    }
  }

  private fun quit() {
    AlertDialog.Builder(this).setMessage("Quit? Save in the game first, or progress since your last save is lost.")
      .setPositiveButton("Quit") { _, _ -> finish() }.setNegativeButton("Cancel", null).show()
  }

  private fun showOverlayMenu() = showRetroMenu({ menu ->
    MenuPage("On-Screen Overlay") {
      val presets = OverlayPreset.entries
      val preset = pad.preset
      fun set(p: OverlayPreset) {
        pad.setPreset(p)
        menu.refresh()
      }
      listOf(
        MenuRow("Overlay Preset", "The on-screen controls' look and arrangement.", preset.title, step = {
          set(presets[Math.floorMod(preset.ordinal + it, presets.size)])
        }) { menu.choose("Overlay Preset", presets.map { it.title }, preset.ordinal) { set(presets[it]) } },
        MenuRow("Edit On-Screen Controls", "Move, resize, hide and fade each control. Upright and sideways are kept apart.") {
          menu.dismiss()
          editControls()
        },
        MenuRow(
          "Return to Game Button", "The green button in these menus. Drag it to move it.",
          if (RetroMenu.returnButton(this)) "ON" else "OFF", step = { flipReturn(menu) },
        ) { flipReturn(menu) },
        MenuRow("Save Controls to File", "Every preset's layout, to keep outside the app.") { saveControls(menu) },
        MenuRow("Load Controls from File", "Also takes the sideways layouts hakuX saved.") { loadControls(menu) },
      )
    }
  })

  private fun flipReturn(menu: RetroMenu) {
    RetroMenu.setReturnButton(this, !RetroMenu.returnButton(this))
    menu.say(if (RetroMenu.returnButton(this)) "Shown the next time a menu opens." else "Gone the next time a menu opens.")
    menu.refresh()
  }

  private fun saveControls(menu: RetroMenu) = pickFile(true, "Quest Pad controls.json") { uri ->
    val text = OverlayStore.export(this)
    menu.work("Saving…", {
      (contentResolver.openOutputStream(uri, "wt") ?: error("The file can't be written.")).use { it.write(text.toByteArray()) }
    }) { menu.say("Controls saved.") }
  }

  private fun loadControls(menu: RetroMenu) = pickFile(false, "") { uri ->
    menu.work("Loading…", {
      val size = contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0
      if (size > 1 shl 20) "" else contentResolver.openInputStream(uri)?.use { String(it.readBytes()) }.orEmpty()
    }) { text ->
      if (OverlayStore.import(this, text)) {
        pad.layoutsReplaced()
        menu.say("Controls loaded.")
      } else {
        menu.say("That isn't a controls file.")
      }
      menu.refresh()
    }
  }

  private fun editControls() {
    if (editor != null) return
    opened()
    pad.editing = true
    val b = OverlayEditorBar(this, pad, ::closeEditor)
    frame.addView(b, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    editor = b
  }

  private fun closeEditor() {
    editor?.let(frame::removeView) ?: return
    editor = null
    pad.editing = false
    closed()
  }

  private var picked: ((Uri) -> Unit)? = null

  private fun pickFile(save: Boolean, name: String, done: (Uri) -> Unit) {
    picked = done
    val ask = Intent(if (save) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
      .addCategory(Intent.CATEGORY_OPENABLE).setType(if (save) "application/octet-stream" else "*/*")
    if (save) ask.putExtra(Intent.EXTRA_TITLE, name)
    try {
      @Suppress("DEPRECATION")
      startActivityForResult(ask, PICK)
    } catch (e: ActivityNotFoundException) {
      Toast.makeText(this, "This device has no file picker.", Toast.LENGTH_LONG).show()
    }
  }

  @Deprecated("The framework's activity has no other.")
  override fun onActivityResult(request: Int, result: Int, data: Intent?) {
    @Suppress("DEPRECATION")
    super.onActivityResult(request, result, data)
    if (request != PICK) return
    val done = picked
    picked = null
    if (result == RESULT_OK) data?.data?.let { done?.invoke(it) }
  }

  // ------------------------------------------------------------ the screen

  private fun died() {
    if (isFinishing) return
    stopRecording()
    CheatCore.reset()
    CheatCore.send = null
    AlertDialog.Builder(this).setMessage("The game stopped, most likely out of memory.")
      .setPositiveButton("Start again") { _, _ -> start(intent) }
      .setNegativeButton("Quest list") { _, _ -> finish() }.show()
  }

  @Deprecated("The framework's activity has no other.")
  override fun onBackPressed() {
    if (editor != null) {
      pad.reloadLayout()
      closeEditor()
    } else showMenu()
  }

  private fun immersive() {
    if (Build.VERSION.SDK_INT >= 30) {
      window.setDecorFitsSystemWindows(false)
      window.insetsController?.run {
        systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsets.Type.systemBars())
      }
    } else {
      @Suppress("DEPRECATION")
      window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
        View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    }
  }

  override fun onWindowFocusChanged(has: Boolean) {
    super.onWindowFocusChanged(has)
    if (has) immersive() else pad.resetAllInputs()
  }

  override fun onStart() {
    super.onStart()
    outOfSight = false
  }

  /** Out of sight, the app may be ended at any time, and an unfinished video can't be played: it is saved now. */
  override fun onStop() {
    outOfSight = true
    finishRecording()?.let { Toast.makeText(applicationContext, it.text, Toast.LENGTH_LONG).show() }
    super.onStop()
  }

  override fun onResume() {
    super.onResume()
    paused = false
    syncPause()
  }

  override fun onPause() {
    pad.resetAllInputs()
    paused = true
    syncPause()
    super.onPause()
  }

  override fun onDestroy() {
    finishRecording()
    GamePicture.view = null
    CheatCore.reset()
    CheatCore.send = null
    session?.close()
    super.onDestroy()
  }

  companion object {
    const val TAG = "QuestPad"
    const val SITE = "https://web.zquestclassic.com/play/"
    const val CHUNK = 393216
    const val PICK = 7
    const val STATE_SLOTS = 5
    const val RECORD_POLL_MS = 1000L
    const val TIMER_MS = 250L
    const val ASK_MICROPHONE = 7301
    /** A recording's end takes a second at most; an encoder that hangs isn't waited for longer. */
    const val FINISH_MS = 4000L
    const val PAUSE_ANSWER_MS = 500L
    /** What the game draws is on the screen, and copied, this much after the sound that goes with it is made. */
    const val PICTURE_LATE_NS = 25_000_000L
    /** Time for the quest to be in memory before a cheat writes there. */
    const val AUTO_APPLY_MS = 20_000L
    private var shared: GeckoRuntime? = null

    fun runtime(a: Activity): GeckoRuntime = shared ?: GeckoRuntime.create(
      a.applicationContext, GeckoRuntimeSettings.Builder().consoleOutput(true).build(),
    ).also { shared = it }
  }
}
