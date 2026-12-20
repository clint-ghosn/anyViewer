package io.github.clintghosn.mreye;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The home screen: Mr. Eye in a brass astrolabe. With no history, the dial's eight points are kinds of
 * file; with history, recent files sit around the dial, newest at the top, and the ring turns for older
 * ones. Tap a point and he stares at it; tap it again, or empty space, to let go. Tapping the eye opens
 * what he is staring at, or any file when he isn't.
 */
final class Home {
    interface Callbacks {
        void pick(String[] mimeTypes);
        void openRecent(Recents.Entry e);
        void recentMenu(Recents.Entry e);
        void showFormats();
        void clearRecents();
    }

    private static final String OFFICE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document|application/vnd.openxmlformats-officedocument.spreadsheetml.sheet|application/vnd.openxmlformats-officedocument.presentationml.presentation|application/msword|application/vnd.ms-excel|application/vnd.ms-powerpoint|application/vnd.oasis.opendocument.text|application/vnd.oasis.opendocument.spreadsheet|application/vnd.oasis.opendocument.presentation|text/csv|application/rtf";
    /** name, colour, what the picker should show, what the caption calls them */
    private static final Object[][] KINDS = {
        {"PDF", 0xFF8B2E1F, "application/pdf", "PDF files"},
        {"Images", 0xFF7B5A14, "image/*", "images"},
        {"Office", 0xFF1F5F8B, OFFICE, "Office files"},
        {"Video", 0xFF6B3A5A, "video/*", "videos"},
        {"Audio", 0xFF6B3A5A, "audio/*", "audio"},
        {"Archives", 0xFF5A4A6B, "application/zip|application/x-tar|application/gzip|application/x-gzip|application/x-iso9660-image|application/x-cd-image", "archives"},
        {"Mail", 0xFF2F5F6B, "message/rfc822|application/vnd.ms-outlook", "email"},
        {"Books", 0xFF3B2A1A, "application/epub+zip", "e-books"},
    };
    private static final int MAX_RING = 10;

    private final Activity a;
    private final Callbacks cb;
    private final Recents recents;
    final FrameLayout view;
    private final Library library;
    private final boolean dark;
    private final int ink, muted, card;
    private final Typeface serif, serifBold, serifItalic;

    private final Astro astro;
    private final EyeView eye;
    private final TextView capT, capS, allLink;
    private final LinearLayout cardView;
    private final TextView cardSeal, cardName, cardMeta;
    private final ProgressBar cardBar;
    private final Button cardGo;
    private final List<Recents.Entry> ring = new ArrayList<>();
    private boolean libraryShowing;

    Home(Activity a, Recents recents, Callbacks cb) {
        this.a = a;
        this.cb = cb;
        this.recents = recents;
        dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xFFEBDDC2 : 0xFF2B1B0E;
        muted = dark ? 0xFFB09A76 : 0xFF6E5638;
        card = dark ? 0xE6140E08 : 0xF2FFFAEE;
        serif = Typeface.create("serif", Typeface.NORMAL);
        serifBold = Typeface.create("serif", Typeface.BOLD);
        serifItalic = Typeface.create("serif", Typeface.ITALIC);

        view = new FrameLayout(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        view.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        col.setClickable(true);
        col.setOnClickListener(v -> deselect());            // tapping empty space lets go

        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(6), dp(8), 0);
        allLink = link("All files", false);
        allLink.setOnClickListener(v -> showLibrary(true));
        top.addView(allLink);
        top.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView formats = link("What files can you view?", true);
        formats.setOnClickListener(v -> cb.showFormats());
        top.addView(formats);
        col.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        eye = new EyeView(a);
        astro = new Astro(a);
        astro.addView(eye);
        col.addView(astro, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        capT = new TextView(a);
        capT.setTypeface(serifBold);
        capT.setTextSize(20);
        capT.setTextColor(dark ? 0xFFF3E6C8 : 0xFF2B1B0E);
        capT.setGravity(Gravity.CENTER);
        col.addView(capT, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        capS = new TextView(a);
        capS.setTextSize(14.5f);
        capS.setTextColor(muted);
        capS.setGravity(Gravity.CENTER);
        capS.setPadding(dp(20), dp(4), dp(20), dp(10));
        col.addView(capS, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // the selected file, with a button to open it
        cardView = new LinearLayout(a);
        cardView.setOrientation(LinearLayout.VERTICAL);
        cardView.setPadding(dp(14), dp(12), dp(14), dp(14));
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(card);
        cbg.setCornerRadius(dp(18));
        cbg.setStroke(dp(1), 0x66D2AA64);
        cardView.setBackground(cbg);
        cardView.setElevation(dp(6));
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        cardSeal = new TextView(a);
        cardSeal.setTextSize(10.5f);
        cardSeal.setTypeface(Typeface.DEFAULT_BOLD);
        cardSeal.setTextColor(0xFFFFF7E6);
        cardSeal.setGravity(Gravity.CENTER);
        row.addView(cardSeal, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(dp(12), 0, 0, 0);
        cardName = new TextView(a);
        cardName.setTextSize(16.5f);
        cardName.setTextColor(ink);
        cardName.setSingleLine(true);
        cardName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        cardName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.addView(cardName);
        cardMeta = new TextView(a);
        cardMeta.setTextSize(13);
        cardMeta.setTextColor(muted);
        cardMeta.setSingleLine(true);
        text.addView(cardMeta);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cardView.addView(row);
        cardBar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        cardBar.setMax(1000);
        cardBar.setProgressTintList(ColorStateList.valueOf(0xFFB8862F));
        cardBar.setProgressBackgroundTintList(ColorStateList.valueOf(dark ? 0xFF4A3A26 : 0xFFD9C59C));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        blp.topMargin = dp(10);
        cardView.addView(cardBar, blp);
        cardGo = new Button(a);
        cardGo.setAllCaps(false);
        cardGo.setTextSize(17);
        cardGo.setTypeface(serifBold);
        cardGo.setTextColor(0xFF2B1B0E);
        cardGo.setStateListAnimator(null);
        GradientDrawable btn = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFFF0D58E, 0xFFD4A64A, 0xFFB8862F});
        btn.setCornerRadius(dp(14));
        btn.setStroke(dp(2), 0xFF5A3D1A);
        cardGo.setBackground(new RippleDrawable(ColorStateList.valueOf(0x553B2A1A), btn, null));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        glp.topMargin = dp(12);
        cardView.addView(cardGo, glp);
        cardGo.setOnClickListener(v -> { Recents.Entry e = selectedFile(); if (e != null) cb.openRecent(e); });
        cardView.setOnLongClickListener(v -> { Recents.Entry e = selectedFile(); if (e != null) cb.recentMenu(e); return true; });
        cardView.setOnClickListener(v -> { });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(dp(16), 0, dp(16), dp(18));
        col.addView(cardView, clp);

        library = new Library(a, recents, cb);
        library.view.setVisibility(View.GONE);
        library.view.setBackgroundResource(R.drawable.parchment_bg);
        view.addView(library.view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        eye.setOnClickListener(v -> eyeTapped());
        refresh();
    }

    private int dp(float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    private TextView link(String s, boolean italic) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(15.5f);
        t.setTypeface(italic ? serifItalic : serif);
        t.setTextColor(dark ? 0xFF8CC0E3 : 0xFF1F5F8B);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(10), 0, dp(10), 0);
        t.setMinHeight(dp(48));
        return t;
    }

    // ---------- public ----------

    void refresh() {
        List<Recents.Entry> all = recents.all();
        Collections.sort(all, (x, y) -> Long.compare(y.opened, x.opened));
        ring.clear();
        for (Recents.Entry e : all) { if (ring.size() >= MAX_RING) break; ring.add(e); }
        allLink.setVisibility(all.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        astro.build();
        library.refresh();
    }

    /** Where the eye is on screen, so the opening animation can start from it; null when not showing. */
    RectF eyeOnScreen() {
        if (!view.isShown() || libraryShowing || eye.getWidth() == 0) return null;
        int[] p = new int[2];
        eye.getLocationOnScreen(p);
        return new RectF(p[0], p[1], p[0] + eye.getWidth(), p[1] + eye.getHeight());
    }

    /** Back: closes the All files list. Returns true if it did. */
    boolean back() {
        if (libraryShowing) { showLibrary(false); return true; }
        if (astro.sel >= 0) { deselect(); return true; }
        return false;
    }

    void showLibrary(boolean show) {
        libraryShowing = show;
        library.view.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) library.view.scrollTo(0, 0);
    }

    // ---------- selection ----------

    private Recents.Entry selectedFile() {
        return astro.files && astro.sel >= 0 && astro.sel < ring.size() ? ring.get(astro.sel) : null;
    }

    private void eyeTapped() {
        Eye e = eye.eye;
        if (astro.sel >= 0 && astro.files) { cb.openRecent(ring.get(astro.sel)); return; }
        final String[] mimes = astro.sel >= 0 ? ((String) KINDS[astro.sel][2]).split("\\|") : null;
        e.dilate(1.45f, 700);
        e.blink();
        eye.postDelayed(() -> cb.pick(mimes), 380);
    }

    private void select(int i) {
        if (i == astro.sel) { deselect(); return; }
        astro.sel = i;
        eye.eye.lookAt(0, 0, true);
        astro.markSelection();
        captions();
    }

    void deselect() {
        if (astro.sel < 0) return;
        astro.sel = -1;
        eye.eye.lookAt(0, 0, false);
        astro.markSelection();
        captions();
    }

    private void captions() {
        int s = astro.sel;
        if (!astro.files) {
            cardView.setVisibility(View.GONE);
            capT.setVisibility(View.VISIBLE);
            if (s < 0) {
                capT.setText("Tap the eye for any file");
                capS.setText("or pick a kind on the star first");
                eye.setContentDescription("Open a file");
            } else {
                capT.setText("Tap the eye for " + KINDS[s][3]);
                capS.setText("Tap " + KINDS[s][0] + " again to let go");
                eye.setContentDescription("Open " + KINDS[s][3]);
            }
            return;
        }
        capT.setVisibility(View.GONE);
        if (s < 0) {
            cardView.setVisibility(View.INVISIBLE);       // keeps its space, so the dial doesn't jump
            capS.setText("Tap the eye for any file \u00b7 turn the ring for older ones");
            eye.setContentDescription("Open a file");
            return;
        }
        Recents.Entry e = ring.get(s);
        capS.setText("Tap it again to let go");
        cardView.setVisibility(View.VISIBLE);
        cardSeal.setText(e.kind);
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(Kinds.color(e.kind));
        sb.setCornerRadius(dp(8));
        cardSeal.setBackground(sb);
        cardName.setText(e.name);
        String sub = subtitle(e);
        cardMeta.setText(Library.when(e.opened) + (e.size >= 0 ? " \u00b7 " + Html.size(e.size) : "") + (sub.isEmpty() ? "" : " \u00b7 " + sub));
        float p = e.progress();
        cardBar.setVisibility(p >= 0 ? View.VISIBLE : View.GONE);
        if (p >= 0) cardBar.setProgress(Math.round(p * 1000));
        cardGo.setText(e.pages > 0 && e.page > 0 ? "Continue reading" : e.duration > 0 && e.position > 0 ? "Keep listening" : "Open");
        eye.setContentDescription("Open " + e.name);
    }

    private static String subtitle(Recents.Entry e) {
        if (e.pages > 0 && e.page >= 0) return "p. " + (e.page + 1) + " of " + e.pages;
        if (e.duration > 0 && e.position >= 0) {
            long left = Math.max(0, (e.duration - e.position) / 1000);
            return String.format(Locale.US, "%d:%02d left", left / 60, left % 60);
        }
        return "";
    }

    // ---------- the dial ----------

    private final class Astro extends ViewGroup {
        boolean files;
        int sel = -1;
        float rot, vel;                          // the recents ring's turn (radians) and its spin after a fling
        private float cx, cy, rr, es;
        private final List<TextView> items = new ArrayList<>();
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG), tick = new Paint(Paint.ANTI_ALIAS_FLAG), dash = new Paint(Paint.ANTI_ALIAS_FLAG), spoke = new Paint(Paint.ANTI_ALIAS_FLAG), spokeLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path spokePath = new Path();
        private final int slop;
        private float downX, downY, lastAngle;
        private long lastT;
        private boolean tracking, dragging, moved;

        Astro(Context c) {
            super(c);
            setWillNotDraw(false);
            setClipChildren(false);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setColor(0xFFB8862F);
            tick.setColor(0xCCB8862F);
            tick.setStrokeWidth(dp(1.2f));
            dash.setStyle(Paint.Style.STROKE);
            dash.setColor(0x59B8862F);
            dash.setStrokeWidth(dp(1));
            dash.setPathEffect(new DashPathEffect(new float[]{dp(2), dp(5)}, 0));
            spoke.setColor(0x8CB8862F);
            spokeLine.setStyle(Paint.Style.STROKE);
            spokeLine.setColor(0xFFE9C98B);
            spokeLine.setStrokeWidth(dp(0.8f));
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        void build() {
            for (TextView t : items) removeView(t);
            items.clear();
            files = !ring.isEmpty();
            sel = -1;
            rot = 0;
            vel = 0;
            int n = files ? ring.size() : KINDS.length;
            for (int i = 0; i < n; i++) {
                final int idx = i;
                TextView t = new TextView(a);
                t.setGravity(Gravity.CENTER);
                t.setTextColor(0xFFFFF7E6);
                GradientDrawable bg = new GradientDrawable();
                if (files) {
                    Recents.Entry e = ring.get(i);
                    t.setText(e.kind);
                    t.setTextSize(10.5f);
                    t.setTypeface(Typeface.DEFAULT_BOLD);
                    bg.setShape(GradientDrawable.OVAL);
                    bg.setColor(Kinds.color(e.kind));
                    t.setContentDescription(e.name + ", " + Library.when(e.opened));
                    t.setAlpha(1f - i * 0.055f);
                    t.setOnLongClickListener(v -> { cb.recentMenu(e); return true; });
                } else {
                    t.setText((String) KINDS[i][0]);
                    t.setTextSize(14);
                    t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                    t.setPadding(dp(13), 0, dp(13), 0);
                    bg.setCornerRadius(dp(18));
                    bg.setColor((Integer) KINDS[i][1]);
                    t.setContentDescription(KINDS[i][0] + " files");
                }
                bg.setStroke(dp(1), 0x8CE9C46A);
                t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFF7E6), bg, null));
                t.setElevation(dp(3));
                t.setOnClickListener(v -> select(idx));
                items.add(t);
                addView(t);
            }
            markSelection();
            captions();
            requestLayout();
            invalidate();
        }

        void markSelection() {
            for (int i = 0; i < items.size(); i++) {
                TextView t = items.get(i);
                boolean on = i == sel;
                GradientDrawable bg = (GradientDrawable) ((RippleDrawable) t.getBackground()).getDrawable(0);
                bg.setStroke(dp(on ? 2.5f : 1), on ? 0xFFF0D58E : 0x8CE9C46A);
                t.setScaleX(on ? (files ? 1.26f : 1.08f) : 1f);
                t.setScaleY(t.getScaleX());
                t.setElevation(dp(on ? 8 : 3));
                t.setSelected(on);
            }
        }

        private float[] itemPos(int i) {
            if (!files) {
                double ang = i * Math.PI / 4;
                return new float[]{cx + (float) Math.sin(ang) * rr * 0.86f, cy - (float) Math.cos(ang) * rr * 1.14f};
            }
            double ang = i * 2 * Math.PI / items.size() + rot;
            return new float[]{cx + (float) Math.sin(ang) * rr * 0.84f, cy - (float) Math.cos(ang) * rr * 0.84f};
        }

        /** Where the eye should look for the selected point: -1..1 each way. */
        float[] gazeFor(int i) {
            float[] p = itemPos(i);
            float vx = p[0] - cx, vy = p[1] - cy, d = (float) Math.max(1, Math.hypot(vx, vy)), k = Math.min(1, d / (rr * 0.95f));
            return new float[]{vx / d * k, vy / d * k};
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            rr = Math.min(w * 0.43f, h / 2f / 1.22f);
            es = rr * (files ? 1.2f : 1.32f);
            int e = Math.round(es);
            eye.measure(MeasureSpec.makeMeasureSpec(e, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(e, MeasureSpec.EXACTLY));
            int seal = dp(46);
            for (TextView t : items) {
                if (files) t.measure(MeasureSpec.makeMeasureSpec(seal, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(seal, MeasureSpec.EXACTLY));
                else t.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(dp(36), MeasureSpec.EXACTLY));
            }
            setMeasuredDimension(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            cx = (r - l) / 2f;
            cy = (b - t) / 2f;
            int e = eye.getMeasuredWidth();
            eye.layout(Math.round(cx - e / 2f), Math.round(cy - e / 2f), Math.round(cx + e / 2f), Math.round(cy + e / 2f));
            placeItems();
        }

        private void placeItems() {
            for (int i = 0; i < items.size(); i++) {
                TextView v = items.get(i);
                float[] p = itemPos(i);
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                v.layout(Math.round(p[0] - w / 2f), Math.round(p[1] - h / 2f), Math.round(p[0] - w / 2f) + w, Math.round(p[1] - h / 2f) + h);
            }
        }

        @Override protected void onDraw(Canvas c) {
            float s = dp(1);
            ringPaint.setStrokeWidth(2 * s);
            c.drawCircle(cx, cy, rr - s, ringPaint);
            ringPaint.setStrokeWidth(s);
            ringPaint.setAlpha(140);
            c.drawCircle(cx, cy, rr - 16 * s, ringPaint);
            ringPaint.setAlpha(255);
            c.drawCircle(cx, cy, es * 0.47f, dash);
            for (int i = 0; i < 72; i++) {
                double ang = i * Math.PI / 36 + (files ? rot : 0);
                float len = (i % 9 == 0 ? 10 : 5) * s;
                float sx = (float) Math.sin(ang), sy = (float) -Math.cos(ang);
                c.drawLine(cx + sx * (rr - 2 * s), cy + sy * (rr - 2 * s), cx + sx * (rr - 2 * s - len), cy + sy * (rr - 2 * s - len), tick);
            }
            if (!files) {
                float r1 = es * 0.44f, r2 = rr * 0.84f, m = (r1 + r2) / 2;
                for (int i = 0; i < 8; i++) {
                    double ang = i * Math.PI / 4, w = 0.07;
                    spokePath.rewind();
                    spokePath.moveTo(cx + (float) Math.sin(ang) * r1, cy - (float) Math.cos(ang) * r1);
                    spokePath.lineTo(cx + (float) Math.sin(ang + w) * m, cy - (float) Math.cos(ang + w) * m);
                    spokePath.lineTo(cx + (float) Math.sin(ang) * r2, cy - (float) Math.cos(ang) * r2);
                    spokePath.lineTo(cx + (float) Math.sin(ang - w) * m, cy - (float) Math.cos(ang - w) * m);
                    spokePath.close();
                    c.drawPath(spokePath, spoke);
                    c.drawPath(spokePath, spokeLine);
                }
            }
        }

        // turning the ring of recent files: a drag around the dial, with a little momentum
        private float angleOf(float x, float y) { return (float) Math.atan2(x - cx, -(y - cy)); }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            eye.touched(e.getX() - eye.getLeft(), e.getY() - eye.getTop(), e);
            if (!files) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY();
                    float d = (float) Math.hypot(downX - cx, downY - cy);
                    tracking = d > es * 0.5f && d < rr * 1.2f;
                    dragging = false;
                    lastAngle = angleOf(downX, downY);
                    lastT = SystemClock.uptimeMillis();
                    vel = 0;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (tracking && !dragging && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
                        dragging = true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    return dragging;
                default:
                    return false;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            eye.touched(e.getX() - eye.getLeft(), e.getY() - eye.getTop(), e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY(); moved = false;
                    float d = (float) Math.hypot(downX - cx, downY - cy);
                    tracking = files && d > es * 0.5f && d < rr * 1.2f;
                    lastAngle = angleOf(downX, downY);
                    lastT = SystemClock.uptimeMillis();
                    vel = 0;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.hypot(e.getX() - downX, e.getY() - downY) > slop) moved = true;
                    if (tracking && moved) {
                        dragging = true;
                        float ang = angleOf(e.getX(), e.getY()), dd = ang - lastAngle;
                        if (dd > Math.PI) dd -= 2 * Math.PI;
                        if (dd < -Math.PI) dd += 2 * Math.PI;
                        rot += dd;
                        long now = SystemClock.uptimeMillis();
                        vel = dd / Math.max(1, now - lastT) * 16f;
                        lastAngle = ang;
                        lastT = now;
                        placeItems();
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging) { dragging = false; if (Math.abs(vel) > 0.002f) postOnAnimation(this::coast); }
                    else if (!moved) deselect();                     // a tap on empty dial lets go
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
            }
            return true;
        }

        private void coast() {
            if (dragging || Math.abs(vel) < 0.0008f) return;
            rot += vel;
            vel *= 0.93f;
            placeItems();
            invalidate();
            postOnAnimation(this::coast);
        }
    }

    // ---------- the eye on the home screen ----------

    private final class EyeView extends View {
        final Eye eye;
        private long last;
        private float touchX, touchY;
        private long followUntil;

        EyeView(Context c) {
            super(c);
            eye = new Eye(c.getResources());
            setClickable(true);
            setFocusable(true);
            setContentDescription("Open a file");
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x33F0D58E), null, new android.graphics.drawable.ShapeDrawable(new android.graphics.drawable.shapes.OvalShape())));
        }

        /** A finger on the home screen: he follows it for a moment, unless he is staring at something. */
        void touched(float x, float y, MotionEvent e) {
            touchX = x; touchY = y;
            followUntil = SystemClock.uptimeMillis() + 1400;
        }

        @Override protected void onDraw(Canvas c) {
            long now = SystemClock.uptimeMillis();
            float dt = last == 0 ? 1 / 60f : (now - last) / 1000f;
            last = now;
            boolean follow = false;
            if (astro.sel >= 0) {
                float[] g = astro.gazeFor(astro.sel);
                eye.lookAt(g[0], g[1], true);
            } else if (now < followUntil) {
                float w = getWidth() / 2f, vx = touchX - w, vy = touchY - w;
                float d = (float) Math.max(1, Math.hypot(vx, vy)), k = Math.min(1, d / (astro.rr * 0.95f));
                eye.lookAt(vx / d * k, vy / d * k, false);
                follow = true;
            } else {
                eye.lookAt(0, 0, false);
            }
            float lid = eye.step(now, dt, follow);
            float scale = getWidth() / EyeGeom.SIZE;
            int save = c.save();
            c.scale(scale, scale);
            eye.draw(c, lid, 1f);
            c.restoreToCount(save);
            if (isShown()) postInvalidateOnAnimation();
            else last = 0;
        }

        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            last = 0;
            if (visible) postInvalidateOnAnimation();
        }
    }
}
