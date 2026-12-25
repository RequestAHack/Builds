package com.requestahack.questpad

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import com.requestahack.questpad.OnScreenController.Button
import com.requestahack.questpad.OnScreenController.Stick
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
    val now = setOfNotNull(
      "ArrowLeft".takeIf { x < -part }, "ArrowRight".takeIf { x > part },
      "ArrowUp".takeIf { y < -part }, "ArrowDown".takeIf { y > part },
    )
    if (now.isNotEmpty()) engineMenu(false)
    for (c in this.stick - now) key(c, false)
    for (c in now - this.stick) key(c, true)
    this.stick = now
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
    /** Time for the quest to be in memory before a cheat writes there. */
    const val AUTO_APPLY_MS = 20_000L
    private var shared: GeckoRuntime? = null

    fun runtime(a: Activity): GeckoRuntime = shared ?: GeckoRuntime.create(
      a.applicationContext, GeckoRuntimeSettings.Builder().consoleOutput(true).build(),
    ).also { shared = it }
  }
}
