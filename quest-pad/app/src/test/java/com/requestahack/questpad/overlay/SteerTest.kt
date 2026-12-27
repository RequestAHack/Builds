package com.requestahack.questpad.overlay

import com.requestahack.questpad.overlay.ControlPainter.Companion.DPAD_DOWN as D
import com.requestahack.questpad.overlay.ControlPainter.Companion.DPAD_LEFT as L
import com.requestahack.questpad.overlay.ControlPainter.Companion.DPAD_RIGHT as R
import com.requestahack.questpad.overlay.ControlPainter.Companion.DPAD_UP as U
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteerTest {
  private fun Steer.at(deg: Int, four: Boolean, far: Float = 0.8f, now: Long = 0) =
    Math.toRadians(deg.toDouble()).let { step(far * cos(it).toFloat(), far * sin(it).toFloat(), four, now) }

  private val all = SteerLevel.entries.flatMap { listOf(it.pad, it.stick) }
  private val tight = all.flatMap { listOf(it.tight(Steer.TIGHTNESS), it.tight(100)) }

  /** A fresh touch goes the way it is nearest to, all round, at every level; no side is favoured. */
  @Test fun fourAround() {
    for (t in all) for (deg in 0 until 360) {
      if (deg % 90 == 45) continue
      assertEquals("$t $deg", listOf(R, D, L, U)[(deg + 45) % 360 / 90], Steer(t).at(deg, true))
    }
  }

  @Test fun eightAround() {
    val ways = listOf(R, R or D, D, D or L, L, L or U, U, U or R)
    for (t in all) {
      val n = IntArray(8)
      for (deg in 0 until 360) n[ways.indexOf(Steer(t).at(deg, false))]++
      assertEquals(setOf(n[1]), listOf(1, 3, 5, 7).map { n[it] }.toSet())
      assertTrue("$t ${n.toList()}", n[1] - t.diagonal in 0..1 && listOf(0, 2, 4, 6).all { n[it] + n[1] == 90 })
    }
  }

  @Test fun smallTouchesDoNothing() {
    val s = Steer(SteerLevel.MEDIUM.stick)
    assertEquals(0, s.at(0, true, 0.31f))
    assertEquals(R, s.at(0, true, 0.33f))
    assertEquals(R, s.at(0, true, 0.27f)) // no stutter at its edge
    assertEquals(0, s.at(0, true, 0.2f))
  }

  /** Tightness: nothing of it at 0; more turns and stops sooner, but asks for no smaller a push. */
  @Test fun tightness() {
    for (t in all) {
      assertEquals(t, t.tight(0))
      var was = t
      for (p in 10..100 step 10) {
        val n = t.tight(p)
        assertTrue("$n", n.start == t.start && n.diagonal == t.diagonal && n.keep <= was.keep && n.delay <= was.delay && n.travel <= was.travel && n.stay >= was.stay)
        was = n
      }
      assertTrue("$was", was.delay == 0 && was.keep in 1..5 && (t.travel == 0 || was.travel >= t.start))
    }
    val s = Steer(SteerLevel.MEDIUM.stick.tight(100))
    assertEquals(R, s.at(0, true))
    assertEquals(D, s.at(90, true)) // at once
    assertEquals(0, s.at(90, true, 0.3f)) // 0.3 is less than 0.95 of 0.32
  }

  /** A thumb that trembles on a border doesn't make Link flicker. */
  @Test fun trembling() {
    for (four in listOf(true, false)) for (t in all + tight) {
      val s = Steer(t.copy(delay = 0))
      val border = if (four) 45 else 45 - t.diagonal / 2
      s.at(0, four)
      var turns = 0
      var was = s.bits
      for (i in 0 until 100) {
        s.at(border + if (i % 2 == 0) 3 else -3, four)
        if (s.bits != was) turns++
        was = s.bits
      }
      assertTrue("$four $t $turns", turns <= 1)
    }
  }

  @Test fun everyWayIsReached() {
    for (four in listOf(true, false)) for (t in all + SteerTune(70, 36, 10, 0, 100) + SteerTune(10, 36, 60, 0, 40)) {
      val s = Steer(t.copy(delay = 0))
      val seen = (0 until 720).map { s.at(it % 360, four, 0.9f) }.toSet()
      assertEquals("$four $t", if (four) 4 else 8, seen.size)
    }
  }

  @Test fun delay() {
    val s = Steer(SteerLevel.MEDIUM.pad.copy(delay = 50))
    assertEquals(R, s.at(0, true, now = 0)) // the first at once
    assertEquals(R, s.at(90, true, now = 100))
    assertTrue(s.waiting)
    assertEquals(R, s.at(90, true, now = 140))
    assertEquals(R, s.at(0, true, now = 145)) // a slip: nothing came of it
    assertEquals(R, s.at(90, true, now = 160))
    assertEquals(D, s.at(90, true, now = 211))
    assertEquals(0, s.at(0, true, 0f, 212)) // let go: at once
  }
}
