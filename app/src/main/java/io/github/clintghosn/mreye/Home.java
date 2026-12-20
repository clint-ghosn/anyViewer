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
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The home screen: Mr. Eye in a brass astrolabe whose eight points are kinds of file, and a row of
 * recent files under it. Tap a kind or a file and he stares at it; tap it again, or empty space, and he
 * lets go. Tapping the eye opens what he is staring at, or any file when he isn't.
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
    private static final String OCTET = "application/octet-stream";
    /**
     * The kinds on the dial, clockwise from the lower left: name, colour, what the picker should show,
     * what the caption calls them. The first eight sit on the star's points; the ring turns for the rest.
     */
    private static final Object[][] KINDS = {
        {"Archives", 0xFF5A4A6B, "application/zip|application/x-tar|application/gzip|application/x-gzip|application/x-compressed-tar", "archives"},
        {"Mail", 0xFF2F5F6B, "message/rfc822|application/vnd.ms-outlook", "email"},
        {"Books", 0xFF3B2A1A, "application/epub+zip", "e-books"},
        {"PDF", 0xFF8B2E1F, "application/pdf", "PDF files"},
        {"Images", 0xFF7B5A14, "image/*", "images"},
        {"Office", 0xFF1F5F8B, OFFICE, "Office files"},
        {"Video", 0xFF6B3A5A, "video/*", "videos"},
        {"Audio", 0xFF6B3A5A, "audio/*", "audio"},
        {"Text", 0xFF5A4A3A, "text/plain|text/markdown|text/x-markdown|text/csv|text/tab-separated-values", "text files"},
        {"Web", 0xFF1F5F8B, "text/html|application/xhtml+xml", "web pages"},
        {"Code", 0xFF2F5F6B, "application/json|text/xml|application/xml|application/javascript|text/javascript|text/x-java|text/x-python|text/x-c|text/x-c++|application/x-ipynb+json|application/x-sh", "code and data"},
        {"Design", 0xFFA8551F, "image/vnd.adobe.photoshop|application/x-photoshop|application/postscript|application/illustrator|application/x-krita|image/openraster|" + OCTET, "design files"},
        {"RAW", 0xFF7B5A14, "image/x-canon-cr2|image/x-canon-cr3|image/x-nikon-nef|image/x-sony-arw|image/x-adobe-dng|image/x-fuji-raf|image/x-olympus-orf|image/x-panasonic-rw2|image/x-dcraw|" + OCTET, "camera RAW photos"},
        {"Discs", 0xFF5A4A6B, "application/x-iso9660-image|application/x-cd-image|" + OCTET, "disc images"},
        {"Games", 0xFF4A5A2A, "application/x-nes-rom|application/x-snes-rom|application/x-gameboy-rom|application/x-gameboy-color-rom|application/x-gba-rom|application/x-n64-rom|application/x-nintendo-ds-rom|application/x-genesis-rom|" + OCTET, "game ROMs"},
        {"Apps", 0xFF2F6B3A, "application/vnd.android.package-archive", "Android apps"},
        {"Contacts", 0xFF2F5F6B, "text/vcard|text/x-vcard|text/directory", "contacts"},
        {"Calendars", 0xFF8B2E1F, "text/calendar|text/x-vcalendar", "calendars"},
        {"Fonts", 0xFF3B2A1A, "font/ttf|font/otf|font/woff|font/woff2|font/sfnt|application/x-font-ttf|application/x-font-otf|application/vnd.ms-opentype|application/font-sfnt", "fonts"},
        {"Databases", 0xFF5A4A3A, "application/vnd.sqlite3|application/x-sqlite3|" + OCTET, "databases"},
        {"Certificates", 0xFF7B5A14, "application/x-x509-ca-cert|application/pkix-cert|application/x-pem-file|application/x-pkcs12|application/x-x509-user-cert", "certificates"},
    };
    /** The dial shows eight at a time; each sits on one 45 degree step of the ring. */
    private static final float STEP = 45f;
    private static final int MAX_RECENT = 10;

    private final Activity a;
    private final Callbacks cb;
    private final Recents recents;
    final FrameLayout view;
    private final Library library;
    private final boolean dark;
    private final int ink, muted;
    private final Typeface serif, serifBold, serifItalic;

    private final Astro astro;
    private final EyeView eye;
    private final TextView caption, allLink;
    private final HorizontalScrollView strip;
    private final LinearLayout stripRow;
    private final List<Recents.Entry> recent = new ArrayList<>();
    private final List<View> chips = new ArrayList<>();
    /** What he is staring at: a kind on the star, or a recent file. At most one of these is set. */
    private int selKind = -1, selFile = -1;
    private boolean libraryShowing;
    private final LinearLayout col;

    Home(Activity a, Recents recents, Callbacks cb) {
        this.a = a;
        this.cb = cb;
        this.recents = recents;
        dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xFFEBDDC2 : 0xFF2B1B0E;
        muted = dark ? 0xFFB09A76 : 0xFF6E5638;
        serif = Typeface.create("serif", Typeface.NORMAL);
        serifBold = Typeface.create("serif", Typeface.BOLD);
        serifItalic = Typeface.create("serif", Typeface.ITALIC);

        view = new FrameLayout(a);
        col = new LinearLayout(a);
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

        caption = new TextView(a);
        caption.setTypeface(serifBold);
        caption.setTextSize(19);
        caption.setTextColor(dark ? 0xFFF3E6C8 : 0xFF2B1B0E);
        caption.setGravity(Gravity.CENTER);
        caption.setSingleLine(true);
        caption.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        caption.setPadding(dp(20), dp(2), dp(20), dp(12));
        col.addView(caption, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // recent files, newest first
        strip = new HorizontalScrollView(a);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setClipToPadding(false);
        strip.setPadding(dp(14), 0, dp(14), 0);
        stripRow = new LinearLayout(a);
        strip.addView(stripRow);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        slp.bottomMargin = dp(18);
        col.addView(strip, slp);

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
        recent.clear();
        for (Recents.Entry e : all) { if (recent.size() >= MAX_RECENT) break; recent.add(e); }
        allLink.setVisibility(all.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        selKind = selFile = -1;
        buildStrip();
        strip.setVisibility(recent.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        strip.scrollTo(0, 0);
        marks();
        library.refresh();
    }

    /** Where the eye is on screen, so the opening animation can start from it; null when not showing. */
    RectF eyeOnScreen() {
        if (!view.isShown() || libraryShowing || eye.getWidth() == 0) return null;
        int[] p = new int[2];
        eye.getLocationOnScreen(p);
        return new RectF(p[0], p[1], p[0] + eye.getWidth(), p[1] + eye.getHeight());
    }

    /** Back: closes the All files list, or lets go of what he is staring at. Returns true if it did. */
    boolean back() {
        if (libraryShowing) { showLibrary(false); return true; }
        if (selKind >= 0 || selFile >= 0) { deselect(); return true; }
        return false;
    }

    void showLibrary(boolean show) {
        libraryShowing = show;
        library.view.setVisibility(show ? View.VISIBLE : View.GONE);
        col.setVisibility(show ? View.INVISIBLE : View.VISIBLE);   // hidden underneath: not tappable, not read out, eye paused
        if (show) library.view.scrollTo(0, 0);
    }

    // ---------- selection ----------

    private void eyeTapped() {
        if (selFile >= 0) { cb.openRecent(recent.get(selFile)); return; }
        final String[] mimes = selKind >= 0 ? ((String) KINDS[selKind][2]).split("\\|") : null;
        eye.eye.dilate(1.45f, 700);
        eye.eye.blink();
        eye.postDelayed(() -> cb.pick(mimes), 380);
    }

    private void selectKind(int i) {
        if (i == selKind) { deselect(); return; }
        selKind = i; selFile = -1;
        marks();
    }

    private void selectFile(int i) {
        if (i == selFile) { deselect(); return; }
        selFile = i; selKind = -1;
        marks();
    }

    void deselect() {
        if (selKind < 0 && selFile < 0) return;
        selKind = selFile = -1;
        marks();
    }

    /** Shows what is selected, and says in one line what the eye will open. */
    private void marks() {
        astro.markSelection(selKind);
        for (int i = 0; i < chips.size(); i++) {
            View c = chips.get(i);
            boolean on = i == selFile;
            GradientDrawable bg = (GradientDrawable) ((RippleDrawable) c.getBackground()).getDrawable(0);
            bg.setStroke(dp(on ? 2.5f : 1), on ? 0xFFF0D58E : (dark ? 0x66D2AA64 : 0x738B6A3E));
            c.setSelected(on);
        }
        String what;
        if (selFile >= 0) {
            Recents.Entry e = recent.get(selFile);
            what = e.pages > 0 && e.page > 0 ? "Continue " + e.name : e.duration > 0 && e.position > 0 ? "Keep playing " + e.name : "Open " + e.name;
        } else if (selKind >= 0) {
            what = "Open " + KINDS[selKind][3];
        } else {
            what = "Open a file";
        }
        caption.setText(what);
        eye.setContentDescription(what);
    }

    private void buildStrip() {
        stripRow.removeAllViews();
        chips.clear();
        int cardC = dark ? 0xD9221A12 : 0xE6FFFAEE;
        for (int i = 0; i < recent.size(); i++) {
            final int idx = i;
            Recents.Entry e = recent.get(i);
            LinearLayout c = new LinearLayout(a);
            c.setGravity(Gravity.CENTER_VERTICAL);
            c.setPadding(dp(6), 0, dp(14), 0);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(cardC);
            bg.setCornerRadius(dp(26));
            bg.setStroke(dp(1), dark ? 0x66D2AA64 : 0x738B6A3E);
            c.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40B8862F), bg, null));
            TextView seal = new TextView(a);
            seal.setText(e.kind);
            seal.setTextSize(9.5f);
            seal.setTypeface(Typeface.DEFAULT_BOLD);
            seal.setTextColor(0xFFFFF7E6);
            seal.setGravity(Gravity.CENTER);
            GradientDrawable sb = new GradientDrawable();
            sb.setShape(GradientDrawable.OVAL);
            sb.setColor(Kinds.color(e.kind));
            seal.setBackground(sb);
            c.addView(seal, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView name = new TextView(a);
            name.setText(e.name);
            name.setTextSize(14);
            name.setTextColor(ink);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            name.setMaxWidth(dp(150));
            name.setPadding(dp(8), 0, 0, 0);
            c.addView(name);
            c.setContentDescription(e.name + ", " + Library.when(e.opened));
            c.setOnClickListener(v -> selectFile(idx));
            c.setOnLongClickListener(v -> { cb.recentMenu(e); return true; });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52));
            lp.rightMargin = dp(8);
            lp.gravity = Gravity.CENTER_VERTICAL;
            stripRow.addView(c, lp);
            chips.add(c);
        }
    }

    /** Where the eye should look: -1..1 each way, towards the selected kind or file. */
    private float[] gaze() {
        float ex, ey;
        if (selKind >= 0) {
            float[] p = astro.itemPos(selKind);
            ex = p[0] - astro.cx; ey = p[1] - astro.cy;
        } else if (selFile >= 0 && selFile < chips.size()) {
            View c = chips.get(selFile);
            int[] pc = new int[2], pe = new int[2];
            c.getLocationOnScreen(pc);
            eye.getLocationOnScreen(pe);
            ex = pc[0] + c.getWidth() / 2f - (pe[0] + eye.getWidth() / 2f);
            ey = pc[1] + c.getHeight() / 2f - (pe[1] + eye.getHeight() / 2f);
        } else {
            return null;
        }
        float d = (float) Math.max(1, Math.hypot(ex, ey)), k = Math.min(1, d / (astro.rr * 0.95f));
        return new float[]{ex / d * k, ey / d * k};
    }

    // ---------- the dial ----------

    private final class Astro extends ViewGroup {
        float cx, cy, rr, es;
        /** How far the ring is turned, in degrees; whole steps when it is at rest. */
        float rot, vel;
        private float snapTo = Float.NaN;
        private boolean dragging, tracking;
        private float lastAngle;
        private long lastT;
        private final List<TextView> items = new ArrayList<>();
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG), tick = new Paint(Paint.ANTI_ALIAS_FLAG), dash = new Paint(Paint.ANTI_ALIAS_FLAG), spoke = new Paint(Paint.ANTI_ALIAS_FLAG), spokeLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path spokePath = new Path();
        private final int slop;
        private float downX, downY;
        private boolean moved;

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
            for (int i = 0; i < KINDS.length; i++) {
                final int idx = i;
                TextView t = new TextView(a);
                t.setGravity(Gravity.CENTER);
                t.setTextColor(0xFFFFF7E6);
                t.setText((String) KINDS[i][0]);
                t.setTextSize(14);
                t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                t.setPadding(dp(13), 0, dp(13), 0);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(18));
                bg.setColor((Integer) KINDS[i][1]);
                bg.setStroke(dp(1), 0x8CE9C46A);
                t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFF7E6), bg, null));
                t.setElevation(dp(3));
                String d = (String) KINDS[i][3];
                t.setContentDescription(Character.toUpperCase(d.charAt(0)) + d.substring(1));
                t.setOnClickListener(v -> selectKind(idx));
                items.add(t);
                addView(t);
            }
        }

        void markSelection(int sel) {
            for (int i = 0; i < items.size(); i++) {
                TextView t = items.get(i);
                boolean on = i == sel;
                GradientDrawable bg = (GradientDrawable) ((RippleDrawable) t.getBackground()).getDrawable(0);
                bg.setStroke(dp(on ? 2.5f : 1), on ? 0xFFF0D58E : 0x8CE9C46A);
                t.setScaleX(on ? 1.08f : 1f);
                t.setScaleY(t.getScaleX());
                t.setElevation(dp(on ? 8 : 3));
                t.setSelected(on);
            }
        }

        /**
         * Where kind i sits on the turned ring, and how visible it is. Kinds travel round a loop longer
         * than the dial; eight are on show and the rest wait under the seam at the bottom, where one fades
         * out as the next fades in.
         */
        float[] itemPos(int i) {
            float total = KINDS.length * STEP;
            float t = ((i * STEP + rot) % total + total) % total;
            float ang, alpha;
            if (t <= 7 * STEP) { ang = -135 + t; alpha = 1; }
            else if (t < 8 * STEP) { ang = -135 + t; alpha = (8 * STEP - t) / STEP; }
            else if (t > total - STEP) { ang = -135 + (t - total); alpha = (t - (total - STEP)) / STEP; }
            else { ang = 0; alpha = 0; }
            double r = Math.toRadians(ang);
            return new float[]{cx + (float) Math.sin(r) * rr * 0.86f, cy - (float) Math.cos(r) * rr * 1.14f, alpha};
        }

        private void placeItems() {
            for (int i = 0; i < items.size(); i++) {
                TextView v = items.get(i);
                float[] p = itemPos(i);
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                v.layout(Math.round(p[0] - w / 2f), Math.round(p[1] - h / 2f), Math.round(p[0] - w / 2f) + w, Math.round(p[1] - h / 2f) + h);
                v.setAlpha(p[2]);
                boolean on = p[2] > 0.5f;
                v.setVisibility(p[2] > 0.01f ? View.VISIBLE : View.INVISIBLE);
                v.setClickable(on);
                v.setImportantForAccessibility(on ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }
        }

        /** Turns the ring by whole steps (positive: clockwise), easing into place. */
        void turn(int steps) {
            snapTo = Math.round(rot / STEP) * STEP + steps * STEP;
            vel = 0;
            postOnAnimation(this::settle);
        }

        private void settle() {
            if (dragging) return;
            if (Float.isNaN(snapTo)) {                    // after a fling: coast, then pick the nearest step
                rot += vel;
                vel *= 0.9f;
                if (Math.abs(vel) < 0.6f) snapTo = Math.round(rot / STEP) * STEP;
            } else {
                rot += (snapTo - rot) * 0.22f;
                if (Math.abs(snapTo - rot) < 0.05f) { rot = snapTo; snapTo = Float.NaN; vel = 0; placeItems(); invalidate(); atRest(); return; }
            }
            placeItems();
            invalidate();
            postOnAnimation(this::settle);
        }

        /** If the kind he was staring at has gone under the seam, he lets go. */
        private void atRest() {
            if (selKind >= 0 && itemPos(selKind)[2] < 0.5f) deselect();
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            rr = Math.min(w * 0.43f, (h - dp(40)) / 2f / 1.14f);
            es = rr * 1.32f;
            int e = Math.round(es);
            eye.measure(MeasureSpec.makeMeasureSpec(e, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(e, MeasureSpec.EXACTLY));
            for (TextView t : items) t.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(dp(36), MeasureSpec.EXACTLY));
            setMeasuredDimension(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            cx = (r - l) / 2f;
            cy = (b - t) / 2f;
            int e = eye.getMeasuredWidth();
            eye.layout(Math.round(cx - e / 2f), Math.round(cy - e / 2f), Math.round(cx + e / 2f), Math.round(cy + e / 2f));
            placeItems();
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
                double ang = i * Math.PI / 36 + Math.toRadians(rot);   // the ticks turn with the ring
                float len = (i % 9 == 0 ? 10 : 5) * s;
                float sx = (float) Math.sin(ang), sy = (float) -Math.cos(ang);
                c.drawLine(cx + sx * (rr - 2 * s), cy + sy * (rr - 2 * s), cx + sx * (rr - 2 * s - len), cy + sy * (rr - 2 * s - len), tick);
            }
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

        private float angleOf(float x, float y) { return (float) Math.toDegrees(Math.atan2(x - cx, -(y - cy))); }

        private boolean onRing(float x, float y) {
            float d = (float) Math.hypot(x - cx, y - cy);
            return d > es * 0.5f && d < rr * 1.4f;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            eye.touched(e.getX() - eye.getLeft(), e.getY() - eye.getTop());
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY();
                    tracking = onRing(downX, downY);
                    dragging = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (tracking && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
                        startDrag(e);
                        return true;
                    }
                    return false;
                default:
                    return false;
            }
        }

        private void startDrag(MotionEvent e) {
            dragging = true;
            snapTo = Float.NaN;
            vel = 0;
            lastAngle = angleOf(e.getX(), e.getY());
            lastT = SystemClock.uptimeMillis();
            getParent().requestDisallowInterceptTouchEvent(true);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            eye.touched(e.getX() - eye.getLeft(), e.getY() - eye.getTop());
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX(); downY = e.getY(); moved = false;
                    tracking = onRing(downX, downY);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!moved && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
                        moved = true;
                        if (tracking && !dragging) startDrag(e);
                    }
                    if (dragging) {
                        float ang = angleOf(e.getX(), e.getY()), d = ang - lastAngle;
                        if (d > 180) d -= 360;
                        if (d < -180) d += 360;
                        rot += d;
                        long now = SystemClock.uptimeMillis();
                        vel = d / Math.max(1, now - lastT) * 16f;
                        lastAngle = ang;
                        lastT = now;
                        placeItems();
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) { dragging = false; postOnAnimation(this::settle); }
                    else if (!moved && e.getActionMasked() == MotionEvent.ACTION_UP) deselect();   // a tap on empty dial lets go
                    return true;
                default:
                    return true;
            }
        }

        // screen readers: scroll forward and back turn the ring one step
        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setScrollable(true);
            info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }

        @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
            if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { turn(-1); return true; }
            if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) { turn(1); return true; }
            return super.performAccessibilityAction(action, args);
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

        /** A finger on the dial: he follows it for a moment, unless he is staring at something. */
        void touched(float x, float y) {
            touchX = x; touchY = y;
            followUntil = SystemClock.uptimeMillis() + 1400;
        }

        @Override protected void onDraw(Canvas c) {
            long now = SystemClock.uptimeMillis();
            float dt = last == 0 ? 1 / 60f : (now - last) / 1000f;
            last = now;
            boolean follow = false;
            float[] g = gaze();
            if (g != null) {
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
