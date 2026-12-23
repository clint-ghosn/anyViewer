package io.github.clintghosn.mreye;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Parchment bottom sheets: file details, action menus, the format list, go to page. */
final class Sheets {
    private Sheets() { }

    static final class Action {
        final String label; final int icon; final Runnable run;
        Action(String label, int icon, Runnable run) { this.label = label; this.icon = icon; this.run = run; }
    }

    private static boolean dark(Activity a) {
        return (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int dp(Activity a, float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    /** A dialog anchored to the bottom with a parchment panel; returns {dialog, content column}. */
    private static Object[] sheet(Activity a) {
        boolean dark = dark(a);
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(a, 20), dp(a, 10), dp(a, 20), dp(a, 22));

        BitmapDrawable paper = new BitmapDrawable(a.getResources(),
                android.graphics.BitmapFactory.decodeResource(a.getResources(), R.drawable.parchment));
        paper.setTileModeXY(android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT);
        GradientDrawable edge = new GradientDrawable();
        edge.setColor(0x00000000);
        edge.setStroke(dp(a, 2), 0xFFB8862F);
        float r = dp(a, 22);
        edge.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        col.setBackground(new LayerDrawable(new android.graphics.drawable.Drawable[]{paper, edge}));
        col.setClipToOutline(true);
        col.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight() + (int) r, r);
            }
        });

        View handle = new View(a);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(dark ? 0x66D2AA64 : 0x735A3D1A);
        hb.setCornerRadius(dp(a, 2));
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(a, 40), dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(a, 14);
        col.addView(handle, hlp);

        ScrollView sv = new ScrollView(a);
        sv.addView(col);
        d.setContentView(sv);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.55f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.getAttributes().windowAnimations = android.R.style.Animation_InputMethod;
        }
        d.setCanceledOnTouchOutside(true);
        return new Object[]{d, col};
    }

    private static int ink(Activity a) { return dark(a) ? 0xFFEBDDC2 : 0xFF2B1B0E; }
    private static int muted(Activity a) { return dark(a) ? 0xFFB09A76 : 0xFF6E5638; }

    private static GradientDrawable card(Activity a) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark(a) ? 0xD9221A12 : 0xE0FFFAEE);
        bg.setCornerRadius(dp(a, 10));
        bg.setStroke(dp(a, 1), dark(a) ? 0x40D2AA64 : 0x4D8B6A3E);
        return bg;
    }

    private static View header(Activity a, String kind, String title, String subtitle) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (kind != null) {
            TextView seal = new TextView(a);
            seal.setText(kind);
            seal.setTextSize(11);
            seal.setTypeface(Typeface.DEFAULT_BOLD);
            seal.setTextColor(0xFFFFF7E6);
            seal.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Kinds.color(kind));
            bg.setCornerRadius(dp(a, 5));
            seal.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(a, 44), dp(a, 54));
            lp.rightMargin = dp(a, 14);
            row.addView(seal, lp);
        }
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(19);
        t.setTypeface(Typeface.create("serif", Typeface.BOLD));
        t.setTextColor(ink(a));
        text.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(a);
            s.setText(subtitle);
            s.setTextSize(13.5f);
            s.setTextColor(muted(a));
            text.addView(s);
        }
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setPadding(0, 0, 0, dp(a, 14));
        return row;
    }

    private static View actionsCard(Activity a, Dialog d, List<Action> actions) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(card(a));
        for (int i = 0; i < actions.size(); i++) {
            Action act = actions.get(i);
            if (i > 0) {
                View rule = new View(a);
                rule.setBackgroundColor(dark(a) ? 0x33D2AA64 : 0x338B6A3E);
                box.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
            }
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(a, 14), 0, dp(a, 14), 0);
            row.setMinimumHeight(dp(a, 52));
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40B8862F), null, new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
            ImageView ic = new ImageView(a);
            ic.setImageResource(act.icon);
            if (dark(a)) ic.setImageTintList(ColorStateList.valueOf(0xFFE9C46A));
            row.addView(ic, new LinearLayout.LayoutParams(dp(a, 22), dp(a, 22)));
            TextView label = new TextView(a);
            label.setText(act.label);
            label.setTextSize(15.5f);
            label.setTextColor(ink(a));
            label.setPadding(dp(a, 14), 0, 0, 0);
            row.addView(label);
            row.setOnClickListener(v -> { d.dismiss(); act.run.run(); });
            box.addView(row);
        }
        return box;
    }

    /** File details (design A4): facts grid, actions, and a footer link. */
    static void details(Activity a, String kind, String name, String subtitle, List<String[]> facts,
                        List<Action> actions, String footer, Runnable onFooter) {
        Object[] s = sheet(a);
        Dialog d = (Dialog) s[0];
        LinearLayout col = (LinearLayout) s[1];
        col.addView(header(a, kind, name, subtitle));
        if (!facts.isEmpty()) {
            LinearLayout grid = new LinearLayout(a);
            grid.setOrientation(LinearLayout.VERTICAL);
            grid.setBackground(card(a));
            grid.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 4));
            LinearLayout row = null;
            for (int i = 0; i < facts.size(); i++) {
                if (i % 2 == 0) { row = new LinearLayout(a); grid.addView(row); }
                LinearLayout cell = new LinearLayout(a);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setPadding(0, 0, dp(a, 8), dp(a, 8));
                TextView k = new TextView(a);
                k.setText(facts.get(i)[0]);
                k.setTextSize(12);
                k.setTextColor(muted(a));
                TextView v = new TextView(a);
                v.setText(facts.get(i)[1]);
                v.setTextSize(14.5f);
                v.setTextColor(ink(a));
                v.setSingleLine(true);
                v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                cell.addView(k);
                cell.addView(v);
                row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            if (facts.size() % 2 == 1) row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            col.addView(grid);
            col.addView(space(a, 12));
        }
        col.addView(actionsCard(a, d, actions));
        if (footer != null) {
            col.addView(space(a, 12));
            TextView f = new TextView(a);
            f.setText("\u2731  " + footer);
            f.setTextSize(14.5f);
            f.setTextColor(0xFFF3E6C8);
            f.setPadding(dp(a, 14), dp(a, 14), dp(a, 14), dp(a, 14));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF3B2A1A);
            bg.setCornerRadius(dp(a, 10));
            f.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40E9C46A), bg, null));
            f.setOnClickListener(v -> { d.dismiss(); onFooter.run(); });
            col.addView(f);
        }
        d.show();
    }

    /** A short menu with a title, such as the actions for one file inside a ZIP. */
    static void menu(Activity a, String kind, String title, String subtitle, List<Action> actions) {
        Object[] s = sheet(a);
        Dialog d = (Dialog) s[0];
        LinearLayout col = (LinearLayout) s[1];
        col.addView(header(a, kind, title, subtitle));
        col.addView(actionsCard(a, d, actions));
        d.show();
    }

    /** Explanatory text with one button (format list, default-app help). */
    static void info(Activity a, String title, CharSequence body, String button, Runnable onButton) {
        info(a, title, body, button, onButton, null, null);
    }

    /** As above, with a small text link under the body. */
    static void info(Activity a, String title, CharSequence body, String button, Runnable onButton, String link, Runnable onLink) {
        Object[] s = sheet(a);
        Dialog d = (Dialog) s[0];
        LinearLayout col = (LinearLayout) s[1];
        col.addView(header(a, null, title, null));
        TextView t = new TextView(a);
        t.setText(body);
        t.setTextSize(15);
        t.setLineSpacing(0, 1.2f);
        t.setTextColor(ink(a));
        col.addView(t);
        if (button != null) {
            col.addView(space(a, 16));
            col.addView(brassButton(a, button, () -> { d.dismiss(); onButton.run(); }));
        }
        if (link != null) {
            TextView l = new TextView(a);
            l.setText(link);
            l.setTextSize(14);
            l.setTextColor(dark(a) ? 0xFF8CC0E3 : 0xFF1F5F8B);
            l.setGravity(Gravity.CENTER_VERTICAL);
            l.setMinHeight(dp(a, 48));
            l.setOnClickListener(v -> { d.dismiss(); onLink.run(); });
            col.addView(l, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        d.show();
    }

    interface PageChosen { void go(int pageIndex); }

    /** Go to page: a number box and a Go button. */
    static void goTo(Activity a, int current, int count, PageChosen chosen) {
        Object[] s = sheet(a);
        Dialog d = (Dialog) s[0];
        LinearLayout col = (LinearLayout) s[1];
        col.addView(header(a, null, "Go to page", "1 to " + count + " \u00b7 now on " + (current + 1)));
        EditText num = new EditText(a);
        num.setInputType(InputType.TYPE_CLASS_NUMBER);
        num.setHint(String.valueOf(current + 1));
        num.setTextSize(22);
        num.setTextColor(ink(a));
        num.setHintTextColor(muted(a));
        num.setGravity(Gravity.CENTER);
        num.setImeOptions(EditorInfo.IME_ACTION_GO);
        num.setContentDescription("Page number");
        num.setBackground(card(a));
        num.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
        col.addView(num, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 56)));
        col.addView(space(a, 14));
        Runnable go = () -> {
            int p;
            try { p = Integer.parseInt(num.getText().toString().trim()); } catch (NumberFormatException e) { return; }
            d.dismiss();
            chosen.go(Math.max(1, Math.min(count, p)) - 1);
        };
        num.setOnEditorActionListener((v, actionId, e) -> { go.run(); return true; });
        col.addView(brassButton(a, "Go", go));
        Window w = d.getWindow();
        if (w != null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        num.requestFocus();
    }

    interface PasswordChosen { void open(String password); }

    /** Asks for a document's password. Nothing typed here is stored. */
    static void password(Activity a, String name, boolean wrong, PasswordChosen chosen) {
        Object[] s = sheet(a);
        Dialog d = (Dialog) s[0];
        LinearLayout col = (LinearLayout) s[1];
        col.addView(header(a, null, wrong ? "Wrong password" : "Enter password", wrong ? "That password didn't open " + name + ". Try again." : name));
        EditText pw = new EditText(a);
        pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pw.setTextSize(20);
        pw.setTextColor(ink(a));
        pw.setHintTextColor(muted(a));
        pw.setHint("Password");
        pw.setSingleLine(true);
        pw.setImeOptions(EditorInfo.IME_ACTION_GO);
        pw.setContentDescription("Password");
        pw.setBackground(card(a));
        pw.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
        col.addView(pw, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 56)));
        col.addView(space(a, 14));
        Runnable go = () -> {
            String v = pw.getText().toString();
            if (v.isEmpty()) return;
            d.dismiss();
            chosen.open(v);
        };
        pw.setOnEditorActionListener((v, actionId, e) -> { go.run(); return true; });
        col.addView(brassButton(a, "Open", go));
        Window w = d.getWindow();
        if (w != null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        pw.requestFocus();
    }

    static Button brassButton(Activity a, String text, Runnable run) {
        Button b = new Button(a);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTypeface(Typeface.create("serif", Typeface.BOLD));
        b.setTextColor(0xFF2B1B0E);
        b.setStateListAnimator(null);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFFF0D58E, 0xFFD4A64A, 0xFFB8862F});
        g.setCornerRadius(dp(a, 12));
        g.setStroke(dp(a, 2), 0xFF5A3D1A);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x553B2A1A), g, null));
        b.setOnClickListener(v -> run.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 52)));
        return b;
    }

    private static View space(Activity a, int h) {
        View v = new View(a);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(a, h)));
        return v;
    }
}
