package com.requestahack.questpad.record

/**
 * The page's clock (performance.now) as System.nanoTime's. Both run alike, so
 * only what lies between them is needed: the message that was under way the
 * shortest shows it best.
 */
class PageClock {
  private var apart = Long.MAX_VALUE

  fun reset() {
    apart = Long.MAX_VALUE
  }

  /** pageMs: when the message was sent, by the page's clock; at: a time by that clock, of anything it tells of. */
  fun nanos(sentMs: Double, atMs: Double, now: Long = System.nanoTime()): Long {
    apart = minOf(apart, now - (sentMs * 1e6).toLong())
    return minOf(now, apart + (atMs * 1e6).toLong())
  }
}
