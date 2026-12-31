// Part of Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

/**
 * All saved games, save states and added quests in one file, and back. The browser engine keeps the
 * saves for the site's address, so a page there that shows nothing (assets/ext/saves.js) hands them over.
 * What is brought in is put beside what is there: nothing is ever written over.
 */
object SavesFile {
  private const val TAG = "QuestPad"
  private const val PAGE = GameActivity.SITE + "?questpad-saves=1"
  private const val PART = 393216
  /** An added quest as the engine writes it in a save, from its own folder /quests. It goes on only with a save that names the quest so. */
  private const val OWN = "../questpad/"
  private const val INFO = "questpad.json"
  private val main = Handler(Looper.getMainLooper())

  /** Something to tell the player as it is. */
  private class Say(message: String) : Exception(message)

  private class Page(private val session: GeckoSession) {
    var port: WebExtension.Port? = null
    val answers = LinkedBlockingQueue<JSONObject>()
    private var no = 0

    /** From a worker's thread: one question, one answer. */
    fun ask(op: String, vararg kv: Pair<String, Any>): JSONObject {
      val n = ++no
      val m = JSONObject().put("op", op).put("no", n)
      for ((k, v) in kv) m.put(k, v)
      main.post { port?.postMessage(m) }
      while (true) {
        val a = answers.poll(90, TimeUnit.SECONDS) ?: throw IOException("no answer to $op")
        if (a.optInt("no") != n) continue
        if (a.has("error")) throw Say(a.getString("error"))
        return a
      }
    }

    fun send(name: String, from: InputStream) {
      val b = ByteArray(PART)
      while (true) {
        val n = from.readNBytes(b, 0, PART)
        ask("write", "name" to name, "data" to Base64.encodeToString(b, 0, n, Base64.NO_WRAP), "end" to (n < PART))
        if (n < PART) return
      }
    }

    fun close() = session.close()
  }

  /** Runs work on its own thread with the page open, a progress window over it. It gives what to say at the end. */
  private fun run(a: Activity, title: String, done: Runnable, work: (Page, (String) -> Unit) -> Pair<String, String>) {
    val d = a.resources.displayMetrics.density
    val line = TextView(a).apply { text = "Getting ready"; textSize = 16f }
    val box = LinearLayout(a).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = android.view.Gravity.CENTER_VERTICAL
      setPadding((24 * d).toInt(), (16 * d).toInt(), (24 * d).toInt(), (16 * d).toInt())
      addView(ProgressBar(a))
      addView(line.apply { setPadding((16 * d).toInt(), 0, 0, 0) })
    }
    val turn = a.requestedOrientation
    a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
    val window = AlertDialog.Builder(a).setTitle(title).setView(box).setCancelable(false).show()
    val session = GeckoSession()
    val page = Page(session)
    var over = false
    fun end(head: String, text: String) = main.post {
      if (over) return@post
      over = true
      page.close()
      a.requestedOrientation = turn
      if (a.isDestroyed) return@post
      window.dismiss()
      done.run()
      AlertDialog.Builder(a).setTitle(head).setMessage(text).setPositiveButton("OK", null).show()
    }
    val late = Runnable { end("The saves couldn't be opened", "Connect to the internet and try again.") }
    main.postDelayed(late, 40_000)
    val engine = GameActivity.runtime(a)
    session.open(engine)
    engine.webExtensionController.ensureBuiltIn("resource://android/assets/ext/", "bridge@questpad.requestahack").accept({ ext ->
      if (ext == null || over) return@accept
      session.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
        override fun onConnect(p: WebExtension.Port) {
          if (page.port != null) return
          main.removeCallbacks(late)
          page.port = p
          p.setDelegate(object : WebExtension.PortDelegate {
            override fun onPortMessage(message: Any, from: WebExtension.Port) {
              if (message is JSONObject) page.answers.add(message)
            }
          })
          Thread {
            try {
              val (head, text) = work(page) { s -> main.post { line.text = s } }
              Log.i(TAG, "saves: $head $text")
              end(head, text)
            } catch (e: Say) {
              Log.w(TAG, "saves: $e")
              end("That didn't work", e.message!!)
            } catch (e: Exception) {
              Log.w(TAG, "saves", e)
              end("That didn't work", if (e is JSONException || e is java.util.zip.ZipException || e is java.io.EOFException) "The file is damaged." else "The file couldn't be read or written. Try again, or pick another place for it.")
            }
          }.start()
        }
      }, "questpad")
      session.loadUri(PAGE)
    }, { e -> Log.e(TAG, "saves", e); end("That didn't work", "Close Quest Pad and try again.") })
  }

  private fun many(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"

  private fun listed(l: List<String>) = if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString() + " and " + l.last()

  @JvmStatic
  fun backUp(a: Activity, to: Uri, done: Runnable) = run(a, "Backing up", done) { page, say ->
    var whole = false
    try {
      val all = page.ask("list")
      val items = all.getJSONArray("items")
      val saves = all.getInt("saves")
      val states = all.getInt("states")
      val quests = Quests.all(a)
      if (saves == 0 && states == 0 && quests.isEmpty()) throw Say("There is nothing to back up yet.")
      ZipOutputStream(BufferedOutputStream(a.contentResolver.openOutputStream(to, "wt") ?: throw IOException("no file"))).use { zip ->
        zip.setLevel(1) // most of it is packed already
        zip.putNextEntry(ZipEntry(INFO))
        zip.write(JSONObject().put("format", 1).put("saves", saves).put("states", states).toString().toByteArray())
        for ((n, q) in quests.withIndex()) {
          say("Quest ${n + 1} of ${quests.size}")
          zip.putNextEntry(ZipEntry("quests/${q.name}"))
          q.inputStream().use { it.copyTo(zip) }
        }
        for (i in 0 until items.length()) {
          say("Saves, file ${i + 1} of ${items.length()}")
          val item = items.getJSONObject(i)
          val size = item.getLong("size")
          zip.putNextEntry(ZipEntry(item.getString("name")))
          var at = 0L
          while (at < size) {
            val b = Base64.decode(page.ask("read", "i" to i, "from" to at, "size" to PART).getString("data"), Base64.NO_WRAP)
            if (b.isEmpty()) throw IOException("cut short")
            zip.write(b)
            at += b.size
          }
        }
        zip.closeEntry()
      }
      whole = true
      "Backed up" to "The file holds " + listed(listOfNotNull(
        many(saves, "saved game"), many(states, "save state"), if (quests.isEmpty()) null else many(quests.size, "quest") + " you added",
      )) + "."
    } finally {
      if (!whole) runCatching { DocumentsContract.deleteDocument(a.contentResolver, to) } // no half a backup
    }
  }

  private fun nameOf(c: Context, uri: Uri): String =
    runCatching {
      c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "imported.sav"

  @JvmStatic
  fun bringIn(a: Activity, from: Uri, done: Runnable) = run(a, "Bringing in saves", done) { page, say ->
    BufferedInputStream(a.contentResolver.openInputStream(from) ?: throw IOException("no file")).use { file ->
      file.mark(16)
      val head = file.readNBytes(4)
      file.reset()
      when {
        head.size == 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() -> restore(a, page, file, say)
        else -> import(a, page, file, nameOf(a, from))
      }
    }
  }

  private fun restore(a: Activity, page: Page, file: InputStream, say: (String) -> Unit): Pair<String, String> {
    var quests = 0
    ZipInputStream(file).use { zip ->
      val first = zip.nextEntry
      if (first?.name != INFO) throw Say("That .zip isn't a Quest Pad backup.")
      if (JSONObject(String(zip.readBytes())).optInt("format") != 1) throw Say("A newer Quest Pad made this backup. Update the app, then try again.")
      var n = 0
      while (true) {
        val e = zip.nextEntry ?: break
        say("File ${++n}")
        if (!e.name.startsWith("quests/")) {
          page.send(e.name, zip)
          continue
        }
        val name = e.name.substring(7)
        if (name != Quests.clean(name)) continue
        val to = File(Quests.dir(a), name)
        if (to.exists()) continue
        val tmp = File(a.cacheDir, "restore.tmp")
        tmp.outputStream().use { zip.copyTo(it) }
        tmp.copyTo(to)
        tmp.delete()
        quests++
      }
    }
    val r = finish(a, page)
    val got = listOfNotNull(
      if (r.getInt("saves") > 0) many(r.getInt("saves"), "saved game") else null,
      if (r.getInt("states") > 0) many(r.getInt("states"), "save state") else null,
      if (quests > 0) many(quests, "quest") else null,
    )
    val more = listOfNotNull(
      if (got.isEmpty()) "Everything in this backup is already on the phone." else "Brought back " + listed(got) + ".",
      if (r.getInt("same") > 0 && got.isNotEmpty()) "The rest was already here." else null,
      if (r.getInt("full") > 0) many(r.getInt("full"), "save state") + " didn't fit, because all five slots of that quest are in use." else null,
    )
    return "Restored" to more.joinToString(" ")
  }

  /** What the first screen asks by: how many saves each quest has. */
  private fun finish(a: Activity, page: Page): JSONObject {
    val r = page.ask("finish")
    val now: JSONArray = r.getJSONArray("now")
    val prefs = a.getSharedPreferences("saves", Context.MODE_PRIVATE).edit()
    for (i in 0 until now.length()) {
      val of = now.getJSONObject(i).getString("of")
      val key = if (of.startsWith("/questpad/")) of.substring(10) else if (of.matches(Regex("[a-z0-9]+/[0-9]+"))) "quests/$of" else continue
      prefs.putInt(key, now.getJSONObject(i).getInt("n"))
    }
    prefs.apply()
    return r
  }

  private fun import(a: Activity, page: Page, file: InputStream, name: String): Pair<String, String> {
    page.send("import", file)
    val s = page.ask("look")
    when (s.optString("why")) {
      "old" -> throw Say("This isn't a save file Quest Pad can read. If an older Zelda Classic made it, open it once in the newest ZQuest Classic on a computer, save there, and bring in that file.")
      "several" -> throw Say("This file holds several saves in one. Open it once in the newest ZQuest Classic on a computer, which makes one file of each, and bring those in.")
      "other" -> throw Say("This file isn't a ZQuest Classic save.")
    }
    val path = s.getString("path")
    val of = s.optString("of")
    val its = path.replace('\\', '/').substringAfterLast('/')
    val site = of.matches(Regex("[a-z][a-z0-9]*/[0-9]+"))
    val downloaded = Downloads.all(a, false)
    val online = LinkedHashMap<String, String>() // "purezc/618": its name
    if (site) online[of] = downloaded.optJSONObject("quests/$of")?.optString("name") ?: its.removeSuffix(".qst")
    // the player's own quests first, the one with the save's own file name at the top
    val own = Quests.all(a).sortedByDescending { it.name.equals(Quests.clean(its), true) }
    val names = own.map { Quests.title(it) } + online.values.map { "$it (online quest)" }
    if (names.isEmpty()) throw Say("This save is for $its. Add that quest first, then bring in the save.")
    val chosen = LinkedBlockingQueue<Int>()
    main.post {
      AlertDialog.Builder(a).setTitle("Which quest is this save for?\nIt was made with $its")
        .setItems(names.toTypedArray()) { _, i -> chosen.add(i) }
        .setNegativeButton("Cancel") { _, _ -> chosen.add(-1) }
        .setOnCancelListener { chosen.add(-1) }.show()
    }
    val i = chosen.take()
    if (i < 0) return "Nothing was changed" to "The save wasn't brought in."
    val as0 = if (name.endsWith(".sav", true)) name else "$name.sav"
    if (i < own.size) page.ask("put", "name" to as0, "path" to OWN + own[i].name) else page.ask("put", "name" to as0)
    val r = finish(a, page)
    return "Save brought in" to if (r.getInt("same") > 0) "It was already on the phone." else "Open ${names[i].removeSuffix(" (online quest)")} to play it. If that quest has other saves, choose it from the list."
  }
}
