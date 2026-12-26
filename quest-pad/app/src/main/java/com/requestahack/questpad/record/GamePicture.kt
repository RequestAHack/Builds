package com.requestahack.questpad.record

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The game's picture for a recording. The browser engine draws the game on a
 * surface of its own, below the pad and the menus: it is copied off there and
 * drawn on the encoder's surface, on a thread of its own, so the game never
 * waits for either. A frame that can't be had in time is left out.
 */
internal object GamePicture {
  /** The surface the browser engine draws on, and where on it the game's picture is. */
  @Volatile var view: SurfaceView? = null
  @Volatile var place = Rect()
  /** The game is paused: nothing new to copy. */
  @Volatile var still = false

  @Volatile var why: String? = null
    private set
  private var run: Run? = null

  /** When the last frames were handed to the encoder, which stamps them so, and when each was on the screen. */
  private val handed = LongArray(64)
  private val seen = LongArray(64)
  private var frames = 0

  private fun note(given: Long, shot: Long) = synchronized(handed) {
    handed[frames % 64] = given
    seen[frames++ % 64] = shot
  }

  /** For a frame out of the encoder: copying takes a while, so it was on the screen before its stamp. */
  fun shownAt(stamp: Long): Long = synchronized(handed) {
    val i = (0 until minOf(frames, 64)).minByOrNull { abs(handed[it] - stamp) } ?: return stamp
    if (abs(handed[i] - stamp) < 40_000_000L) minOf(stamp, seen[i]) else stamp
  }

  fun shape(): FloatArray? {
    val p = place
    if (p.isEmpty) return null
    val a = p.width() / p.height().toFloat()
    // its pixels never come out at 4:3 to the last one
    return floatArrayOf(p.width().toFloat(), p.height().toFloat(), if (abs(a - 4 / 3f) < 0.03f) 4 / 3f else a)
  }

  fun begin(surface: Surface, size: VideoSize, fps: Int, live: Boolean, paused: Boolean) {
    end()
    still = paused
    why = null
    run = Run(surface, size, fps, live).also { it.start() }
  }

  /** Waits until the surface isn't used any more, a second at most; false: longer than that. */
  fun end(): Boolean = run?.end() ?: true

  fun stats() = run.let { intArrayOf(it?.drawn ?: 0, it?.leftOut ?: 0, if (why != null) 1 else 0) }

  private class Run(private val surface: Surface, private val size: VideoSize, fps: Int, private val live: Boolean) : Choreographer.FrameCallback {
    @Volatile var drawn = 0
    @Volatile var leftOut = 0
    private val step = 1_000_000_000L / fps
    private val thread = HandlerThread("record.picture").apply { start() }
    private val handler = Handler(thread.looper)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val done = CountDownLatch(1)
    @Volatile private var going = true
    // the thread's own
    private var next = 0L
    private var copying = false
    private var spare: Bitmap? = null
    private var last: Bitmap? = null
    private var lastAt = 0L
    private var badSince = 0L

    fun start() = handler.post { Choreographer.getInstance().postFrameCallback(this) }

    override fun doFrame(vsync: Long) {
      if (!going) return
      Choreographer.getInstance().postFrameCallback(this)
      if (still) {
        next = 0
        badSince = 0
        if (live && !copying && vsync - lastAt >= AGAIN_NS) last?.let { draw(it, System.nanoTime()) }
        return
      }
      if (vsync < next - EARLY_NS) return
      if (next != 0L && !copying && vsync - next > step) leftOut += ((vsync - next) / step).toInt()
      next = if (next == 0L || vsync - next > step) vsync + step else next + step
      if (copying) {
        leftOut++
        return
      }
      copy(vsync)
    }

    private fun copy(now: Long) {
      val from = place
      val v = view
      if (from.isEmpty || v == null || !v.holder.surface.isValid) return bad("no picture", now)
      val a = shape()?.get(2) ?: return
      // its own shape in the video's: they differ once the phone was turned
      val w = minOf(size.width, (size.height * a).roundToInt())
      val h = minOf(size.height, (size.width / a).roundToInt())
      val into = spare?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      spare = null
      copying = true
      val shot = System.nanoTime()
      try {
        PixelCopy.request(v, from, into, { r ->
          copying = false
          if (r == PixelCopy.SUCCESS && going) {
            badSince = 0
            if (draw(into, shot)) {
              spare = last
              last = into
            }
          } else {
            spare = into
            if (r != PixelCopy.SUCCESS) bad("copy $r", System.nanoTime())
          }
        }, handler)
      } catch (e: IllegalArgumentException) { // the surface has just gone
        copying = false
        bad(e.message ?: "copy", now)
      }
    }

    /** Now and then a copy fails as the surface changes: only for seconds on end it is over. */
    private fun bad(what: String, now: Long) {
      leftOut++
      if (badSince == 0L) badSince = now
      if (now - badSince > BAD_NS) fail(what)
    }

    private fun fail(what: String) {
      if (why == null) Log.w(TAG, "picture: $what")
      why = why ?: what
    }

    private fun draw(b: Bitmap, shot: Long): Boolean {
      if (!going || why != null) return false
      return try {
        val c = surface.lockHardwareCanvas()
        try {
          if (b.width != c.width || b.height != c.height) c.drawColor(Color.BLACK)
          c.drawBitmap(b, (c.width - b.width) / 2f, (c.height - b.height) / 2f, paint)
        } finally {
          note(System.nanoTime(), shot)
          surface.unlockCanvasAndPost(c)
        }
        lastAt = System.nanoTime()
        drawn++
        true
      } catch (e: RuntimeException) {
        fail("${e.javaClass.simpleName} ${e.message.orEmpty()}")
        false
      }
    }

    fun end(): Boolean {
      if (going) {
        going = false
        handler.postAtFrontOfQueue {
          Choreographer.getInstance().removeFrameCallback(this)
          done.countDown()
        }
        thread.quitSafely()
      }
      return done.await(1, TimeUnit.SECONDS)
    }
  }

  private const val TAG = "QuestPad-record"
  /** A display's frame comes a little before or after its time. */
  private const val EARLY_NS = 3_000_000L
  /** A paused stream's picture, drawn again this often. */
  private const val AGAIN_NS = 95_000_000L
  private const val BAD_NS = 5_000_000_000L
}
