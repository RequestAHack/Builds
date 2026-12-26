package com.requestahack.questpad

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.util.Log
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
import android.widget.Toast
import com.requestahack.questpad.OnScreenController.Button
import com.requestahack.questpad.OnScreenController.Stick
import com.requestahack.questpad.capture.Capture
import com.requestahack.questpad.capture.CaptureSettings
import com.requestahack.questpad.capture.FileSink
import com.requestahack.questpad.capture.RecordBar
import com.requestahack.questpad.cheats.CheatCore
import com.requestahack.questpad.cheats.CheatMenu
import com.requestahack.questpad.cheats.CheatSession
import com.requestahack.questpad.cheats.MenuPage
import com.requestahack.questpad.cheats.MenuRow
import com.requestahack.questpad.cheats.RetroMenu
import com.requestahack.questpad.overlay.OverlayEditorBar
import com.requestahack.questpad.overlay.OverlayPreset
import com.requestahack.questpad.overlay.OverlayStore
import java.io.File
import java.io.IOException
import kotlin.math.hypot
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
    val online = i.getStringExtra("online")?.takeIf { it.matches(Regex("quests/[a-z0-9]+/[0-9]+")) }
    bar = quest == null && online == null
    session?.let {
      view.releaseSession()
      it.close()
    }
    port = null
    stopRecording()
    states.clear()
    questWays = 0
    setWays()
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
    val url = SITE + if (name != null) "?open=/questpad/" + Uri.encode(name) else if (online != null) "?open=$online" else ""
    val title = name ?: online ?: "web"
    cheatMenu = CheatMenu(cheats, title.removeSuffix(".qst"), ::pickFile)
    engine.webExtensionController.ensureBuiltIn("resource://android/assets/ext/", "bridge@questpad.requestahack").accept({ ext ->
      if (s === session && ext != null) {
        s.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
          override fun onConnect(p: WebExtension.Port) = connected(p, title)
        }, "questpad")
        s.loadUri(url)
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

  private fun received(m: JSONObject, title: String) {
    when (m.optString("t")) {
      "cheat" -> CheatCore.received(m)
      "ways" -> {
        questWays = m.optInt("ways")
        setWays()
      }
      "state" -> stateDone(m)
      "pcm" -> capture?.sound(m.optInt("rate"), Base64.decode(m.optString("data"), Base64.DEFAULT))
      "rect" -> {
        // where the game's picture is on its surface
        gameRect = Rect(m.optInt("x"), m.optInt("y"), (m.optDouble("x") + m.optDouble("w")).toInt(), (m.optDouble("y") + m.optDouble("h")).toInt())
        capture?.source = gameRect
      }
      // the game's memory is there, and which build of the engine it is
      "engine" -> {
        CheatCore.send = { port?.postMessage(it) }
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

  /** For the few quests that use the mouse: touches beside the controls are its. Kept for each quest. */
  private var touchGame: Boolean
    get() = getSharedPreferences("touch", MODE_PRIVATE).getBoolean(touchKey(), false)
    set(v) = getSharedPreferences("touch", MODE_PRIVATE).edit().putBoolean(touchKey(), v).apply()

  private fun touchKey() = quest ?: intent.getStringExtra("online") ?: "web"

  /** The engine's own menu is worked by touch; back on the pad, touches beside it do nothing again. */
  private fun engineMenu(open: Boolean) {
    pad.passTouches = open || bar || touchGame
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

  /* The left stick, where a layout shows it, is the arrows. */
  private var stick = emptySet<String>()

  override fun onStickMoved(stick: Stick, x: Float, y: Float) {
    if (stick != Stick.LEFT) return
    // eight ways, each an equal slice of the turn; down is positive
    val far = hypot(x, y)
    val part = if (far < 0.4f) 2f else 0.3827f * far
    val now = if (pad.fourWays) fourWays(x, y, far) else setOfNotNull(
      "ArrowLeft".takeIf { x < -part }, "ArrowRight".takeIf { x > part },
      "ArrowUp".takeIf { y < -part }, "ArrowDown".takeIf { y > part },
    )
    if (now.isNotEmpty()) engineMenu(false)
    for (c in this.stick - now) key(c, false)
    for (c in now - this.stick) key(c, true)
    this.stick = now
  }

  /** One way at a time; the one held is kept a little past the border to the next. */
  private fun fourWays(x: Float, y: Float, far: Float): Set<String> {
    if (far < 0.4f) return emptySet()
    val pull = mapOf("ArrowLeft" to -x, "ArrowRight" to x, "ArrowUp" to -y, "ArrowDown" to y)
    val held = stick.singleOrNull()
    if (held != null && pull.getValue(held) > 0.57f * far) return stick // within 55 degrees of it
    return setOf(pull.maxByOrNull { it.value }!!.key)
  }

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
    session?.setActive(!paused)
    send("t" to "pause", "on" to (menus > 0))
    syncRecording()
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
    val items = listOf<Pair<String, () -> Unit>>(
      "Resume" to {},
      "Save State" to { pad.postDelayed({ showStates(true) }, 150) },
      "Load State" to { pad.postDelayed({ showStates(false) }, 150) },
      (if (capture == null) "Record Video" else "Stop Recording") to {
        if (capture == null) pad.postDelayed(::showRecording, 150) else stopRecording()
      },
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
      (if (touchGame) "Screen Touches as Mouse: ON" else "Screen Touches as Mouse: OFF") to {
        touchGame = !touchGame
        engineMenu(false)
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

  /** What is in each slot of this run: its time and the clock it was saved at. */
  private val states = java.util.TreeMap<Int, String>()
  private var stateMenu: RetroMenu? = null

  private fun showStates(save: Boolean) {
    if (CheatCore.send == null) {
      Toast.makeText(this, "The game hasn't started yet.", Toast.LENGTH_SHORT).show()
      return
    }
    showRetroMenu({ menu ->
      stateMenu = menu
      MenuPage(if (save) "Save State" else "Load State") {
        (1..STATE_SLOTS).map { slot ->
          val there = states[slot]
          MenuRow("Slot $slot", if (there == null) "Empty" else "Saved $there", tap = if (!save && there == null) null else ({
            if (save && there != null) menu.confirm("Replace the state in slot $slot?") { state(save, slot) } else state(save, slot)
          }))
        } + MenuRow("States last until you close the quest.", "Use the game's own save as well: that one stays.")
      }
    }) { stateMenu = null }
  }

  private fun state(save: Boolean, slot: Int) = send("t" to "state", "op" to if (save) "save" else "load", "slot" to slot)

  private fun stateDone(m: JSONObject) {
    val slot = m.optInt("slot")
    val save = m.optString("op") == "save"
    val wrong = m.optString("error")
    Log.i(TAG, "state ${m.optString("op")} $slot $wrong")
    if (wrong.isEmpty() && save) states[slot] = java.text.DateFormat.getTimeInstance().format(java.util.Date())
    Toast.makeText(this, when {
      wrong.isNotEmpty() -> if (save) "Not saved. $wrong" else "Not loaded. $wrong"
      save -> "State saved in slot $slot."
      else -> "State loaded from slot $slot."
    }, Toast.LENGTH_SHORT).show()
    if (wrong.isEmpty()) stateMenu?.dismiss()
  }

  // ------------------------------------------------------------ recording

  private val captureSettings by lazy { CaptureSettings(this) }
  private var capture: Capture? = null
  private var gameRect = Rect()
  private var recordBar: RecordBar? = null
  private var recorded: FileSink? = null

  /** The recording rests while a menu is open or the app isn't in front. */
  private fun syncRecording() {
    capture?.pause(paused || menus > 0)
  }

  private fun surface(v: View): SurfaceView? = when (v) {
    is SurfaceView -> v
    is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { surface(v.getChildAt(it)) }
    else -> null
  }

  private fun showRecording() = showRetroMenu({ menu ->
    MenuPage("Record Video") {
      val c = captureSettings
      fun <T> pick(label: String, sub: String, all: List<T>, now: T, name: (T) -> String, set: (T) -> Unit): MenuRow {
        val at = all.indexOf(now)
        return MenuRow(label, sub, name(now), step = {
          set(all[Math.floorMod(at + it, all.size)])
          menu.refresh()
        }) {
          menu.choose(label, all.map(name), at) {
            set(all[it])
            menu.refresh()
          }
        }
      }
      val onOff = listOf(false, true)
      val word = { v: Boolean -> if (v) "ON" else "OFF" }
      listOf(
        MenuRow("Start Recording", "Only the game: no buttons, no menus. It rests while a menu is open.") {
          menu.dismiss()
          pad.postDelayed({ startRecording() }, 200)
        },
        pick("Microphone", "Your voice over the game. You can also turn it on and off while recording.", onOff, c.mic, word) { on ->
          if (on) withMic { c.mic = it; menu.refresh() } else c.mic = false
        },
        pick("Game Sound", "The game's own music and sounds.", onOff, c.gameSound, word) { c.gameSound = it },
        pick("Resolution", "The height of the picture, in lines.", c.heights, c.height, { "${it}p (${if (c.wide) (it * 16 / 9 + 7) / 8 * 8 else it * 4 / 3}×$it)" }) { c.height = it },
        pick("Shape", "The game is 4:3. 16:9 adds black sides, for video sites.", onOff, c.wide, { if (it) "16:9" else "4:3" }) { c.wide = it },
        pick("Compression", "H.264 plays everywhere. The others make smaller files.", c.formatNames, c.format, { it }) { c.format = it },
        pick("Profile", "High packs best. Baseline is for very old players.", c.profiles, c.profile, { it.profileName }) { c.profile = it },
        pick("Quality", "How many bits it may use.", CaptureSettings.QUALITIES.indices.toList(), c.quality,
          { "${CaptureSettings.QUALITIES[it]} (${c.bitrate / 100_000 / 10f} Mbit/s)".takeIf { _ -> it == c.quality } ?: CaptureSettings.QUALITIES[it] }) { c.quality = it },
        pick("Pictures per Second", "The game runs at 60.", listOf(30, 60), c.fps, { "$it" }) { c.fps = it },
      )
    }
  })

  private var micAnswer: ((Boolean) -> Unit)? = null

  private fun withMic(then: (Boolean) -> Unit) {
    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
      then(true)
      return
    }
    micAnswer = then
    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), PICK + 1)
  }

  override fun onRequestPermissionsResult(request: Int, what: Array<out String>, results: IntArray) {
    if (request != PICK + 1) return
    val yes = results.firstOrNull() == PackageManager.PERMISSION_GRANTED
    if (!yes) Toast.makeText(this, "Without the microphone permission your voice can't be recorded.", Toast.LENGTH_LONG).show()
    micAnswer?.invoke(yes)
    micAnswer = null
  }

  private fun startRecording(plain: Boolean = false) {
    val s = surface(view)
    if (capture != null || s == null || port == null) return
    if (captureSettings.mic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) captureSettings.mic = false
    try {
      val sink = FileSink(this, "Quest Pad " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(java.util.Date()))
      val c = Capture(s, captureSettings, sink, plain) { why -> runOnUiThread { recordingFailed(why, plain) } }
      c.failedMic = {
        runOnUiThread {
          recordBar?.mic = false
          Toast.makeText(this, "The microphone isn't free.", Toast.LENGTH_LONG).show()
        }
      }
      c.source = gameRect
      recorded = sink
      capture = c
      c.start()
    } catch (e: Exception) {
      Log.e(TAG, "recording", e)
      recordingFailed("${e.javaClass.simpleName} ${e.message.orEmpty()}", plain)
      return
    }
    send("t" to "listen", "on" to true)
    syncRecording()
    val b = RecordBar(this, ::flipMic) { stopRecording() }
    b.mic = captureSettings.mic
    frame.addView(b, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    recordBar = b
    fun tick() {
      if (recordBar !== b) return
      // upright it hangs just under the game
      b.translationY = if (frame.height > frame.width) view.height + 4 * resources.displayMetrics.density else 4 * resources.displayMetrics.density
      val c = capture
      b.time = (c?.time() ?: 0) / 1000
      if (c != null && c.encoded == 0 && c.time() > 4_000_000) {
        recordingFailed("no picture: ${c.frames} drawn, ${c.encoded} encoded ${c.trouble}", plain)
        return
      }
      b.postDelayed(::tick, 200)
    }
    tick()
  }

  /** Once more the plainest way; then say why, exactly. */
  private fun recordingFailed(why: String, plain: Boolean) {
    Log.w(TAG, "recording failed (plain $plain): $why")
    stopRecording(quiet = true)
    if (!plain) {
      pad.postDelayed({ startRecording(true) }, 1500)
      return
    }
    if (!isFinishing) AlertDialog.Builder(this).setTitle("The recording didn't work")
      .setMessage("Try another resolution or compression. If it stays like this, a screenshot of this helps to fix it:\n\n[$why]\n${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${captureSettings.format} ${captureSettings.profile.profileName} ${captureSettings.height}p ${captureSettings.fps}")
      .setPositiveButton("OK", null).show()
  }

  private fun flipMic() {
    val c = capture ?: return
    if (c.micOn) {
      c.micOn = false
      recordBar?.mic = false
      return
    }
    withMic {
      c.micOn = it
      recordBar?.mic = it
    }
  }

  private fun stopRecording(quiet: Boolean = false) {
    val c = capture ?: return
    capture = null
    recordBar?.let(frame::removeView)
    recordBar = null
    send("t" to "listen", "on" to false)
    val made = recorded
    Thread {
      c.stop()
      runOnUiThread {
        if (!quiet && c.encoded > 0) Toast.makeText(applicationContext, "Saved in Movies/Quest Pad: ${made?.name}", Toast.LENGTH_LONG).show()
      }
    }.start()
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
    stopRecording()
    CheatCore.reset()
    CheatCore.send = null
    session?.close()
    super.onDestroy()
  }

  private companion object {
    const val TAG = "QuestPad"
    const val SITE = "https://web.zquestclassic.com/play/"
    const val CHUNK = 393216
    const val PICK = 7
    const val STATE_SLOTS = 5
    /** Time for the quest to be in memory before a cheat writes there. */
    const val AUTO_APPLY_MS = 20_000L
    private var shared: GeckoRuntime? = null

    fun runtime(a: Activity): GeckoRuntime = shared ?: GeckoRuntime.create(
      a.applicationContext, GeckoRuntimeSettings.Builder().consoleOutput(true).build(),
    ).also { shared = it }
  }
}
