package com.requestahack.questpad.cheats

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * The menus' way to the cheat engine (assets/ext/engine.js), which runs
 * beside the game in the page. What the UI thread reads is what came with
 * the last answer; the searches wait for theirs, off that thread.
 */
object CheatCore {
  /** Set by the game's screen: a message to the page. */
  var send: ((JSONObject) -> Unit)? = null
  /** More memory is here to show: the editor's, else the menu's. */
  var onMemory: (() -> Unit)? = null
  var onMemoryElse: (() -> Unit)? = null
  /** Why the last search didn't go. */
  @Volatile var error: String? = null
    private set

  private const val BLOCK = 4096
  private const val WAIT_S = 180L
  private val ui = Handler(Looper.getMainLooper())
  private val waiting = HashMap<Int, (JSONObject) -> Unit>()
  private var next = 1
  @Volatile private var size = 0L
  @Volatile private var state = LongArray(4)
  @Volatile private var page = IntArray(0)
  /** Memory as it came, by block; null: asked for. */
  private val blocks = HashMap<Long, IntArray?>()

  /** An answer from the page (UI thread). */
  fun received(m: JSONObject) {
    waiting.remove(m.optInt("id"))?.invoke(m)
  }

  /** The game's page is new or gone (UI thread). */
  fun reset() {
    val left = waiting.values.toList()
    waiting.clear()
    for (w in left) w(JSONObject().put("error", "The game was closed."))
    blocks.clear()
    size = 0
    state = LongArray(4)
    page = IntArray(0)
    ways = IntArray(0)
    pointerRemembered = -1
  }

  /** UI thread. */
  private fun ask(m: JSONObject, done: (JSONObject) -> Unit) {
    val to = send
    if (to == null) {
      done(JSONObject().put("error", "The game hasn't started yet."))
      return
    }
    val id = next++
    waiting[id] = done
    to(m.put("t", "cheat").put("id", id))
  }

  private fun op(name: String) = JSONObject().put("op", name)

  private fun keep(m: JSONObject) {
    error = m.optString("error").ifEmpty { null }
    m.optJSONArray("search")?.let { a -> state = LongArray(4) { a.optLong(it) } }
    if (m.has("kept")) pointerRemembered = m.optLong("kept", -1)
    m.optJSONArray("ways")?.let { a -> ways = IntArray(a.length()) { a.optLong(it).toInt() } }
    m.optJSONArray("page")?.let { a -> page = IntArray(a.length()) { a.optLong(it).toInt() } }
    if (m.optLong("size") > 0) size = m.optLong("size")
    Log.i("QuestPad", "cheats: memory $size search ${state.toList()} first ${page.take(5)} ${error.orEmpty()}")
    if (Log.isLoggable("QuestPadTest", Log.DEBUG)) { // the phone test turns this on
      Log.d("QuestPadTest", "matches " + (0 until page.size / 5).joinToString(" ") { "%X=%d".format(page[it * 5 + 1], page[it * 5 + 4]) })
    }
  }

  /** Not on the UI thread: it waits. */
  private fun wait(m: JSONObject): Boolean {
    val answer = CompletableFuture<JSONObject>()
    ui.post { ask(m) { answer.complete(it) } }
    keep(answer.get(WAIT_S, TimeUnit.SECONDS))
    return error == null
  }

  /** The menu opens: memory as it is now, then done. */
  fun update(done: () -> Unit) {
    blocks.clear()
    ask(op("state")) {
      keep(it)
      done()
    }
  }

  /** A new search: how many items it starts with, -1 when it can't. */
  fun searchStart(item: Int, bigEndian: Boolean): Long =
    if (wait(op("start").put("item", item).put("be", bigEndian))) state[3] else -1

  /** A pass, the matches left. */
  fun searchRun(op: Int, value: Int): Long {
    if (!wait(op("run").put("how", op).put("value", value))) error(error ?: "It didn't work.")
    return state[3]
  }

  /** {1 while there is a search, its item, big endian, its matches}. */
  fun searchState(): LongArray = state

  /** The first matches: {number, address, mask, before, now} each. */
  fun searchPage(first: Int, max: Int): IntArray =
    page.copyOfRange(minOf(first * 5, page.size), minOf((first + max) * 5, page.size))

  fun searchDelete(number: Int) {
    val i = (0 until page.size / 5).firstOrNull { page[it * 5] == number } ?: return
    page = page.copyOfRange(0, i * 5) + page.copyOfRange(i * 5 + 5, page.size)
    state = state.copyOf().also { it[3]-- }
    ask(op("delete").put("unit", number.toLong() and 0xFFFFFFFFL)) { keep(it) }
  }

  /** Bytes from an address, -1 where there is no memory or it isn't here yet (onMemory then says when). */
  fun peek(address: Int, length: Int): IntArray {
    val from = address.toLong() and 0xFFFFFFFFL
    return IntArray(length) { i ->
      val at = from + i
      val b = at / BLOCK
      if (at < size && b !in blocks) fetch(b)
      if (at < size) blocks[b]?.getOrNull((at % BLOCK).toInt()) ?: -1 else -1
    }
  }

  private fun fetch(b: Long) {
    blocks[b] = null
    ask(op("peek").put("at", b * BLOCK).put("length", BLOCK)) { m ->
      m.optJSONArray("bytes")?.let { a ->
        blocks[b] = IntArray(a.length()) { a.optInt(it) }
        (onMemory ?: onMemoryElse)?.invoke()
      }
    }
  }

  /** Bytes written; false: no memory there. */
  fun poke(address: Int, bytes: ByteArray): Boolean {
    val from = address.toLong() and 0xFFFFFFFFL
    if (from + bytes.size > size) return false
    val a = JSONArray()
    bytes.forEachIndexed { i, v ->
      a.put(v.toInt() and 0xFF)
      blocks[(from + i) / BLOCK]?.set(((from + i) % BLOCK).toInt(), v.toInt() and 0xFF)
    }
    ask(op("poke").put("at", from).put("bytes", a)) {}
    return true
  }

  /** The whole table of cheats (Cheat.words). */
  fun setCheats(words: IntArray) {
    val a = JSONArray()
    for (w in words) a.put(w)
    ask(op("cheats").put("words", a)) {}
  }

  @Volatile private var ways = IntArray(0)

  /** The pointer search's first moment: where the value was then, or -1. It outlasts the game. */
  @Volatile var pointerRemembered = -1L
    private set

  /** Keeps this moment for the value at address. */
  fun pointerRemember(address: Int): Boolean = wait(op("ptrkeep").put("at", address.toLong() and 0xFFFFFFFFL))

  /** The ways that led there then and lead to address now: how many, -1 when it can't look. */
  fun pointerFind(address: Int, maxOffset: Int, levels: Int): Int =
    if (wait(op("ptrfind").put("at", address.toLong() and 0xFFFFFFFFL).put("offset", maxOffset).put("levels", levels))) ways.size / 8 else -1

  /** Only the ways that lead to address now stay: how many. */
  fun pointerCheck(address: Int): Int =
    if (wait(op("ptrcheck").put("at", address.toLong() and 0xFFFFFFFFL))) ways.size / 8 else -1

  /** {base, 1 if the engine's own fixed memory, how many offsets, five offsets} each. */
  fun pointerWays(): IntArray = ways

  /** Where a base and its offsets lead now, or -1 (also while it isn't known yet). */
  fun pointerResolve(base: Int, offsets: IntArray): Long {
    var at = base.toLong() and 0xFFFFFFFFL
    for (off in offsets) {
      val b = peek(at.toInt(), 4)
      if (b.any { it < 0 }) return -1
      val p = b[0].toLong() or (b[1].toLong() shl 8) or (b[2].toLong() shl 16) or (b[3].toLong() shl 24)
      if (p == 0L) return -1
      at = p + off
    }
    return if (at in 0 until size) at else -1
  }
}
