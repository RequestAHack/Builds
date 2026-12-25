// From hakuX Cheats (based on hakuX, https://github.com/rfandango/hakuX), changed for Quest Pad.
// GPL-3.0-or-later.
package com.requestahack.questpad.cheats

import java.util.Locale

/** What a cheat or a search looks at (assets/ext/engine.js NC_ITEM_*; RetroArch's numbers but for the float). */
enum class ItemSize(val title: String, val bits: Int, val max: Long) {
  BIT1("1-Bit, Maximum Value = 0x01", 1, 0x1),
  BIT2("2-Bit, Maximum Value = 0x03", 2, 0x3),
  BIT4("4-Bit, Maximum Value = 0x0F", 4, 0xF),
  BIT8("8-Bit, Maximum Value = 0xFF", 8, 0xFF),
  BIT16("16-Bit, Maximum Value = 0xFFFF", 16, 0xFFFF),
  BIT32("32-Bit, Maximum Value = 0xFFFFFFFF", 32, 0xFFFFFFFF),
  FLOAT("32-Bit Float", 32, 0xFFFFFFFF);

  /** Bytes from one address to the next. */
  val bytes get() = maxOf(1, bits / 8)

  /** The value kept in an Int's bits (a float's own), as RetroArch shows it: decimal and hexadecimal. */
  fun show(bits: Int): String =
    if (this == FLOAT) number(Float.fromBits(bits)) else "%s (%X)".format(Locale.ROOT, Integer.toUnsignedString(bits), bits)

  /** The value alone, to edit. */
  fun plain(bits: Int): String =
    if (this == FLOAT) number(Float.fromBits(bits)) else Integer.toUnsignedString(bits)

  /** Typed text to the value's bits: decimal, 0x hexadecimal, a negative number; null when it doesn't fit. */
  fun parse(text: String): Int? {
    val t = text.trim()
    val hex = t.startsWith("0x", ignoreCase = true)
    if (this == FLOAT && !hex) {
      return t.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }?.toRawBits()
    }
    val v = (if (hex) t.drop(2).toLongOrNull(16) else t.toLongOrNull()) ?: return null
    return when {
      v in 0..max -> v.toInt()
      v < 0 && !hex && v >= -(max / 2 + 1) -> (v and max).toInt()
      else -> null
    }
  }

  /** The value a step up or down, round at the ends. */
  fun step(bits: Int, by: Int): Int =
    if (this == FLOAT) (Float.fromBits(bits) + by).toRawBits() else ((bits.toLong() and 0xFFFFFFFF) + by and max).toInt()

  /** The value as the bytes in memory (sizes under 8 bits: one byte). */
  fun toBytes(value: Int, bigEndian: Boolean): ByteArray =
    ByteArray(bytes) { i -> (value ushr 8 * if (bigEndian) bytes - 1 - i else i).toByte() }

  /** The other way; null where a byte has no memory (-1). */
  fun ofBytes(b: List<Int>, bigEndian: Boolean): Int? {
    if (b.size < bytes || b.take(bytes).any { it < 0 }) return null
    var v = 0
    for (i in 0 until bytes) v = v or (b[i] shl 8 * if (bigEndian) bytes - 1 - i else i)
    return v
  }

  private fun number(f: Float) = if (f == Math.rint(f.toDouble()).toFloat() && Math.abs(f) < 1e7f) f.toLong().toString() else f.toString()
}

/** The search's passes (assets/ext/engine.js NC_SEARCH_*), RetroArch's. */
enum class SearchOp { EXACT, LT, LTE, GT, GTE, EQ, NEQ, EQPLUS, EQMINUS }

/** cheat_type, in RetroArch's order. */
val CHEAT_TYPES = listOf(
  "<Disabled>", "Set to Value", "Increase by Value", "Decrease by Value",
  "Run Next Cheat If Value = Memory", "Run Next Cheat If Value != Memory",
  "Run Next Cheat If Value < Memory", "Run Next Cheat If Value > Memory",
)

/** rumble_type, in RetroArch's order. */
val RUMBLE_TYPES = listOf(
  "<Disabled>", "Changes", "Does Not Change", "Increases", "Decreases",
  "= Rumble Value", "!= Rumble Value", "< Rumble Value", "> Rumble Value",
  "Increases by Rumble Value", "Decreases by Rumble Value",
)

/** A cheat as RetroArch has them. Values are in the bits of an Int, a float's its own. */
data class Cheat(
  var desc: String = "",
  var enabled: Boolean = false,
  var size: ItemSize = ItemSize.BIT8,
  var type: Int = 1,
  var value: Int = 0,
  var address: Int = 0,
  /** Sizes under 8 bits: which of the byte's bits. */
  var mask: Int = 0xFF,
  var bigEndian: Boolean = false,
  var repeat: Int = 1,
  var addAddress: Int = 1,
  var addValue: Int = 0,
  var rumbleType: Int = 0,
  var rumbleValue: Int = 0,
  var rumblePort: Int = 0,
  var rumbleStrength1: Int = 0,
  var rumbleMs1: Int = 0,
  var rumbleStrength2: Int = 0,
  var rumbleMs2: Int = 0,
  /**
   * A pointer cheat's offsets: address holds a pointer, the first offset
   * from where it points is the next pointer or, the last one, the value.
   * Empty: the value is at address.
   */
  var offsets: List<Int> = emptyList(),
  /** A code for the emulator core itself (handler 0: Game Genie and the like): kept in the file, not run here. */
  var code: String = "",
  var emulatorCode: Boolean = false,
) {
  /** Its line in the list: what it is called, else what it does. */
  fun title(): String = desc.ifEmpty { if (emulatorCode) code else way(address, offsets) }

  /** Its part of CheatCore.setCheats (assets/ext/engine.js NcUserCheat); off, it does nothing but keeps its place. */
  fun words(): IntArray {
    val on = enabled && !emulatorCode
    return intArrayOf(
      size.ordinal, if (on) type else 0, if (bigEndian) 1 else 0, if (size.bits < 8) mask else 0xFF,
      address, value, repeat, addAddress, addValue,
      if (on) rumbleType else 0, rumbleValue, rumblePort, rumbleStrength1, rumbleMs1, rumbleStrength2, rumbleMs2,
      offsets.size, *IntArray(MAX_OFFSETS) { offsets.getOrElse(it) { 0 } },
    )
  }

  companion object {
    /** assets/ext/engine.js NC_UC_POINTERS. */
    const val MAX_OFFSETS = 5
    const val WORDS = 17 + MAX_OFFSETS

    /** An address, or a pointer's way: 0034A5C8 → +20 → +1C4. */
    fun way(address: Int, offsets: List<Int>) = "%08X".format(address) + offsets.joinToString("") { " → +%X".format(it) }
  }
}

/** RetroArch's cheat files (.cht), read and written. */
object CheatFile {
  /** RetroArch has no float: a 32-bit value with the float's bits for it, and this key for hakuX. */
  private const val FLOAT_KEY = "hakux_float"

  /** Nor pointers: their offsets, in hexadecimal. */
  private const val POINTER_KEY = "hakux_pointer"

  fun write(cheats: List<Cheat>): String = buildString {
    append("cheats = \"${cheats.size}\"\n")
    cheats.forEachIndexed { i, c ->
      append('\n')
      fun put(key: String, v: Any) {
        append("cheat${i}_$key = \"${v.toString().replace('"', '\'').replace('\n', ' ')}\"\n")
      }
      fun num(key: String, v: Int) = put(key, Integer.toUnsignedString(v))
      put("desc", c.desc.ifEmpty { c.code })
      put("code", c.code)
      put("enable", c.enabled)
      put("big_endian", c.bigEndian)
      num("handler", if (c.emulatorCode) 0 else 1)
      num("memory_search_size", if (c.size == ItemSize.FLOAT) ItemSize.BIT32.ordinal else c.size.ordinal)
      if (c.size == ItemSize.FLOAT) put(FLOAT_KEY, true)
      num("cheat_type", c.type)
      num("value", c.value)
      num("address", c.address)
      num("address_bit_position", c.mask)
      num("rumble_type", c.rumbleType)
      num("rumble_value", c.rumbleValue)
      num("rumble_port", c.rumblePort)
      num("rumble_primary_strength", c.rumbleStrength1)
      num("rumble_primary_duration", c.rumbleMs1)
      num("rumble_secondary_strength", c.rumbleStrength2)
      num("rumble_secondary_duration", c.rumbleMs2)
      num("repeat_count", c.repeat)
      num("repeat_add_to_value", c.addValue)
      num("repeat_add_to_address", c.addAddress)
      if (c.offsets.isNotEmpty()) put(POINTER_KEY, c.offsets.joinToString(" ") { "%X".format(it) })
    }
  }

  /** Null: not a cheat file. */
  fun read(text: String): MutableList<Cheat>? {
    val keys = HashMap<String, String>()
    for (raw in text.lines()) {
      val line = raw.trim()
      val eq = line.indexOf('=')
      if (eq <= 0 || line.startsWith("#")) continue
      val v = line.substring(eq + 1).trim()
      keys[line.substring(0, eq).trim()] =
        if (v.startsWith("\"")) v.drop(1).substringBefore('"') else v.substringBefore('#').trim()
    }
    val n = keys["cheats"]?.toIntOrNull() ?: return null
    if (n < 0) return null
    return MutableList(minOf(n, MAX)) { i ->
      fun s(key: String) = keys["cheat${i}_$key"].orEmpty()
      fun num(key: String, default: Int): Int {
        val t = s(key)
        val v = if (t.startsWith("0x", true)) t.drop(2).toLongOrNull(16) else t.toLongOrNull()
        return v?.toInt() ?: default
      }
      fun yes(key: String) = s(key).equals("true", true) || s(key) == "1"
      val stored = ItemSize.entries.getOrElse(num("memory_search_size", 3)) { ItemSize.BIT8 }
      Cheat(
        desc = s("desc"),
        enabled = yes("enable"),
        size = if (stored == ItemSize.FLOAT || (stored == ItemSize.BIT32 && yes(FLOAT_KEY))) ItemSize.FLOAT else stored,
        type = num("cheat_type", 1).coerceIn(CHEAT_TYPES.indices),
        value = num("value", 0),
        address = num("address", 0),
        mask = num("address_bit_position", 0xFF) and 0xFF,
        bigEndian = yes("big_endian"),
        repeat = maxOf(1, num("repeat_count", 1)),
        addAddress = num("repeat_add_to_address", 1),
        addValue = num("repeat_add_to_value", 0),
        rumbleType = num("rumble_type", 0).coerceIn(RUMBLE_TYPES.indices),
        rumbleValue = num("rumble_value", 0),
        rumblePort = num("rumble_port", 0),
        rumbleStrength1 = num("rumble_primary_strength", 0),
        rumbleMs1 = num("rumble_primary_duration", 0),
        rumbleStrength2 = num("rumble_secondary_strength", 0),
        rumbleMs2 = num("rumble_secondary_duration", 0),
        offsets = s(POINTER_KEY).split(' ').mapNotNull { it.toLongOrNull(16)?.toInt() }.take(Cheat.MAX_OFFSETS),
        code = s("code"),
        emulatorCode = num("handler", 0) == 0,
      )
    }
  }

  /** The core's table (assets/ext/engine.js NC_UCHEATS_MAX). */
  const val MAX = 1000
}
