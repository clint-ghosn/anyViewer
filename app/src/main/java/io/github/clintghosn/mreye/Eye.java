package io.github.clintghosn.mreye;

import android.animation.ValueAnimator;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.Random;

/**
 * Mr. Eye: the painted layers, and the little life in them (where he looks, blinks, the pupil).
 * Everything is drawn in the layers' own square space, {@link EyeGeom#SIZE} units across; the owner
 * sets up the canvas so that space lands where the eye should be.
 */
final class Eye {
    // The layers are shared by every Eye: they are big, and they never change.
    private static Bitmap base, iris, upper, lid, front;

    static synchronized void load(Resources r) {
        if (base != null) return;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        base = BitmapFactory.decodeResource(r, R.drawable.eye_base, o);
        iris = BitmapFactory.decodeResource(r, R.drawable.eye_iris, o);
        upper = BitmapFactory.decodeResource(r, R.drawable.eye_upper, o);
        lid = BitmapFactory.decodeResource(r, R.drawable.eye_lid, o);
        front = BitmapFactory.decodeResource(r, R.drawable.eye_front, o);
    }

    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint pupilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RadialGradient pupilShade;
    private float pupilShadeR;
    private final Path opening = new Path();
    private final RectF irisRect = new RectF(-EyeGeom.IRIS_HALF, -EyeGeom.IRIS_HALF, EyeGeom.IRIS_HALF, EyeGeom.IRIS_HALF);
    private final Random rnd = new Random();
    private static final int COLS = 64;
    private final float[] upperMesh = new float[(COLS + 1) * 2 * 2];
    private final float[] lidMesh = new float[(COLS + 1) * 2 * 2];
    private final float x0, x1;

    // ----- state -----
    float gx, gy;                 // where he looks now, -1..1 (left/up negative)
    private float vx, vy;         // gaze velocity, for quick saccades that settle
    float targetX, targetY;       // where the owner wants him to look
    boolean staring;              // locked on the target: no glances, no drift, rarer blinks, narrowed lids
    boolean lively = true;        // false when the system's animations are switched off
    float pupil = 1f, pupilTarget = 1f;
    private final ArrayList<Long> blinks = new ArrayList<>();
    private long nextBlink, nextGlance, glanceUntil, pupilBackAt;
    private float glanceX, glanceY;
    private float lidNow;

    Eye(Resources r) {
        load(r);
        x0 = EyeGeom.TOP_X[0];
        x1 = EyeGeom.TOP_X[EyeGeom.TOP_X.length - 1];
        opening.moveTo(EyeGeom.TOP_X[0], EyeGeom.TOP_Y[0]);
        for (int i = 1; i < EyeGeom.TOP_X.length; i++) opening.lineTo(EyeGeom.TOP_X[i], EyeGeom.TOP_Y[i]);
        for (int i = EyeGeom.BOT_X.length - 1; i >= 0; i--) opening.lineTo(EyeGeom.BOT_X[i], EyeGeom.BOT_Y[i]);
        opening.close();
        long now = android.os.SystemClock.uptimeMillis();
        nextBlink = now + 1500;
        nextGlance = now + 3000;
        lively = ValueAnimator.areAnimatorsEnabled();
    }

    static float top(float x) { return interp(EyeGeom.TOP_X, EyeGeom.TOP_Y, x); }
    static float bottom(float x) { return interp(EyeGeom.BOT_X, EyeGeom.BOT_Y, x); }

    private static float interp(float[] xs, float[] ys, float x) {
        if (x <= xs[0]) return ys[0];
        for (int i = 1; i < xs.length; i++) if (x <= xs[i]) {
            float u = (x - xs[i - 1]) / Math.max(1e-3f, xs[i] - xs[i - 1]);
            return ys[i - 1] + (ys[i] - ys[i - 1]) * u;
        }
        return ys[ys.length - 1];
    }

    void blink() { blinks.add(android.os.SystemClock.uptimeMillis()); }

    /** Widens (or narrows) the pupil for a moment. */
    void dilate(float f, long forMs) { pupilTarget = f; pupilBackAt = android.os.SystemClock.uptimeMillis() + forMs; }

    void lookAt(float x, float y, boolean stare) {
        targetX = x; targetY = y;
        if (stare && !staring) glanceUntil = 0;
        staring = stare;
    }

    /** Advances the eye's life by one frame. Returns how far the lids are closed (0 open .. 1 shut). */
    float step(long now, float dt, boolean followTarget) {
        float tx = targetX, ty = targetY;
        if (!staring && lively) {
            if (now > nextGlance) {                       // now and then, a curious glance elsewhere
                double a = rnd.nextDouble() * Math.PI * 2, m = 0.3 + rnd.nextDouble() * 0.6;
                glanceX = (float) (Math.cos(a) * m); glanceY = (float) (Math.sin(a) * m * 0.7);
                glanceUntil = now + 500 + rnd.nextInt(700);
                nextGlance = now + 3500 + rnd.nextInt(4500);
            }
            if (!followTarget && now < glanceUntil) { tx = glanceX; ty = glanceY; }
            tx += (float) (Math.sin(now / 370.0) * 0.012 + Math.sin(now / 113.0) * 0.006);
            ty += (float) (Math.cos(now / 290.0) * 0.01);
        }
        // a quick, nearly critically damped spring: saccades that land and settle
        float k = 900f, c = 2f * (float) Math.sqrt(k) * 0.92f;
        dt = Math.min(dt, 0.1f);
        // small fixed steps: one big step per slow frame would make the spring overshoot and fly apart
        for (float left = dt; left > 0; left -= 1 / 240f) {
            float h = Math.min(left, 1 / 240f);
            vx += (k * (tx - gx) - c * vx) * h; vy += (k * (ty - gy) - c * vy) * h;
            gx += vx * h; gy += vy * h;
        }
        if (!(Math.abs(gx) < 2 && Math.abs(gy) < 2)) { gx = tx; gy = ty; vx = vy = 0; }   // never lose him
        if (pupilBackAt != 0 && now > pupilBackAt) { pupilTarget = staring ? 0.88f : 1f; pupilBackAt = 0; }
        if (pupilBackAt == 0) pupilTarget = staring ? 0.88f : 1f;
        pupil += (pupilTarget - pupil) * Math.min(1f, dt * 5f);
        if (lively && now > nextBlink) {
            blink();
            if (rnd.nextFloat() < 0.2f) blinks.add(now + 260);
            nextBlink = now + (staring ? 7000 + rnd.nextInt(5000) : 2400 + rnd.nextInt(4200));
        }
        float lidv = 0;
        for (int i = blinks.size() - 1; i >= 0; i--) {
            long d = now - blinks.get(i);
            if (d < 0) continue;
            float v = d < 70 ? d / 70f : d < 200 ? 1 - (d - 70) / 130f : -1;
            if (v < 0) blinks.remove(i); else lidv = Math.max(lidv, v);
        }
        lidv = Math.max(lidv, Math.max(0, gy) * 0.22f);       // looking down droops the lid
        if (staring) lidv = Math.max(lidv, 0.12f);              // a slight narrowing while he stares
        lidNow = lidv;
        return lidv;
    }

    float lid() { return lidNow; }

    boolean blinking() { return !blinks.isEmpty(); }

    /** Draws the eye in its own square space. */
    void draw(Canvas c, float lidAmount, float pupilScale) {
        c.drawBitmap(base, 0, 0, bmp);
        // the iris shifts, and foreshortens a touch when he looks to the side
        int save = c.save();
        c.clipPath(opening);
        float mx = EyeGeom.IRIS_R * 0.55f, my = EyeGeom.IRIS_R * 0.28f;
        c.translate(EyeGeom.IRIS_X + gx * mx, EyeGeom.IRIS_Y + gy * my);
        c.scale(1 - Math.min(0.18f, Math.abs(gx) * 0.16f), 1 - Math.min(0.12f, Math.abs(gy) * 0.12f));
        c.drawBitmap(iris, null, irisRect, bmp);
        float p = pupil * pupilScale;
        if (Math.abs(p - 1f) > 0.01f) {
            float pr = EyeGeom.PUPIL_R * p * 1.04f;
            if (pupilShade == null || Math.abs(pupilShadeR - pr) > 0.5f) {
                pupilShade = new RadialGradient(0, 0, pr, new int[]{0xFF060508, 0xFF060508, 0x00060508}, new float[]{0f, 0.77f, 1f}, Shader.TileMode.CLAMP);
                pupilShadeR = pr;
                pupilPaint.setShader(pupilShade);
            }
            c.drawCircle(0, 0, pr, pupilPaint);
        }
        c.restoreToCount(save);

        float k = Math.min(1f, lidAmount) * 0.97f;
        if (k > 0.002f) {
            // the closing lid: skin stretched from the lid line down to the moving margin
            int s2 = c.save();
            c.clipPath(opening);
            for (int i = 0; i <= COLS; i++) {
                float x = x0 + (x1 - x0) * i / COLS, yt = top(x), yb = bottom(x);
                lidMesh[i * 2] = x; lidMesh[i * 2 + 1] = yt - 3;
                lidMesh[(COLS + 1) * 2 + i * 2] = x; lidMesh[(COLS + 1) * 2 + i * 2 + 1] = yt + (yb - yt) * k;
            }
            c.drawBitmapMesh(lid, COLS, 1, lidMesh, 0, null, 0, bmp);
            c.restoreToCount(s2);
            // the margin, lashes and lid shadow ride down with it
            for (int i = 0; i <= COLS; i++) {
                float x = EyeGeom.SIZE * i / COLS;
                float d = (x > x0 && x < x1) ? (bottom(x) - top(x)) * k : 0;
                upperMesh[i * 2] = x; upperMesh[i * 2 + 1] = d;
                upperMesh[(COLS + 1) * 2 + i * 2] = x; upperMesh[(COLS + 1) * 2 + i * 2 + 1] = EyeGeom.SIZE + d;
            }
            c.drawBitmapMesh(upper, COLS, 1, upperMesh, 0, null, 0, bmp);
        } else {
            c.drawBitmap(upper, 0, 0, bmp);
        }
        c.drawBitmap(front, 0, 0, bmp);
    }
}
