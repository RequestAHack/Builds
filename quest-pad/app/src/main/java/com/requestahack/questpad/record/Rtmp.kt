// From hakuX Cheats, changed for Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.record

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/** The server turned the stream down, in its words. */
class RtmpRefused(message: String) : IOException(message)

/**
 * A live stream to an RTMP or RTMPS server, as Twitch and Kick take one:
 * H.264 and AAC in FLV's packaging, over RTMP's chunks. connect, then the
 * headers, then samples, all from one thread; an IOException ends it.
 * The key is never put in a message.
 */
class RtmpPublisher(private val url: String, private val key: String, private val agent: String) : Closeable {
  private lateinit var socket: Socket
  private lateinit var out: OutputStream
  private lateinit var reader: Thread
  private val writing = Any()
  private val ready = CountDownLatch(1)
  @Volatile private var stream = 0
  @Volatile private var failure: IOException? = null
  @Volatile private var closed = false
  @Volatile private var writeSince = 0L

  /** Bytes sent so far. */
  @Volatile var sent = 0L
    private set

  /** For how long the last write has been stuck, in ms: the network takes nothing. */
  val stuck: Long get() = writeSince.let { if (it == 0L) 0 else (System.nanoTime() - it) / 1_000_000 }

  fun connect(timeoutMs: Int = 10_000) {
    val at = parse(url)
    val plain = Socket()
    socket = plain
    plain.tcpNoDelay = true
    plain.sendBufferSize = 1 shl 17 // what is late waits in LiveStream's queue, where it is seen
    plain.connect(InetSocketAddress(at.host, at.port), timeoutMs)
    plain.soTimeout = timeoutMs
    if (at.secure) {
      val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, at.host, at.port, true) as SSLSocket
      tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" } // the right server, or none
      tls.startHandshake()
      socket = tls
    }
    out = BufferedOutputStream(socket.getOutputStream(), 1 shl 16)
    val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 1 shl 14))
    handshake(input)
    write(2, 1, 0, 0, int4(CHUNK))
    writeChunk = CHUNK
    socket.soTimeout = 0
    reader = thread(name = "live.read", isDaemon = true) { read(input) }
    command(0, "connect", 1.0) {
      obj(
        "app" to at.app, "type" to "nonprivate", "flashVer" to "FMLE/3.0 (compatible; $agent)", "tcUrl" to at.base,
      )
    }
    if (!ready.await(timeoutMs.toLong(), TimeUnit.MILLISECONDS)) throw failure ?: IOException("the server didn't answer")
    failure?.let { throw it }
  }

  private fun handshake(input: DataInputStream) {
    val c1 = ByteArray(1536).also { SecureRandom().nextBytes(it) }
    c1.fill(0, 0, 8)
    out.write(3)
    out.write(c1)
    out.flush()
    if (input.readUnsignedByte() != 3) throw IOException("this isn't an RTMP server")
    val s1 = ByteArray(1536).also { input.readFully(it) }
    out.write(s1)
    out.flush()
    input.readFully(ByteArray(1536))
  }

  // ------------------------------------------------------------- to the server

  private var writeChunk = 128

  /** A message in chunks: a full header, then the short one for each further chunk. */
  private fun write(chunkStream: Int, type: Int, streamId: Int, time: Long, body: ByteArray, size: Int = body.size) {
    failure?.let { throw it }
    synchronized(writing) {
      writeSince = System.nanoTime()
      try {
        val t = time and 0xFFFFFFFFL
        val long = t >= 0xFFFFFF // over four and a half hours: the time comes apart
        val h = ByteArrayOutputStream(16)
        h.write(chunkStream)
        h.int3(if (long) 0xFFFFFF else t.toInt())
        h.int3(size)
        h.write(type)
        for (i in 0..3) h.write(streamId ushr 8 * i) // the one little-endian number
        if (long) h.write(int4(t.toInt()))
        out.write(h.toByteArray())
        var at = 0
        while (true) {
          val n = minOf(writeChunk, size - at)
          out.write(body, at, n)
          at += n
          if (at >= size) break
          out.write(0xC0 or chunkStream)
          if (long) out.write(int4(t.toInt()))
        }
        out.flush()
        sent += size
      } catch (e: IOException) {
        throw failure ?: e
      } finally {
        writeSince = 0
      }
    }
  }

  private fun command(streamId: Int, name: String, transaction: Double, args: Amf.() -> Unit) =
    write(3, 20, streamId, 0, Amf().apply { text(name); number(transaction); args() }.bytes())

  /** What the stream is, for the server and the players. */
  fun metadata(width: Int, height: Int, fps: Int, videoBits: Int, soundBits: Int) = write(
    4, 18, stream, 0,
    Amf().apply {
      text("@setDataFrame")
      text("onMetaData")
      obj(
        "width" to width, "height" to height, "framerate" to fps, "videocodecid" to 7, "videodatarate" to videoBits / 1000,
        "audiocodecid" to 10, "audiodatarate" to soundBits / 1000, "audiosamplerate" to 48000, "audiosamplesize" to 16,
        "audiochannels" to 2, "stereo" to true, "encoder" to agent,
      )
    }.bytes(),
  )

  /** H.264's parameter sets, without start codes. */
  fun videoHeader(sps: ByteArray, pps: ByteArray) {
    val b = ByteArrayOutputStream()
    b.write(byteArrayOf(0x17, 0, 0, 0, 0))
    b.write(byteArrayOf(1, sps[1], sps[2], sps[3], 0xFF.toByte(), 0xE1.toByte())) // lengths of four bytes, one set
    b.write(sps.size ushr 8)
    b.write(sps.size)
    b.write(sps)
    b.write(1)
    b.write(pps.size ushr 8)
    b.write(pps.size)
    b.write(pps)
    write(6, 9, stream, 0, b.toByteArray())
  }

  /** AAC's AudioSpecificConfig. */
  fun soundHeader(config: ByteArray) = write(5, 8, stream, 0, byteArrayOf(0xAF.toByte(), 0) + config)

  /** An access unit as the encoder gives it (start codes), at ms. */
  fun video(ms: Long, keyFrame: Boolean, annexB: ByteArray) {
    val b = ByteArrayOutputStream(annexB.size + 32)
    b.write(byteArrayOf(if (keyFrame) 0x17 else 0x27, 1, 0, 0, 0))
    for (r in nalUnits(annexB)) {
      b.write(int4(r.last - r.first + 1))
      b.write(annexB, r.first, r.last - r.first + 1)
    }
    write(6, 9, stream, ms, b.toByteArray())
  }

  fun sound(ms: Long, aac: ByteArray) = write(5, 8, stream, ms, byteArrayOf(0xAF.toByte(), 1) + aac)

  /** Says goodbye if it can, and closes. */
  override fun close() {
    if (closed) return
    closed = true
    if (failure == null && stream != 0) {
      runCatching { socket.soTimeout = 1000 }
      runCatching {
        command(0, "FCUnpublish", 6.0) { nothing(); text(key) }
        command(0, "deleteStream", 7.0) { nothing(); number(stream.toDouble()) }
      }
    }
    abort()
  }

  /** Closed at once, from any thread: a write that is stuck ends too. */
  fun abort() {
    closed = true
    if (::socket.isInitialized) runCatching { socket.close() }
  }

  // ----------------------------------------------------------- from the server

  private class Incoming {
    var time = 0L
    var size = 0
    var type = 0
    var body = ByteArray(0)
    var at = 0
    var long = false
  }

  private fun read(input: DataInputStream) {
    try {
      val open = HashMap<Int, Incoming>()
      var chunk = 128
      var received = 0L
      var said = 0L
      var window = 0L
      while (true) {
        val first = input.readUnsignedByte()
        val id = when (val low = first and 63) {
          0 -> 64 + input.readUnsignedByte()
          1 -> 64 + input.readUnsignedByte() + 256 * input.readUnsignedByte()
          else -> low
        }
        val m = open.getOrPut(id) { Incoming() }
        val form = first ushr 6
        if (form < 3) {
          m.time = input.int3().toLong()
          if (form < 2) {
            m.size = input.int3()
            m.type = input.readUnsignedByte()
          }
          if (form == 0) input.readInt()
          m.long = m.time == 0xFFFFFFL
        }
        if (m.long) input.readInt()
        if (m.at == 0) {
          if (m.size > 1 shl 20) throw IOException("the server's answer makes no sense")
          m.body = ByteArray(m.size)
        }
        val n = minOf(chunk, m.size - m.at)
        input.readFully(m.body, m.at, n)
        m.at += n
        received += n + 12
        if (window > 0 && received - said > window / 2) {
          said = received
          write(2, 3, 0, 0, int4(received.toInt()))
        }
        if (m.at < m.size) continue
        m.at = 0
        when (m.type) {
          1 -> chunk = (m.body.int4(0) and 0x7FFFFFFF).coerceAtLeast(1)
          5 -> window = m.body.int4(0).toLong()
          4 -> if (m.body.size >= 6 && m.body[0].toInt() == 0 && m.body[1].toInt() == 6) { // a ping
            write(2, 4, 0, 0, m.body.copyOf(6).also { it[1] = 7 })
          }
          20 -> answer(AmfReader(m.body, 0))
          17 -> answer(AmfReader(m.body, 1))
        }
      }
    } catch (e: Exception) {
      if (!closed) {
        failure = failure ?: if (e is EOFException) IOException("the server closed the connection") else e as? IOException ?: IOException(e.message)
        runCatching { socket.close() }
      }
      ready.countDown()
    }
  }

  private fun answer(a: AmfReader) {
    val name = a.next() as? String ?: return
    val transaction = runCatching { a.next() }.getOrNull() as? Double ?: 0.0 // onFCPublish comes without one
    val rest = ArrayList<Any?>()
    try {
      while (a.more) rest += a.next()
    } catch (e: IOException) {
      // some servers end a message carelessly: what was read is what counts
    }
    val info = rest.filterIsInstance<Map<*, *>>().firstOrNull { it["code"] != null }
    val code = info?.get("code") as? String ?: ""
    val words = (info?.get("description") as? String).orEmpty().replace(key, "…").ifEmpty { code }
    when {
      name == "_result" && transaction == 1.0 -> {
        command(0, "releaseStream", 2.0) { nothing(); text(key) }
        command(0, "FCPublish", 3.0) { nothing(); text(key) }
        command(0, "createStream", 4.0) { nothing() }
      }
      name == "_result" && transaction == 4.0 -> {
        stream = (rest.lastOrNull() as? Double ?: 1.0).toInt()
        write(4, 20, stream, 0, Amf().apply { text("publish"); number(5.0); nothing(); text(key); text("live") }.bytes())
      }
      name == "_error" && (transaction == 1.0 || transaction == 4.0) -> throw RtmpRefused(words.ifEmpty { "the server said no" })
      name == "onStatus" && code == "NetStream.Publish.Start" -> ready.countDown()
      name == "onStatus" && (info?.get("level") == "error" || code.endsWith("BadName") || code.endsWith("Denied")) -> throw RtmpRefused(words)
      name == "close" -> throw IOException("the server closed the connection")
    }
  }

  class Address(val host: String, val port: Int, val secure: Boolean, val app: String, val base: String)

  companion object {
    private const val CHUNK = 4096

    /** An address such as rtmps://host:443/app; IllegalArgumentException: it isn't one. */
    fun parse(url: String): Address {
      val u = runCatching { URI(url.trim().trimEnd('/')) }.getOrNull()
      val scheme = u?.scheme?.lowercase()
      val app = u?.rawPath.orEmpty().trim('/') + (u?.rawQuery?.let { "?$it" } ?: "")
      require(u != null && u.host != null && (scheme == "rtmp" || scheme == "rtmps") && app.isNotEmpty()) {
        "The server's address has to look like rtmps://server/app."
      }
      val secure = scheme == "rtmps"
      val port = if (u.port > 0) u.port else if (secure) 443 else 1935
      return Address(u.host, port, secure, app, "$scheme://${u.host}${if (u.port > 0) ":${u.port}" else ""}/$app")
    }

    /** Where the units between start codes are. */
    fun nalUnits(b: ByteArray): List<IntRange> {
      val r = ArrayList<IntRange>()
      var from = -1
      var i = 0
      while (i + 2 < b.size) {
        if (b[i + 2] > 1) { // no start code reaches into the next three
          i += 3
        } else if (b[i].toInt() == 0 && b[i + 1].toInt() == 0 && b[i + 2].toInt() == 1) {
          if (from >= 0) add(r, b, from, i)
          from = i + 3
          i += 3
        } else {
          i++
        }
      }
      if (from >= 0) add(r, b, from, b.size)
      return r
    }

    private fun add(r: MutableList<IntRange>, b: ByteArray, from: Int, to: Int) {
      var end = to
      while (end > from && b[end - 1].toInt() == 0) end-- // the next one's longer start code
      if (end > from) r += from until end
    }

    private fun int4(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun ByteArrayOutputStream.int3(v: Int) {
      write(v ushr 16)
      write(v ushr 8)
      write(v)
    }
    private fun DataInputStream.int3() = readUnsignedByte() shl 16 or readUnsignedShort()
    private fun ByteArray.int4(at: Int): Int =
      if (size < at + 4) 0 else (0..3).fold(0) { v, i -> v shl 8 or (this[at + i].toInt() and 0xFF) }
  }
}

/** AMF0, what RTMP's commands are written in. */
private class Amf {
  private val b = ByteArrayOutputStream()

  fun bytes(): ByteArray = b.toByteArray()

  fun number(v: Double) {
    b.write(0)
    val x = v.toRawBits()
    for (i in 7 downTo 0) b.write((x ushr 8 * i).toInt())
  }

  fun text(s: String) {
    b.write(2)
    bare(s)
  }

  fun nothing() = b.write(5)

  fun obj(vararg fields: Pair<String, Any>) {
    b.write(3)
    for ((k, v) in fields) {
      bare(k)
      when (v) {
        is String -> text(v)
        is Boolean -> {
          b.write(1)
          b.write(if (v) 1 else 0)
        }
        else -> number((v as Number).toDouble())
      }
    }
    b.write(byteArrayOf(0, 0, 9))
  }

  private fun bare(s: String) {
    val t = s.toByteArray()
    b.write(t.size ushr 8)
    b.write(t.size)
    b.write(t)
  }
}

private class AmfReader(private val b: ByteArray, private var at: Int) {
  val more get() = at < b.size

  private fun byte() = if (at < b.size) b[at++].toInt() and 0xFF else throw IOException("the server's answer is cut short")
  private fun int(n: Int) = (1..n).fold(0) { v, _ -> v shl 8 or byte() }
  private fun bare(n: Int): String {
    if (n < 0 || n > b.size - at) throw IOException("the server's answer is cut short")
    return String(b, at, n).also { at += n }
  }

  fun next(): Any? = when (val t = byte()) {
    0 -> Double.fromBits((1..8).fold(0L) { v, _ -> v shl 8 or byte().toLong() })
    1 -> byte() != 0
    2 -> bare(int(2))
    3 -> fields()
    8 -> {
      int(4)
      fields()
    }
    10 -> List(int(4).coerceIn(0, 1000)) { next() }
    12 -> bare(int(4))
    5, 6 -> null
    else -> throw IOException("the server's answer has an unknown part ($t)")
  }

  private fun fields(): Map<String, Any?> {
    val m = HashMap<String, Any?>()
    while (true) {
      val k = bare(int(2))
      if (k.isEmpty() && at < b.size && b[at].toInt() == 9) {
        at++
        return m
      }
      m[k] = next()
    }
  }
}
