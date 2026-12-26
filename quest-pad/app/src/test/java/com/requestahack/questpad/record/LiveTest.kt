package com.requestahack.questpad.record

import java.io.DataInputStream
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTest {
  @Test fun bitrates() {
    assertTrue(LiveOptions.automatic(480, 30) < LiveOptions.automatic(720, 30))
    assertTrue(LiveOptions.automatic(720, 30) < LiveOptions.automatic(720, 60))
    assertTrue(LiveOptions.automatic(720, 60) <= LiveService.TWITCH.most)
  }

  @Test fun addresses() {
    for (s in LiveService.entries) s.server?.let { RtmpPublisher.parse(it) }
    for (bad in listOf("", "https://twitch.tv", "live.twitch.tv", "rtmp://")) {
      assertTrue(bad, runCatching { RtmpPublisher.parse(bad) }.isFailure)
    }
  }

  @Test fun units() {
    val b = byteArrayOf(0, 0, 0, 1, 0x67, 5, 6, 0, 0, 1, 0x68, 7)
    assertEquals(listOf(0x67, 0x68), RtmpPublisher.nalUnits(b).map { b[it.first].toInt() })
  }

  /** A server that hangs up: said to the player, without the key. */
  @Test fun neverTaken() {
    val server = ServerSocket(0)
    val t = thread(isDaemon = true) {
      runCatching {
        while (true) server.accept().use { DataInputStream(it.getInputStream()).readFully(ByteArray(1537)) }
      }
    }
    val log = StringBuffer()
    val l = LiveStream(
      "rtmp://127.0.0.1:${server.localPort}/app", "live_secret", "t", 640, 480, 30, 1_500_000, 160_000, {}, {}, { log.append(it) },
    )
    l.videoHeader(byteArrayOf(0, 0, 0, 1, 0x67, 100, 0, 30, 1, 0, 0, 0, 1, 0x68, 7))
    l.soundHeader(byteArrayOf(0x11, 0x90.toByte()))
    val until = System.nanoTime() + 15_000_000_000L
    while (l.trouble == null && System.nanoTime() < until) Thread.sleep(50)
    assertNotNull(l.trouble)
    assertFalse("live_secret" in l.trouble!! + log)
    l.stop()
    server.close()
    t.interrupt()
  }
}
