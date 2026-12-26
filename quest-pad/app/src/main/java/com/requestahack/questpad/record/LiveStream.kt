// From hakuX Cheats, changed for Quest Pad. GPL-3.0-or-later.
package com.requestahack.questpad.record

import java.io.IOException
import kotlin.concurrent.thread

/**
 * The encoders' samples to a live server, from a thread of its own: they
 * wait here while the network is slow (the picture is made smaller), are
 * left out up to the next whole picture when it is too slow, and a lost
 * connection is made again.
 */
class LiveStream(
  private val url: String, private val key: String, private val agent: String,
  private val width: Int, private val height: Int, private val fps: Int, private val mostBits: Int, private val soundBits: Int,
  private val setBits: (Int) -> Unit, private val wholePicture: () -> Unit, private val log: (String) -> Unit,
) {
  enum class State { CONNECTING, LIVE, AGAIN, ENDED }

  @Volatile var state = State.CONNECTING
    private set
  /** Why it ended by itself, for the player. */
  @Volatile var trouble: String? = null
    private set
  /** Bits a second sent lately, and pictures left out so far. */
  @Volatile var speed = 0
    private set
  @Volatile var leftOut = 0
    private set

  private class Packet(val ms: Long, val video: Boolean, val key: Boolean, val data: ByteArray)

  private val lock = Object()
  private val queue = ArrayDeque<Packet>()
  private var sps: ByteArray? = null
  private var pps: ByteArray? = null
  private var aac: ByteArray? = null
  private var wantsKey = true
  private var done = false
  private var bits = mostBits
  @Volatile private var connection: RtmpPublisher? = null
  private val worker = thread(name = "live.send") { run() }

  /** The encoders' own headers: H.264's parameter sets (with start codes, in one or two), AAC's config. */
  fun videoHeader(vararg sets: ByteArray) = synchronized(lock) {
    for (b in sets) for (r in RtmpPublisher.nalUnits(b)) {
      val unit = b.copyOfRange(r.first, r.last + 1)
      when (unit[0].toInt() and 31) {
        7 -> sps = unit
        8 -> pps = unit
      }
    }
    lock.notifyAll()
  }

  fun soundHeader(config: ByteArray) = synchronized(lock) {
    aac = config
    lock.notifyAll()
  }

  fun video(ms: Long, key: Boolean, data: ByteArray) = add(Packet(ms, true, key, data))

  fun sound(ms: Long, data: ByteArray) = add(Packet(ms, false, false, data))

  /** Up to where both the picture and the sound are there: the sound comes some tenths of a second after. */
  private var lastVideo = 0L
  private var lastSound = 0L
  private fun both() = maxOf(minOf(lastVideo, lastSound), maxOf(lastVideo, lastSound) - APART_MS)

  /** lock held: how much could go out now, in ms. */
  private fun waiting() = if (queue.isEmpty()) 0 else maxOf(0, both() - queue.first().ms)

  private fun add(p: Packet) {
    var ask = false
    synchronized(lock) {
      if (done || state != State.LIVE) return
      if (wantsKey) {
        if (!p.key) return // a stream starts with a whole picture
        wantsKey = false
      }
      if (waiting() > MOST_MS) { // too far behind to catch up: on from the next whole picture
        leftOut += queue.count { it.video }
        queue.clear()
        wantsKey = true
        ask = true
        log("behind: on from the next whole picture")
      } else {
        // in the order of their times, as players like them
        var at = queue.size
        while (at > 0 && queue[at - 1].ms > p.ms) at--
        queue.add(at, p)
        if (p.video) lastVideo = p.ms else lastSound = p.ms
        lock.notifyAll()
      }
    }
    if (ask) wholePicture()
  }

  private fun run() {
    var tries = 0
    var wasLive = false
    var seen = false // on the air for a moment at least
    var short = 0 // connections in a row that didn't last
    var lostAt = 0L
    while (true) {
      synchronized(lock) {
        while (!done && (sps == null || pps == null || aac == null)) lock.wait()
        if (done) return end(null)
      }
      val c = RtmpPublisher(url, key, agent)
      connection = c
      var began = 0L
      try {
        c.connect()
        began = System.nanoTime()
        log("connected")
        send(c) {
          tries = 0
          short = 0
          lostAt = 0
          wasLive = true
        }
        c.close()
        return end(null)
      } catch (e: Exception) {
        c.abort()
        log("lost: ${e.javaClass.simpleName}: ${e.message}")
        val now = System.nanoTime()
        if (lostAt == 0L) lostAt = now
        synchronized(lock) {
          if (done) return end(null)
          queue.clear()
          if (began != 0L && now - began > 3_000_000_000L) seen = true
          state = if (seen) State.AGAIN else State.CONNECTING
        }
        speed = 0
        if (began != 0L) short++
        tries++
        when {
          e is RtmpRefused -> return end("The server didn't accept the stream: ${e.message}. Check the stream key.")
          e is IllegalArgumentException -> return end(e.message)
          short >= 3 -> return end("The server keeps closing the stream. Check the stream key, and that the channel can go live.")
          !wasLive && tries >= 3 -> return end("The server can't be reached: ${e.message}.")
          now - lostAt > GIVE_UP_NS -> return end("The connection was lost and didn't come back.")
        }
        synchronized(lock) {
          val until = System.nanoTime() + minOf(tries, 5) * 1_000_000_000L
          while (!done && System.nanoTime() < until) lock.wait(200)
          if (done) return end(null)
        }
      }
    }
  }

  private fun end(why: String?) = synchronized(lock) {
    done = true
    trouble = why
    state = State.ENDED
    queue.clear()
    speed = 0
    lock.notifyAll()
  }

  /** Until the end (it returns) or the connection's (an exception). lasted: it is a real one. */
  private fun send(c: RtmpPublisher, lasted: () -> Unit) {
    val (s, p, a) = synchronized(lock) { Triple(sps!!, pps!!, aac!!) }
    c.metadata(width, height, fps, mostBits, soundBits)
    c.videoHeader(s, p)
    c.soundHeader(a)
    synchronized(lock) {
      queue.clear()
      lastVideo = 0
      lastSound = 0
      wantsKey = true
      state = State.LIVE
    }
    wholePicture()
    var first = -1L
    var bad = true // until it has lasted
    val start = System.nanoTime()
    var checked = start
    var sentThen = 0L
    var easySince = start
    var cutAt = 0L
    while (true) {
      val packet = synchronized(lock) {
        if (!done && (queue.isEmpty() || queue.first().ms > both())) lock.wait(500)
        if (queue.isEmpty() && done) return
        if (queue.isNotEmpty() && (done || queue.first().ms <= both())) queue.removeFirst() else null
      }
      if (packet != null) {
        if (first < 0 && packet.video) first = packet.ms
        val t = packet.ms - first
        // the sound of before the first picture is left out: some players would play it all the same, and be late for good
        if (packet.video) c.video(t, packet.key, packet.data) else if (first in 0..packet.ms) c.sound(t, packet.data)
      }
      val now = System.nanoTime()
      if (bad && now - start > LASTED_NS) {
        bad = false
        lasted()
      }
      if (now - checked >= 1_000_000_000L) {
        speed = ((c.sent - sentThen) * 8_000_000_000L / (now - checked)).toInt()
        sentThen = c.sent
        checked = now
        val behind = synchronized(lock) { waiting() }
        if (behind > 100) easySince = now
        if (behind > SLOW_MS && bits > LEAST_BITS && now - cutAt > CUT_NS) {
          cutAt = now // what was made before it still has to go
          change(bits * 3 / 4)
        } else if (now - easySince > EASY_NS && bits < mostBits) {
          easySince = now
          change(bits * 5 / 4)
        }
      }
    }
  }

  private fun change(to: Int) {
    bits = to.coerceIn(LEAST_BITS, mostBits)
    log("${bits / 1000} kbit/s")
    setBits(bits)
  }

  /** A write the network has taken nothing of for long: called now and then from another thread. */
  fun watch() {
    connection?.let { if (it.stuck > STUCK_MS) it.abort() }
  }

  /** The end, what waits sent if that is quick. */
  fun stop() {
    synchronized(lock) {
      done = true
      lock.notifyAll()
    }
    worker.join(1200)
    if (worker.isAlive) {
      connection?.abort()
      worker.join(300)
    }
    state = State.ENDED
  }

  private companion object {
    const val MOST_MS = 4000L
    const val APART_MS = 1000L
    const val SLOW_MS = 800L
    const val STUCK_MS = 10_000L
    const val CUT_NS = 3_000_000_000L
    const val EASY_NS = 10_000_000_000L
    const val LASTED_NS = 15_000_000_000L
    const val GIVE_UP_NS = 180_000_000_000L
    const val LEAST_BITS = 500_000
  }
}
