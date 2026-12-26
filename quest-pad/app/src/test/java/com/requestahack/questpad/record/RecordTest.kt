package com.requestahack.questpad.record

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordTest {
  @Test fun sizes() {
    assertEquals(VideoSize(1440, 1080), VideoSize.of(4f / 3f, 1080))
    assertEquals(VideoSize(1280, 720), VideoSize.of(16f / 9f, 720))
    assertEquals(VideoSize(854, 480), VideoSize.of(16f / 9f, 480))
    assertEquals(VideoSize(848, 480), VideoSize.of(16f / 9f, 480, 16, 16))
    assertEquals(VideoSize(1440, 1088), VideoSize.of(4f / 3f, 1080, 16, 16))
  }

  @Test fun bitrates() {
    val s = VideoSize(1440, 1080)
    val all = VideoCompression.entries.map { RecordOptions.automatic(it, s, 60) }
    assertTrue(all[0] in 10_000_000..13_000_000)
    assertEquals(all.sortedDescending(), all) // a better compression needs less
    assertEquals(1_500_000, RecordOptions.automatic(VideoCompression.AV1, VideoSize(320, 240), 30))
  }

  @Test fun names() {
    assertEquals("Jet Set Radio Future 2026.mp4", GameRecorder.fileName("Jet Set: Radio/ Future.", "2026"))
    assertEquals("Game 2026.mp4", GameRecorder.fileName("::", "2026"))
    assertEquals("1:05", GameRecorder.clock(65_900))
    assertEquals("1:01:01", GameRecorder.clock(3_661_000))
  }

  @Test fun profileOfAStream() {
    fun sps(profile: Int) = ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1, 0x67, profile.toByte(), 0, 40, 1))
    assertEquals("High", GameRecorder.avcProfile("video/avc", sps(100)))
    assertEquals("Main", GameRecorder.avcProfile("video/avc", sps(77)))
    assertEquals("Baseline", GameRecorder.avcProfile("video/avc", sps(66)))
    assertNull(GameRecorder.avcProfile("video/hevc", sps(100)))
    assertNull(GameRecorder.avcProfile("video/avc", ByteBuffer.wrap(ByteArray(8))))
  }
}
