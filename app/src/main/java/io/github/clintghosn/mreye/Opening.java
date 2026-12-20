package io.github.clintghosn.mreye;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Opening a file: Mr. Eye turns to look at you, the camera pushes in, dives through his pupil, and the
 * file opens out from the middle of the screen. It always plays to the end (about 1.75 s) while the file
 * loads underneath, and nothing can be tapped until it has finished. From another app he first opens
 * his eye. With the system's animations switched off, it is a short fade instead.
 */
final class Opening extends View {
    private static final long LOOK = 300, PUSH_END = 1150, PLUNGE_END = 1450, END = 1750, FADE_END = 300;

    private final Eye eye;
    private final Path hole = new Path();
    private boolean running, cold, revealed, lively;
    private long elapsed, last;
    private float fromX, fromY, fromSize;
    private Runnable onReveal, onDone;

    Opening(Context c) {
        super(c);
        eye = new Eye(c.getResources());
        setVisibility(GONE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    boolean running() { return running; }

    /**
     * @param from where the eye is on screen now (the home screen's eye), or null to start with him in
     *             the middle, eyes shut (opened from another app).
     */
    void start(RectF from, Runnable onReveal, Runnable onDone) {
        if (running) return;
        running = true;
        revealed = false;
        elapsed = 0;
        last = 0;
        lively = ValueAnimator.areAnimatorsEnabled();
        cold = from == null;
        this.onReveal = onReveal;
        this.onDone = onDone;
        if (from != null) {
            int[] p = new int[2];
            ((View) getParent()).getLocationOnScreen(p);
            fromX = from.centerX() - p[0];
            fromY = from.centerY() - p[1];
            fromSize = from.width();
        } else {
            fromX = -1;                 // resolved in onDraw, once our size is known
        }
        eye.gx = eye.gy = 0;
        eye.lookAt(0, 0, true);
        setVisibility(VISIBLE);
        bringToFront();
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) { return running; }   // nothing gets through while it plays

    @Override protected void onWindowVisibilityChanged(int v) {
        super.onWindowVisibilityChanged(v);
        last = 0;
        if (v == VISIBLE && running) postInvalidateOnAnimation();
    }   // nothing gets through while it plays

    @Override protected void onDraw(Canvas c) {
        if (!running) return;
        long now = SystemClock.uptimeMillis();
        // real time, but the clock stops while the app is in the background, so it never skips ahead
        if (last != 0) elapsed += Math.min(250, now - last);
        last = now;
        float w = getWidth(), h = getHeight();
        if (fromX < 0) { fromX = w / 2; fromY = h * 0.42f; fromSize = Math.min(w, h) * 0.62f; }

        if (!lively) {                                  // animations off: a plain fade into the file
            if (!revealed) reveal();
            float f = Math.min(1, elapsed / (float) FADE_END);
            c.drawColor(Color.argb(Math.round(255 * (1 - f)), 18, 12, 7));
            if (elapsed >= FADE_END) finish(); else postInvalidateOnAnimation();
            return;
        }

        float d = elapsed;
        float look = ease(clamp(d / LOOK)), push = easeIn(clamp((d - LOOK) / (float) (PUSH_END - LOOK)));
        float plunge = ease(clamp((d - PUSH_END) / (float) (PLUNGE_END - PUSH_END))), open = ease(clamp((d - PLUNGE_END) / (float) (END - PLUNGE_END)));

        if (d < PLUNGE_END) {
            int bgA = cold ? 255 : Math.round(255 * clamp(d / 260f));
            c.drawColor(Color.argb(bgA, 18, 12, 7));
            eye.step(now, 1 / 60f, true);
            eye.gx *= (1 - look); eye.gy *= (1 - look);   // turns to look straight at you
            float wake = cold ? 1 - ease(clamp(d / 280f)) : 0;
            float pupil = 0.82f + push * 0.5f + plunge * 40f;
            float zmax = (float) (Math.hypot(w, h) / (fromSize / EyeGeom.SIZE) / (EyeGeom.IRIS_R * 2) * 1.15);
            float z = 1 + (zmax - 1) * push + plunge * zmax * 0.6f;
            float cx = fromX + (w / 2 - fromX) * push, cy = fromY + (h / 2 - fromY) * push;
            float sc = fromSize / EyeGeom.SIZE * z;
            int save = c.save();
            c.translate(cx - EyeGeom.IRIS_X * sc, cy - EyeGeom.IRIS_Y * sc);
            c.scale(sc, sc);
            eye.pupil = 1f;
            eye.draw(c, wake, pupil);
            c.restoreToCount(save);
            if (plunge > 0) c.drawColor(Color.argb(Math.round(255 * plunge), 8, 5, 5));
        } else {
            if (!revealed) reveal();
            // the file opens out from the middle, through the hole the pupil left
            hole.rewind();
            hole.addCircle(w / 2, h / 2, (float) Math.hypot(w, h) / 2 * 1.02f * open, Path.Direction.CW);
            int save = c.save();
            c.clipOutPath(hole);
            c.drawColor(Color.rgb(8, 5, 5));
            c.restoreToCount(save);
        }
        if (d >= END) finish(); else postInvalidateOnAnimation();
    }

    private void reveal() {
        revealed = true;
        if (onReveal != null) onReveal.run();
    }

    private void finish() {
        running = false;
        setVisibility(GONE);
        Runnable r = onDone;
        onDone = null;
        if (r != null) r.run();
    }

    private static float clamp(float x) { return Math.max(0, Math.min(1, x)); }
    private static float ease(float x) { return x < 0.5f ? 4 * x * x * x : 1 - (float) Math.pow(-2 * x + 2, 3) / 2; }
    private static float easeIn(float x) { return x * x * x; }
}
