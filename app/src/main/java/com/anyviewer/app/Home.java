package com.anyviewer.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The home screen (design A1): Open button, shortcuts by type, pinned and recent files. */
final class Home {
    interface Callbacks {
        void pick(String[] mimeTypes);
        void openRecent(Recents.Entry e);
        void recentMenu(Recents.Entry e);
        void showFormats();
        void clearRecents();
    }

    private final Activity a;
    private final Callbacks cb;
    private final Recents recents;
    final ScrollView view;
    private final boolean dark;
    private final int ink, muted, rule, card;
    private final Typeface serif, serifBold, serifItalic;

    Home(Activity a, Recents recents, Callbacks cb) {
        this.a = a;
        this.cb = cb;
        this.recents = recents;
        dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xFFEBDDC2 : 0xFF2B1B0E;
        muted = dark ? 0xFFB09A76 : 0xFF6E5638;
        rule = dark ? 0x40D2AA64 : 0x408B6A3E;
        card = dark ? 0xD9221A12 : 0xE0FFFAEE;
        serif = Typeface.create("serif", Typeface.NORMAL);
        serifBold = Typeface.create("serif", Typeface.BOLD);
        serifItalic = Typeface.create("serif", Typeface.ITALIC);
        view = new ScrollView(a);
        view.setFillViewport(true);
        refresh();
    }

    private int dp(float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    void refresh() {
        view.removeAllViews();
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(16), dp(16), dp(20));
        view.addView(col);

        List<Recents.Entry> all = recents.all();
        List<Recents.Entry> pinned = new ArrayList<>(), recent = new ArrayList<>();
        for (Recents.Entry e : all) (e.pinned ? pinned : recent).add(e);

        if (all.isEmpty()) col.addView(hero());

        col.addView(openButton());
        col.addView(chips());

        if (!pinned.isEmpty()) {
            col.addView(sectionTitle("Pinned", null, null));
            LinearLayout grid = new LinearLayout(a);
            grid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout row = null;
            for (int i = 0; i < pinned.size(); i++) {
                if (i % 2 == 0) {
                    row = new LinearLayout(a);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.bottomMargin = dp(10);
                    grid.addView(row, lp);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(78), 1f);
                if (i % 2 == 0) lp.rightMargin = dp(5); else lp.leftMargin = dp(5);
                row.addView(pinnedCard(pinned.get(i)), lp);
            }
            if (pinned.size() % 2 == 1) row.addView(new View(a), new LinearLayout.LayoutParams(0, dp(78), 1f));
            col.addView(grid);
        }

        if (!recent.isEmpty()) {
            col.addView(sectionTitle("Recent", "Clear", v -> cb.clearRecents()));
            LinearLayout list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setBackground(cardBg());
            for (int i = 0; i < recent.size(); i++) {
                if (i > 0) list.addView(divider());
                list.addView(recentRow(recent.get(i)));
            }
            col.addView(list);
        }

        TextView formats = new TextView(a);
        formats.setText("What can anyViewer open? 60+ kinds of file");
        formats.setTypeface(serifItalic);
        formats.setTextSize(14);
        formats.setTextColor(dark ? 0xFF8CC0E3 : 0xFF1F5F8B);
        formats.setGravity(Gravity.CENTER);
        formats.setPadding(0, dp(18), 0, dp(8));
        formats.setMinHeight(dp(48));
        formats.setOnClickListener(v -> cb.showFormats());
        col.addView(formats);
    }

    // ---------- pieces ----------

    private View hero() {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, dp(8), 0, dp(12));
        ImageView emblem = new ImageView(a);
        emblem.setImageResource(R.drawable.emblem);
        emblem.setContentDescription("anyViewer");
        box.addView(emblem, new LinearLayout.LayoutParams(dp(170), dp(170)));
        TextView title = new TextView(a);
        title.setText(R.string.app_name);
        title.setTextSize(32);
        title.setTypeface(serifBold);
        title.setTextColor(ink);
        box.addView(title);
        TextView tag = new TextView(a);
        tag.setText("Behold almost any file.\nNo ads, no tracking, no internet access.");
        tag.setTypeface(serifItalic);
        tag.setTextSize(15);
        tag.setTextColor(muted);
        tag.setGravity(Gravity.CENTER);
        box.addView(tag);
        return box;
    }

    private View openButton() {
        Button open = new Button(a);
        open.setText("Open a file");
        open.setAllCaps(false);
        open.setTextSize(18);
        open.setTypeface(serifBold);
        open.setTextColor(0xFF2B1B0E);
        open.setStateListAnimator(null);
        open.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_folder, 0, 0, 0);
        open.setCompoundDrawablePadding(dp(10));
        open.setPadding(dp(24), 0, dp(24), 0);
        GradientDrawable btn = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFFF0D58E, 0xFFD4A64A, 0xFFB8862F});
        btn.setCornerRadius(dp(12));
        btn.setStroke(dp(2), 0xFF5A3D1A);
        open.setBackground(new RippleDrawable(ColorStateList.valueOf(0x553B2A1A), btn, null));
        open.setElevation(dp(2));
        open.setGravity(Gravity.CENTER);
        open.setOnClickListener(v -> cb.pick(null));
        LinearLayout wrap = new LinearLayout(a);
        wrap.setGravity(Gravity.CENTER);
        wrap.addView(open, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)));
        return wrap;
    }

    private static final String[][] CHIPS = {
        {"PDF", "application/pdf"},
        {"Images", "image/*"},
        {"Office", "application/vnd.openxmlformats-officedocument.wordprocessingml.document|application/vnd.openxmlformats-officedocument.spreadsheetml.sheet|application/vnd.openxmlformats-officedocument.presentationml.presentation|application/vnd.oasis.opendocument.text|application/vnd.oasis.opendocument.spreadsheet|application/vnd.oasis.opendocument.presentation|text/csv|application/rtf"},
        {"Video & audio", "video/*|audio/*"},
        {"E-books", "application/epub+zip"},
        {"Archives", "application/zip|application/x-tar|application/gzip|application/x-gzip"},
    };

    private View chips() {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setPadding(0, dp(12), 0, dp(4));
        hs.setClipToPadding(false);
        LinearLayout row = new LinearLayout(a);
        for (String[] c : CHIPS) {
            TextView chip = new TextView(a);
            chip.setText(c[0]);
            chip.setTextSize(14);
            chip.setTextColor(ink);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(16), 0, dp(16), 0);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(card);
            bg.setCornerRadius(dp(18));
            bg.setStroke(dp(1), dark ? 0x66D2AA64 : 0x738B6A3E);
            chip.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40B8862F), bg, null));
            chip.setContentDescription("Open a " + c[0] + " file");
            final String[] mimes = c[1].split("\\|");
            chip.setOnClickListener(v -> cb.pick(mimes));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
            lp.rightMargin = dp(8);
            row.addView(chip, lp);
        }
        hs.addView(row);
        return hs;
    }

    private View sectionTitle(String text, String action, View.OnClickListener onAction) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, dp(6));
        ImageView star = new ImageView(a);
        star.setImageResource(R.drawable.asterisk);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(14), dp(14));
        slp.rightMargin = dp(6);
        row.addView(star, slp);
        TextView t = new TextView(a);
        t.setText(text);
        t.setTypeface(serifBold);
        t.setTextSize(17);
        t.setTextColor(dark ? 0xFFE9C98B : 0xFF3B2A1A);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (action != null) {
            TextView b = new TextView(a);
            b.setText(action);
            b.setTextSize(14);
            b.setTextColor(muted);
            b.setPadding(dp(12), dp(8), dp(4), dp(8));
            b.setOnClickListener(onAction);
            row.addView(b);
        }
        return row;
    }

    private GradientDrawable cardBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(card);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), rule);
        return bg;
    }

    private View divider() {
        View v = new View(a);
        v.setBackgroundColor(rule);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    /** A small picture of the file: its saved thumbnail, or a coloured seal with its kind. */
    private View seal(Recents.Entry e, int w, int h) {
        File thumb = recents.thumbFile(e.uri);
        if (thumb.exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(thumb.getPath());
            if (bmp != null) {
                ImageView iv = new ImageView(a);
                iv.setImageBitmap(bmp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                GradientDrawable frame = new GradientDrawable();
                frame.setColor(0xFFFFFDF7);
                frame.setCornerRadius(dp(4));
                frame.setStroke(dp(1), rule);
                iv.setBackground(frame);
                iv.setClipToOutline(true);
                iv.setLayoutParams(new LinearLayout.LayoutParams(dp(w), dp(h)));
                return iv;
            }
        }
        TextView s = new TextView(a);
        s.setText(e.kind);
        s.setTextSize(10);
        s.setTypeface(Typeface.DEFAULT_BOLD);
        s.setTextColor(0xFFFFF7E6);
        s.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Kinds.color(e.kind));
        bg.setCornerRadius(dp(4));
        s.setBackground(bg);
        s.setLayoutParams(new LinearLayout.LayoutParams(dp(w), dp(h)));
        return s;
    }

    private View pinnedCard(Recents.Entry e) {
        LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(12), 0, dp(10), 0);
        c.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40B8862F), cardBg(), null));
        c.addView(seal(e, 36, 46));
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(dp(10), 0, 0, 0);
        text.addView(line(e.name, 14, ink, true));
        text.addView(line(subtitle(e), 12, muted, false));
        c.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.setOnClickListener(v -> cb.openRecent(e));
        c.setOnLongClickListener(v -> { cb.recentMenu(e); return true; });
        c.setContentDescription(e.name + ", pinned");
        return c;
    }

    private View recentRow(Recents.Entry e) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(10), dp(12), dp(10));
        r.setMinimumHeight(dp(64));
        r.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40B8862F), null, new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
        r.addView(seal(e, 34, 44));
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(dp(12), 0, dp(8), 0);
        text.addView(line(e.name, 15, ink, true));
        text.addView(line(when(e.opened) + (e.size >= 0 ? " \u00b7 " + Html.size(e.size) : ""), 12.5f, muted, false));
        float p = e.progress();
        if (p >= 0) {
            ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgress(Math.round(p * 1000));
            bar.setProgressTintList(ColorStateList.valueOf(0xFFB8862F));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(dark ? 0xFF4A3A26 : 0xFFD9C59C));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
            lp.topMargin = dp(5);
            text.addView(bar, lp);
        }
        r.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView right = line(subtitle(e), 12.5f, ink, false);
        right.setGravity(Gravity.END);
        r.addView(right);
        r.setOnClickListener(v -> cb.openRecent(e));
        r.setOnLongClickListener(v -> { cb.recentMenu(e); return true; });
        return r;
    }

    private TextView line(String s, float size, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private static String subtitle(Recents.Entry e) {
        if (e.pages > 0 && e.page >= 0) return "p. " + (e.page + 1) + " / " + e.pages;
        if (e.duration > 0 && e.position >= 0) {
            long left = Math.max(0, (e.duration - e.position) / 1000);
            return String.format(Locale.US, "%d:%02d left", left / 60, left % 60);
        }
        if (e.pages > 0) return e.pages + (e.pages == 1 ? " page" : " pages");
        return e.kind.equals("FILE") ? "" : e.kind;
    }

    static String when(long t) {
        if (DateUtils.isToday(t)) return "Today " + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t));
        if (DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS)) return "Yesterday";
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, -6);
        if (t > c.getTimeInMillis()) return new SimpleDateFormat("EEE", Locale.getDefault()).format(new Date(t));
        return new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date(t));
    }
}
