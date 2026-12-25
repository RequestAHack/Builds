// From hakuX Cheats (based on hakuX, https://github.com/rfandango/hakuX), changed for Quest Pad.
// GPL-3.0-or-later.
package com.requestahack.questpad.cheats

import android.net.Uri

/**
 * The in-game menu's Cheats, laid out and named as RetroArch's Quick Menu >
 * Cheats: the search, the list, each cheat's details, cheat files; and the
 * memory editor.
 *
 * pickFile: a document to read (save false) or to make (its name), then its
 * address.
 */
class CheatMenu(
  private val session: CheatSession,
  private val gameName: String,
  private val pickFile: (save: Boolean, name: String, done: (Uri) -> Unit) -> Unit,
) {
  private lateinit var menu: RetroMenu
  private val cheats get() = session.cheats

  /* the search's settings, kept while the game runs */
  private var size = ItemSize.BIT8
  private var bigEndian = false
  private var exact = 0
  private var plus = 0
  private var minus = 0
  private var typedFor = ItemSize.BIT8

  /** Its first screen, in the menu m. */
  fun root(m: RetroMenu): MenuPage {
    menu = m
    return cheatsPage()
  }

  private fun onOff(v: Boolean) = if (v) "ON" else "OFF"

  /** The list changed: kept, and to the game now unless Apply Changes is to. */
  private fun changed(toggle: Boolean = false) {
    session.save()
    if (toggle && session.applyAfterToggle) session.apply()
    menu.refresh()
  }

  // ---------------------------------------------------------------- Cheats

  private fun cheatsPage() = MenuPage("Cheats") {
    val rows = mutableListOf(
      MenuRow("Start or Continue Cheat Search", "Scan memory to create new cheats.") { menu.open(search) },
      MenuRow("Memory Editor", "View and change the game's memory.") { menu.open(memory(0x00000400, ItemSize.BIT8)) },
      MenuRow("Load Cheat File (Replace)", "Load a cheat file and replace existing cheats.") { load(true) },
      MenuRow("Load Cheat File (Append)", "Load a cheat file and append to existing cheats.") { load(false) },
      MenuRow("Reload Game Specific Cheats", "Reload all existing cheats.") {
        session.reload()
        session.apply()
        menu.refresh()
      },
      MenuRow("Save Cheat File As", "Save current cheats as a cheat file.") { saveAs() },
      MenuRow("Add New Cheat to Top", "Prepend a cheat to the list.") { add(0, Cheat()) },
      MenuRow("Add New Cheat to Bottom", "Append a cheat to the list.") { add(cheats.size, Cheat()) },
      MenuRow("Delete All Cheats", "Clear the cheat list.") {
        if (cheats.isNotEmpty()) menu.confirm("Delete all ${cheats.size} cheats?") {
          cheats.clear()
          session.apply()
          changed()
        }
      },
      toggle("Auto-Apply Cheats During Game Load", "Off is safer: an address can hold something else next time.", session.autoApply) {
        session.autoApply = it
      },
      toggle("Apply After Toggle", "Apply cheat immediately after toggling.", session.applyAfterToggle) {
        session.applyAfterToggle = it
      },
      MenuRow("Apply Changes", "Cheat changes will take effect immediately.") {
        session.apply()
        menu.say("Cheats applied.")
      },
    )
    cheats.forEachIndexed { i, c ->
      rows += MenuRow(
        "Cheat #$i: ${c.title()}",
        if (c.emulatorCode) "A code for another emulator: it can't run here." else null,
        onOff(c.enabled),
        step = {
          c.enabled = !c.enabled
          changed(toggle = true)
        },
      ) { menu.open(details(c)) }
    }
    rows
  }

  private fun toggle(label: String, sub: String?, now: Boolean, set: (Boolean) -> Unit): MenuRow {
    val flip = {
      set(!now)
      menu.refresh()
    }
    return MenuRow(label, sub, onOff(now), step = { flip() }, tap = flip)
  }

  private fun add(at: Int, c: Cheat) {
    if (cheats.size >= CheatFile.MAX) {
      menu.say("The list is full.")
      return
    }
    cheats.add(at, c)
    changed()
  }

  private fun load(replace: Boolean) = pickFile(false, "") { uri ->
    menu.work("Loading…", {
      val text = menu.activity.contentResolver.openInputStream(uri)?.use { s ->
        val b = s.readNBytesCompat(FILE_MAX)
        String(b, Charsets.UTF_8)
      }
      text?.let(CheatFile::read)
    }) { read ->
      if (read == null) {
        menu.say("That isn't a RetroArch cheat file (.cht).")
        return@work
      }
      if (replace) cheats.clear()
      cheats += read.take(CheatFile.MAX - cheats.size)
      changed(toggle = true)
      menu.say("${read.size} cheats loaded.")
    }
  }

  private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16384)
    while (out.size() < max) {
      val n = read(buf)
      if (n < 0) break
      out.write(buf, 0, n)
    }
    return out.toByteArray()
  }

  private fun saveAs() = pickFile(true, "$gameName.cht") { uri ->
    val text = CheatFile.write(cheats)
    menu.work("Saving…", {
      val s = menu.activity.contentResolver.openOutputStream(uri, "wt") ?: error("The file can't be written.")
      s.use { it.write(text.toByteArray()) }
    }) { menu.say("Cheat file saved.") }
  }

  // ---------------------------------------------------------------- search

  private val search = MenuPage("Start or Continue Cheat Search") {
    val (running, item, be, left) = CheatCore.searchState().toList()
    val active = running != 0L
    val rows = mutableListOf(
      MenuRow(
        "Start or Restart Cheat Search",
        if (active) "Tap to start over. The arrows change the bit-size of the next search."
        else "Tap to start. The arrows change the bit-size.",
        size.title,
        step = { by ->
          size = ItemSize.entries[Math.floorMod(size.ordinal + by, ItemSize.entries.size)]
          menu.refresh()
        },
      ) { start() },
      toggle("Big Endian", "Big Endian: 258 = 0x0102, Little Endian: 258 = 0x0201", bigEndian) { bigEndian = it },
    )
    if (!active) return@MenuPage rows

    val now = ItemSize.entries[item.toInt()]
    // values typed for another size are cut to this one's
    fun fit(v: Int) = if (now.bits < 32) v and now.max.toInt() else v
    fun pass(label: String, op: SearchOp) =
      MenuRow("Search Memory for Values", label) { run(op, 0) }
    fun passBy(label: String, op: SearchOp, v: Int, set: (Int) -> Unit) = MenuRow(
      "Search Memory for Values", "Tap to search or type a value. The arrows change it.", "$label${now.show(v)}",
      step = {
        set(now.step(v, it))
        menu.refresh()
      },
    ) {
      menu.pick("$label${now.show(v)}", listOf(
        "Search" to { run(op, v) },
        "Type the value" to {
          menu.askValue("Value", now, v) { typed ->
            set(typed)
            menu.refresh()
          }
        },
      ))
    }
    rows += MenuRow("$left matches", "${now.title.substringBefore(',')}${if (be != 0L) ", big endian" else ""}. " +
      "Play until the value changes, then come back and search again.")
    rows += passBy("Equal to ", SearchOp.EXACT, fit(exact)) { exact = it }
    rows += pass("Less Than Before", SearchOp.LT)
    rows += pass("Less Than or Equal to Before", SearchOp.LTE)
    rows += pass("Greater Than Before", SearchOp.GT)
    rows += pass("Greater Than or Equal to Before", SearchOp.GTE)
    rows += pass("Equal to Before", SearchOp.EQ)
    rows += pass("Not Equal to Before", SearchOp.NEQ)
    rows += passBy("Equal to Before +", SearchOp.EQPLUS, fit(plus)) { plus = it }
    rows += passBy("Equal to Before -", SearchOp.EQMINUS, fit(minus)) { minus = it }
    rows += MenuRow("Add $left Matches to the List") { addMatches(now, be != 0L, left) }

    val page = CheatCore.searchPage(0, SHOWN)
    for (i in 0 until page.size / 5) {
      val (number, address, mask, before, cur) = page.slice(i * 5 until i * 5 + 5)
      rows += MenuRow(
        "Match Address: %08X".format(address) + if (now.bits < 8) " Mask: %02X".format(mask) else "",
        null,
        if (before == cur) now.show(cur) else "${now.show(before)} → ${now.show(cur)}",
      ) {
        menu.pick("%08X".format(address), listOf(
          "Create Code Match #$i" to {
            add(cheats.size, match(now, be != 0L, address, mask, cur))
            menu.say("Cheat #${cheats.lastIndex} added.")
          },
          "Browse Address: %08X".format(address) to { menu.open(memory(address, now)) },
          "Delete Match #$i" to {
            CheatCore.searchDelete(number)
            menu.refresh()
          },
        ))
      }
    }
    if (left > SHOWN) rows += MenuRow("The first $SHOWN of $left matches are shown.")
    rows
  }

  private fun match(size: ItemSize, be: Boolean, address: Int, mask: Int, value: Int) =
    Cheat(size = size, bigEndian = be, address = address, mask = mask, value = value)

  private fun start() {
    val s = size
    val be = bigEndian
    if ((typedFor == ItemSize.FLOAT) != (s == ItemSize.FLOAT)) {
      // a whole number's bits aren't that number as a float
      exact = 0
      plus = 0
      minus = 0
    }
    typedFor = s
    menu.work("Reading the game's memory…", { CheatCore.searchStart(s.ordinal, be) }) { n ->
      if (n < 0) menu.say(CheatCore.error ?: "It didn't work.")
      menu.refresh()
    }
  }

  private fun run(op: SearchOp, value: Int) =
    menu.work("Searching…", { CheatCore.searchRun(op.ordinal, value) }) { n ->
      menu.say("$n matches")
      menu.refresh()
    }

  /** All of them, off, as RetroArch: no more than 100 cheats that way. */
  private fun addMatches(size: ItemSize, be: Boolean, left: Long) {
    if (left == 0L) return
    if (left + cheats.size > ADD_MAX) {
      menu.say("Too many matches: the list takes $ADD_MAX. Search again to narrow them down.")
      return
    }
    val page = CheatCore.searchPage(0, ADD_MAX)
    for (i in 0 until page.size / 5) {
      cheats += match(size, be, page[i * 5 + 1], page[i * 5 + 2], page[i * 5 + 4])
    }
    changed()
    menu.say("${page.size / 5} cheats added.")
  }

  // --------------------------------------------------------------- details

  private fun details(c: Cheat): MenuPage = MenuPage({ "Cheat Details" }) {
    val rows = mutableListOf<MenuRow>()
    fun number(label: String, sub: String?, v: Int, size: ItemSize = ItemSize.BIT32, shown: String = size.show(v), set: (Int) -> Unit) {
      rows += MenuRow(label, sub, shown, step = {
        set(size.step(v, it))
        changed()
      }) {
        menu.askValue(label, size, v) {
          set(it)
          changed()
        }
      }
    }
    fun list(label: String, sub: String?, options: List<String>, v: Int, set: (Int) -> Unit) {
      rows += MenuRow(label, sub, options.getOrElse(v) { "$v" }, step = {
        set(Math.floorMod(v + it, options.size))
        changed()
      }) {
        menu.choose(label, options, v) {
          set(it)
          changed()
        }
      }
    }
    val at = cheats.indexOfFirst { it === c }
    rows += MenuRow("Index", "Cheat position in list.", "$at", step = { by ->
      val to = at + by
      if (to in cheats.indices) {
        cheats.add(to, cheats.removeAt(at))
        changed()
      }
    })
    rows += MenuRow("Enabled", null, onOff(c.enabled), step = {
      c.enabled = !c.enabled
      changed(toggle = true)
    }) {
      c.enabled = !c.enabled
      changed(toggle = true)
    }
    rows += MenuRow("Description", null, c.desc) {
      menu.ask("Description", c.desc, false) {
        c.desc = it.trim()
        changed()
        true
      }
    }
    if (c.emulatorCode) {
      rows += MenuRow("Code", "A code for another emulator: it can't run here.", c.code)
    } else {
      list("Memory Search Size", null, ItemSize.entries.map { it.title }, c.size.ordinal) {
        c.size = ItemSize.entries[it]
        if (c.size.bits < 32) c.value = c.value and c.size.max.toInt()
        // sizes under 8 bits: the byte's lowest ones, to be moved with the mask
        c.mask = if (c.size.bits < 8) c.size.max.toInt() else 0xFF
      }
      list("Type", null, CHEAT_TYPES, c.type) { c.type = it }
      number("Value", null, c.value, c.size) { c.value = it }
      rows += MenuRow("Memory Address", null, "%08X".format(c.address), step = {
        c.address += it * c.size.bytes
        changed()
      }) {
        menu.askAddress(c.address) {
          c.address = it
          changed()
        }
      }
      list("Pointer", "The address holds a pointer: the value is where it leads.",
        listOf("OFF") + (1..Cheat.MAX_OFFSETS).map { if (it == 1) "1 offset" else "$it offsets" }, c.offsets.size) { n ->
        c.offsets = List(n) { c.offsets.getOrElse(it) { 0 } }
      }
      c.offsets.forEachIndexed { i, off ->
        fun set(v: Int) {
          c.offsets = c.offsets.toMutableList().also { it[i] = v }
          changed()
        }
        rows += MenuRow("Pointer Offset ${i + 1}", null, "+%X".format(off), step = { set(off + it * c.size.bytes) }) {
          menu.askHex("Pointer Offset ${i + 1}", off, "%X") { set(it) }
        }
      }
      val real = if (c.offsets.isEmpty()) c.address else
        CheatCore.pointerResolve(c.address, c.offsets.toIntArray()).let { if (it < 0) null else it.toInt() }
      if (real == null) {
        rows += MenuRow("The pointer leads nowhere now", "The game hasn't loaded what it leads to. The cheat waits until it does.")
      } else {
        rows += MenuRow("Browse Address: %08X".format(real)) { menu.open(memory(real, c.size)) }
      }
      if (c.size.bits < 8) {
        number("Memory Address Mask", "Address bitmask when Memory Search Size < 8-bit.", c.mask, ItemSize.BIT8) { c.mask = it }
      }
      rows += toggle("Big Endian", "Big Endian: 258 = 0x0102, Little Endian: 258 = 0x0201", c.bigEndian) {
        c.bigEndian = it
        session.save()
      }
      number(
        "Number of Iterations",
        "The number of times the cheat will be applied. Use with the other two 'Iteration' options to affect large areas of memory.",
        c.repeat, shown = "${c.repeat}",
      ) { c.repeat = it.coerceIn(1, 65536) }
      number(
        "Address Increase Each Iteration",
        "After each iteration the 'Memory Address' will be increased by this number times the 'Memory Search Size'.",
        c.addAddress, shown = Integer.toUnsignedString(c.addAddress),
      ) { c.addAddress = it }
      number(
        "Value Increase Each Iteration", "After each iteration the 'Value' will be increased by this amount.",
        c.addValue, c.size,
      ) { c.addValue = it }
    }
    rows += MenuRow("Add New Cheat After This") { addSaying(at + 1, Cheat()) }
    rows += MenuRow("Add New Cheat Before This") { addSaying(at, Cheat()) }
    rows += MenuRow("Copy This Cheat After") { addSaying(at + 1, c.copy()) }
    rows += MenuRow("Copy This Cheat Before") { addSaying(at, c.copy()) }
    rows += MenuRow("Remove This Cheat") {
      cheats.removeAt(at)
      menu.back()
      changed(toggle = true)
    }
    rows += MenuRow("Apply Changes", "Cheat changes will take effect immediately.") {
      session.apply()
      menu.say("Cheats applied.")
    }
    rows
  }

  private fun addSaying(at: Int, c: Cheat) {
    add(at, c)
    menu.say("Cheat #$at added.")
  }

  // ---------------------------------------------------------------- memory

  private fun memory(address: Int, size: ItemSize) = MemoryPage(address, size) { at, s, v ->
    add(cheats.size, Cheat(size = s, address = at, value = v))
    menu.say("Cheat #${cheats.lastIndex} added.")
  }

  private companion object {
    const val SHOWN = 100
    const val ADD_MAX = 100
    const val FILE_MAX = 4 shl 20
  }
}
