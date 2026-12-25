package com.requestahack.questpad;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The on-screen pad, arranged after RetroArch's flat retropad. Everything is
 * drawn here; none of RetroArch's pictures are used.
 */
final class PadView extends View {
    interface Listener {
        void onKey(String code, boolean down);
        void onMenu();
    }

    private enum Kind { FACE, PLATE, SMALL, DPAD, MENU, FAST, HIDE }

    private static final class Control {
        final Kind kind; final String label, code;
        float x, y, r;
        Control(Kind kind, String label, String code) { this.kind = kind; this.label = label; this.code = code; }
    }

    private static final String[] ARROWS = {"ArrowUp", "ArrowRight", "ArrowDown", "ArrowLeft"};
    private static final String FAST_KEY = "Backquote";

    Listener listener;
    private final Control a = new Control(Kind.FACE, "A", "KeyZ"), b = new Control(Kind.FACE, "B", "KeyX"),
            x = new Control(Kind.FACE, "X", "KeyA"), y = new Control(Kind.FACE, "Y", "KeyS"),
            l = new Control(Kind.PLATE, "L", "KeyQ"), r = new Control(Kind.PLATE, "R", "KeyW"),
            l2 = new Control(Kind.PLATE, "L2", "KeyD"), r2 = new Control(Kind.PLATE, "R2", "KeyC"),
            select = new Control(Kind.SMALL, "MAP", "Space"), start = new Control(Kind.SMALL, "START", "Enter"),
            dpad = new Control(Kind.DPAD, "", ""), menu = new Control(Kind.MENU, "", ""),
            fast = new Control(Kind.FAST, "", FAST_KEY), hide = new Control(Kind.HIDE, "", "");
    private final List<Control> all = List.of(a, b, x, y, l, r, l2, r2, select, start, dpad, menu, fast, hide);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private Set<String> held = new HashSet<>();
    private boolean hidden, fastOn, fastWas;
    private long fastSince;
    private int fastFinger = -1;
    /** Fingers that began on a control; the rest go to the game below. */
    private final Set<Integer> mine = new HashSet<>();

    PadView(Context c) {
        super(c);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (w == 0 || h == 0) return;
        release();
        if (h > w) tall(w, h); else wide(w, h);
        int[] at = new int[2];
        post(() -> {
            getLocationOnScreen(at);
            StringBuilder s = new StringBuilder("pad");
            for (Control c : all) s.append(' ').append(c.label.isEmpty() ? c.kind.name() : c.label).append('=')
                    .append(Math.round(c.x + at[0])).append(',').append(Math.round(c.y + at[1]));
            Log.i("QuestPad", s.toString());
        });
    }

    private static void put(Control c, float x, float y, float r) { c.x = x; c.y = y; c.r = r; }

    /** Upright: the game on top, the pad below it as RetroArch has it. */
    private void tall(float w, float h) {
        float top = w * 0.75f, room = h - top, u = Math.min(w, room / 1.15f);
        float faceY = h - u * 0.36f, f = u * 0.082f, d = u * 0.135f;
        float fx = w - u * 0.235f;
        put(a, fx + d, faceY, f); put(b, fx, faceY + d, f); put(x, fx, faceY - d, f); put(y, fx - d, faceY, f);
        put(dpad, u * 0.235f, faceY, u * 0.2f);
        float s = u * 0.075f, sy = faceY - u * 0.34f;
        put(l, u * 0.12f, sy, s); put(r, w - u * 0.12f, sy, s);
        put(l2, u * 0.3f, sy, s); put(r2, w - u * 0.3f, sy, s);
        put(select, w / 2 - u * 0.1f, h - u * 0.075f, u * 0.055f);
        put(start, w / 2 + u * 0.1f, h - u * 0.075f, u * 0.055f);
        float k = u * 0.05f, ky = top + (sy - s - top) / 2;
        put(fast, u * 0.08f, ky, k); put(hide, w - u * 0.22f, ky, k); put(menu, w - u * 0.08f, ky, k);
    }

    private void wide(float w, float h) {
        float f = h * 0.085f, d = h * 0.14f, fx = w - h * 0.27f, fy = h * 0.72f;
        put(a, fx + d, fy, f); put(b, fx, fy + d, f); put(x, fx, fy - d, f); put(y, fx - d, fy, f);
        put(dpad, h * 0.27f, fy, h * 0.21f);
        float s = h * 0.08f;
        put(l, h * 0.12f, h * 0.38f, s); put(r, w - h * 0.12f, h * 0.38f, s);
        put(l2, h * 0.12f, h * 0.21f, s); put(r2, w - h * 0.12f, h * 0.21f, s);
        put(select, w / 2 - h * 0.12f, h * 0.94f, h * 0.045f); put(start, w / 2 + h * 0.12f, h * 0.94f, h * 0.045f);
        float k = h * 0.05f;
        put(fast, h * 0.09f, h * 0.07f, k); put(hide, w - h * 0.22f, h * 0.07f, k); put(menu, w - h * 0.09f, h * 0.07f, k);
    }

    private boolean on(Control c, float px, float py, float grow) {
        if (hidden && c != hide) return false;
        float dx = Math.abs(px - c.x), dy = Math.abs(py - c.y), q = c.r * grow;
        if (c.kind == Kind.SMALL) return dx < c.r * 1.7f * grow && dy < q * 1.1f;
        if (c.kind == Kind.PLATE) return dx < q * 1.1f && dy < q;
        return Math.hypot(dx, dy) < q;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked(), i = e.getActionIndex(), id = e.getPointerId(i);
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (action == MotionEvent.ACTION_DOWN) mine.clear();
            float px = e.getX(i), py = e.getY(i);
            boolean hit = false;
            for (Control c : all) {
                if (!on(c, px, py, 1.3f)) continue;
                hit = true;
                if (c == hide) { hidden = !hidden; release(); return true; }
                if (c == menu) { listener.onMenu(); return true; }
                if (c == fast) {
                    fastFinger = id; fastWas = fastOn; fastSince = SystemClock.uptimeMillis();
                    setFast(true);
                }
                break;
            }
            // a touch on the picture itself is the game's (its menus take taps)
            if (!hit && action == MotionEvent.ACTION_DOWN) return false;
            if (hit) mine.add(id);
        }
        boolean up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP;
        if (action == MotionEvent.ACTION_CANCEL) { release(); return true; }
        if (up && id == fastFinger) {
            // tapped: on or off. Held: on till let go.
            if (fastWas || SystemClock.uptimeMillis() - fastSince > 400) setFast(false);
            fastFinger = -1;
        }
        Set<String> now = new HashSet<>();
        for (int k = 0; k < e.getPointerCount(); k++) {
            int pid = e.getPointerId(k);
            if ((up && k == i) || !mine.contains(pid) || pid == fastFinger) continue;
            press(e.getX(k), e.getY(k), now);
        }
        if (up) mine.remove(id);
        apply(now);
        return true;
    }

    /** What a finger holds: a slide between face buttons holds both. */
    private void press(float px, float py, Set<String> now) {
        if (hidden) return;
        float dx = px - dpad.x, dy = py - dpad.y;
        double dist = Math.hypot(dx, dy);
        if (dist < dpad.r * 1.5f) {
            if (dist > dpad.r * 0.18f) {
                double t = Math.toDegrees(Math.atan2(dy, dx));
                if (t > -157.5 && t < -22.5) now.add(ARROWS[0]);
                if (t > -67.5 && t < 67.5) now.add(ARROWS[1]);
                if (t > 22.5 && t < 157.5) now.add(ARROWS[2]);
                if (Math.abs(t) > 112.5) now.add(ARROWS[3]);
            }
            return;
        }
        for (Control c : all) {
            if ((c.kind == Kind.FACE || c.kind == Kind.PLATE || c.kind == Kind.SMALL) && on(c, px, py, 1.3f)) now.add(c.code);
        }
    }

    private void apply(Set<String> now) {
        for (String k : held) if (!now.contains(k)) listener.onKey(k, false);
        for (String k : now) if (!held.contains(k)) listener.onKey(k, true);
        held = now;
        invalidate();
    }

    private void setFast(boolean on) {
        if (on != fastOn) listener.onKey(FAST_KEY, on);
        fastOn = on;
        invalidate();
    }

    /** Lets go of everything. */
    void release() {
        if (listener == null) return;
        mine.clear();
        fastFinger = -1;
        setFast(false);
        apply(new HashSet<>());
    }

    @Override protected void onDraw(Canvas c) {
        for (Control k : all) {
            if (hidden && k != hide) continue;
            boolean down = held.contains(k.code);
            switch (k.kind) {
                case FACE: disc(c, k, down); word(c, k.label, k, k.r * 1.05f); break;
                case PLATE: plate(c, k, down, 1.05f, 0.75f); word(c, k.label, k, k.r * 0.75f); break;
                case SMALL: plate(c, k, down, 1.6f, 0.85f); word(c, k.label, k, k.r * 0.8f); break;
                case DPAD: arrows(c); break;
                case MENU:
                    disc(c, k, false);
                    line(k.r * 0.13f);
                    for (int i = -1; i <= 1; i++) c.drawLine(k.x - k.r * 0.42f, k.y + i * k.r * 0.32f, k.x + k.r * 0.42f, k.y + i * k.r * 0.32f, p);
                    break;
                case FAST: fast(c, k); break;
                case HIDE:
                    disc(c, k, false);
                    float s = hidden ? -1 : 1;
                    line(k.r * 0.15f);
                    path.reset();
                    path.moveTo(k.x - k.r * 0.42f, k.y - k.r * 0.18f * s);
                    path.lineTo(k.x, k.y + k.r * 0.24f * s);
                    path.lineTo(k.x + k.r * 0.42f, k.y - k.r * 0.18f * s);
                    c.drawPath(path, p);
                    break;
            }
        }
    }

    private void fill(boolean down) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(down ? Color.argb(170, 255, 255, 255) : Color.argb(90, 40, 40, 46));
    }

    private void line(float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(Color.argb(210, 255, 255, 255));
    }

    private void disc(Canvas c, Control k, boolean down) {
        fill(down);
        c.drawCircle(k.x, k.y, k.r, p);
        line(k.r * 0.06f);
        c.drawCircle(k.x, k.y, k.r, p);
    }

    private void plate(Canvas c, Control k, boolean down, float w, float h) {
        rect.set(k.x - k.r * w, k.y - k.r * h, k.x + k.r * w, k.y + k.r * h);
        fill(down);
        c.drawRoundRect(rect, k.r * 0.3f, k.r * 0.3f, p);
        line(k.r * 0.06f);
        c.drawRoundRect(rect, k.r * 0.3f, k.r * 0.3f, p);
    }

    private void word(Canvas c, String t, Control k, float size) {
        text.setTextSize(size);
        text.setColor(Color.WHITE);
        c.drawText(t, k.x, k.y + size * 0.36f, text);
    }

    private void arrows(Canvas c) {
        float r = dpad.r, half = r * 0.27f, near = r * 0.14f;
        for (int i = 0; i < 4; i++) {
            c.save();
            c.rotate(90f * i, dpad.x, dpad.y);
            path.reset();
            path.moveTo(dpad.x, dpad.y - near);
            path.lineTo(dpad.x + half, dpad.y - near - half);
            path.lineTo(dpad.x + half, dpad.y - r);
            path.lineTo(dpad.x - half, dpad.y - r);
            path.lineTo(dpad.x - half, dpad.y - near - half);
            path.close();
            fill(held.contains(ARROWS[i]));
            c.drawPath(path, p);
            line(r * 0.03f);
            c.drawPath(path, p);
            c.restore();
        }
    }

    private void fast(Canvas c, Control k) {
        disc(c, k, false);
        p.setStyle(Paint.Style.FILL);
        if (fastOn) {
            p.setColor(0xFF5FA82E);
            c.drawCircle(k.x, k.y, k.r * 0.9f, p);
        }
        p.setColor(Color.WHITE);
        for (float sx : new float[] {k.x - k.r * 0.5f, k.x + k.r * 0.05f}) {
            path.reset();
            path.moveTo(sx, k.y - k.r * 0.42f);
            path.lineTo(sx + k.r * 0.55f, k.y);
            path.lineTo(sx, k.y + k.r * 0.42f);
            path.close();
            c.drawPath(path, p);
        }
    }
}
