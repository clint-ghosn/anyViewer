package com.anyviewer.app;

import android.app.ActionBar;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The only screen. Every file type is turned into a small HTML page and shown in a
 * WebView, which gives smooth scrolling and pinch-zoom for free. Images, PDF pages and
 * embedded pictures are served to the WebView from memory through a fake local address
 * (https://anyviewer.local/...). Nothing ever goes to the network.
 */
public class MainActivity extends Activity {

    static final String TAG = "anyViewer";
    static final String HOST = "anyviewer.local";
    static final String BASE = "https://" + HOST + "/";
    private static final int REQ_OPEN = 1;
    private static final int MENU_OPEN = 1;

    private WebView web;
    private View home;
    private boolean openedFromOtherApp;
    /** The file on screen, and the files to return to with Back (e.g. the ZIP a file was opened from). */
    private Source current;
    private final java.util.ArrayDeque<Source> history = new java.util.ArrayDeque<>();
    private ProgressBar progress;
    private Player player;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile Doc doc;
    private volatile String pageHtml = "";
    private int pageNo;
    private int loadToken;
    private int renderWidth;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        clearOldCache();

        int screen = getResources().getDisplayMetrics().widthPixels;
        renderWidth = Math.max(1080, Math.min(2200, (int) (screen * 1.6f)));

        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        home = buildHome();
        root.addView(home, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        player = new Player(this);
        root.addView(player.view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        progress = new ProgressBar(this);
        progress.setIndeterminateTintList(ColorStateList.valueOf(0xFFB8862F));
        progress.setVisibility(ProgressBar.GONE);
        root.addView(progress, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setDomStorageEnabled(true);           // for HTML files that use localStorage
        web.setWebViewClient(new LocalClient());
        web.setWebChromeClient(new WebChromeClient());  // lets HTML files show alert()/confirm()

        Uri uri = uriFrom(getIntent());
        openedFromOtherApp = uri != null;
        if (uri != null) open(uri); else showHome();
    }

    // ---------- Home screen ----------

    private static final String[][] FORMATS = {
        {"Documents", "PDF \u00b7 Word (.docx) \u00b7 OpenDocument (.odt)"},
        {"Spreadsheets", "Excel (.xlsx) \u00b7 OpenDocument (.ods) \u00b7 CSV \u00b7 TSV"},
        {"Presentations", "PowerPoint (.pptx) \u00b7 OpenDocument (.odp)"},
        {"E-books & email", "EPUB \u00b7 Email (.eml) with attachments \u00b7 RTF \u00b7 Markdown"},
        {"Images", "JPG \u00b7 PNG \u00b7 GIF \u00b7 WebP \u00b7 HEIC \u00b7 AVIF \u00b7 TIFF \u00b7 BMP \u00b7 SVG \u00b7 ICO"},
        {"Design & photo", "Photoshop (.psd .psb) \u00b7 Illustrator (.ai) \u00b7 EPS preview \u00b7 Camera RAW (CR2, CR3, NEF, ARW, ORF, RW2, RAF, DNG\u2026) \u00b7 Krita \u00b7 OpenRaster \u00b7 Sketch \u00b7 Procreate"},
        {"Apple files", "Pages \u00b7 Numbers \u00b7 Keynote (stored preview)"},
        {"Video", "MP4 \u00b7 WebM \u00b7 MKV \u00b7 MOV \u00b7 3GP \u00b7 TS"},
        {"Audio", "MP3 \u00b7 M4A \u00b7 AAC \u00b7 FLAC \u00b7 OGG \u00b7 Opus \u00b7 WAV \u00b7 MIDI \u00b7 AMR"},
        {"Web pages", "HTML, including buttons and scripts"},
        {"Text & code", "TXT \u00b7 JSON \u00b7 XML \u00b7 logs \u00b7 source code \u00b7 Jupyter notebooks"},
        {"Archives", "ZIP \u00b7 TAR \u00b7 GZ \u00b7 TGZ (tap a file inside to open it)"},
        {"And more", "Contacts (.vcf) \u00b7 Calendar (.ics) \u00b7 Fonts (TTF, OTF, WOFF) \u00b7 SQLite databases \u00b7 Android apps (.apk info) \u00b7 Certificates \u00b7 anything else as hex"},
    };

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private boolean isDark() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private View buildHome() {
        boolean dark = isDark();
        int ink = dark ? 0xFFEBDDC2 : 0xFF2B1B0E;
        int muted = dark ? 0xFFB09A76 : 0xFF6E5638;
        int brass = 0xFFB8862F;
        int border = dark ? 0x55D2AA64 : 0x598B6A3E;
        int cardBg = dark ? 0xCC221A12 : 0xD9FFFAEE;
        Typeface serif = Typeface.create("serif", Typeface.NORMAL);
        Typeface serifBold = Typeface.create("serif", Typeface.BOLD);
        Typeface serifItalic = Typeface.create("serif", Typeface.ITALIC);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);     // the window's parchment shows through
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(18), dp(20), dp(28));
        scroll.addView(col);

        android.widget.ImageView emblem = new android.widget.ImageView(this);
        emblem.setImageResource(R.drawable.emblem);
        emblem.setContentDescription("anyViewer");
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(190), dp(190));
        elp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(emblem, elp);

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(36);
        title.setTypeface(serifBold);
        title.setTextColor(ink);
        title.setGravity(Gravity.CENTER);
        title.setShadowLayer(dp(1), 0, dp(1), dark ? 0x66000000 : 0x33FFFFFF);
        col.addView(title);

        TextView tag = new TextView(this);
        tag.setText("Behold almost any file.\nNo ads, no tracking, no internet access.");
        tag.setTextSize(15);
        tag.setTypeface(serifItalic);
        tag.setTextColor(muted);
        tag.setGravity(Gravity.CENTER);
        tag.setLineSpacing(0, 1.15f);
        tag.setPadding(0, dp(4), 0, dp(8));
        col.addView(tag);

        col.addView(ornament(brass));

        Button open = new Button(this);
        open.setText("Open a file");
        open.setAllCaps(false);
        open.setTextSize(19);
        open.setTypeface(serifBold);
        open.setTextColor(0xFF2B1B0E);
        open.setStateListAnimator(null);
        android.graphics.drawable.GradientDrawable btn = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFFF0D58E, 0xFFD4A64A, 0xFFB8862F});
        btn.setCornerRadius(dp(12));
        btn.setStroke(dp(2), 0xFF5A3D1A);
        open.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x553B2A1A), btn, null));
        open.setElevation(dp(3));
        open.setOnClickListener(v -> pickFile());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58));
        blp.topMargin = dp(10);
        col.addView(open, blp);

        TextView hint = new TextView(this);
        hint.setText("Or choose anyViewer from \u201cOpen with\u201d in any app.");
        hint.setTextSize(13);
        hint.setTypeface(serifItalic);
        hint.setTextColor(muted);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(10), 0, dp(22));
        col.addView(hint);

        TextView supported = new TextView(this);
        supported.setText("\u2731  WHAT IT CAN SHOW  \u2731");
        supported.setTextSize(12);
        supported.setLetterSpacing(0.14f);
        supported.setTypeface(serifBold);
        supported.setTextColor(brass);
        supported.setGravity(Gravity.CENTER);
        supported.setPadding(0, 0, 0, dp(10));
        col.addView(supported);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(6), dp(16), dp(10));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(cardBg);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), border);
        card.setBackground(bg);
        for (int i = 0; i < FORMATS.length; i++) {
            String[] f = FORMATS[i];
            TextView name = new TextView(this);
            android.text.SpannableString label = new android.text.SpannableString("\u2731 " + f[0]);
            label.setSpan(new android.text.style.ForegroundColorSpan(brass), 0, 1, 0);
            name.setText(label);
            name.setTextSize(16);
            name.setTypeface(serifBold);
            name.setTextColor(ink);
            name.setPadding(0, dp(10), 0, 0);
            card.addView(name);
            TextView list = new TextView(this);
            list.setText(f[1]);
            list.setTextSize(14);
            list.setTypeface(serif);
            list.setTextColor(muted);
            list.setLineSpacing(0, 1.1f);
            list.setPadding(dp(18), dp(2), 0, dp(10));
            card.addView(list);
            if (i < FORMATS.length - 1) {
                View rule = new View(this);
                rule.setBackgroundColor(border);
                card.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
            }
        }
        col.addView(card);

        TextView notYet = new TextView(this);
        notYet.setText("Not yet: old Office files (.doc, .xls, .ppt), 7z and RAR archives, password-protected PDFs and ZIPs, DRM-protected e-books.");
        notYet.setTextSize(13);
        notYet.setTypeface(serifItalic);
        notYet.setTextColor(muted);
        notYet.setGravity(Gravity.CENTER);
        notYet.setPadding(dp(8), dp(16), dp(8), dp(4));
        col.addView(notYet);
        col.addView(ornament(brass));
        return scroll;
    }

    /** A small engraved divider: a line, the asterisk, a line. */
    private View ornament(int color) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp(6), 0, dp(6));
        for (int k = 0; k < 3; k++) {
            if (k == 1) {
                android.widget.ImageView star = new android.widget.ImageView(this);
                star.setImageResource(R.drawable.asterisk);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(18), dp(18));
                lp.leftMargin = dp(10);
                lp.rightMargin = dp(10);
                row.addView(star, lp);
            } else {
                View line = new View(this);
                line.setBackgroundColor(color & 0x99FFFFFF);
                row.addView(line, new LinearLayout.LayoutParams(dp(70), dp(1)));
            }
        }
        return row;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Uri uri = uriFrom(intent);
        if (uri != null) open(uri);
    }

    private static Uri uriFrom(Intent i) {
        if (i != null && Intent.ACTION_VIEW.equals(i.getAction())) return i.getData();
        return null;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // The home screen has its own big button.
        if (home == null || home.getVisibility() != View.VISIBLE)
            menu.add(0, MENU_OPEN, 0, "Open").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_OPEN) {
            pickFile();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No file picker available", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK && data != null && data.getData() != null) {
            open(data.getData());
        }
    }

    private void showHome() {
        loadToken++;                       // ignore any file still loading
        Doc d = doc;
        doc = null;
        if (d != null) d.close();
        player.stop();
        history.clear();
        current = null;
        setTitle(getString(R.string.app_name), null);
        progress.setVisibility(View.GONE);
        web.setVisibility(View.GONE);
        home.setVisibility(View.VISIBLE);
        invalidateOptionsMenu();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // Back from a file inside a ZIP/email returns to that ZIP/email first.
        if (home.getVisibility() != View.VISIBLE && !history.isEmpty()) { load(history.pop(), null); return; }
        // Back from a file goes to the home screen, unless another app sent the file.
        if (home.getVisibility() != View.VISIBLE && !openedFromOtherApp) showHome();
        else super.onBackPressed();
    }

    private void open(final Uri uri) {
        history.clear();
        load(null, uri);
    }

    /** Opens a file kept in the current document's memory and remembers where we came from. */
    private void openInner(String key) {
        Doc d = doc;
        byte[] bytes = d == null ? null : d.res.get(key);
        if (bytes == null) return;
        if (current != null) history.push(current);
        load(Source.fromBytes(this, key, bytes), null);
    }

    /** Loads either an in-memory Source or a file another app gave us (looked up on the worker thread). */
    private void load(final Source given, final Uri uri) {
        final int token = ++loadToken;
        home.setVisibility(View.GONE);
        player.stop();
        web.setVisibility(View.VISIBLE);
        invalidateOptionsMenu();
        web.getSettings().setJavaScriptEnabled(false);
        show(Html.page("", ""));            // clear the previous file while loading
        progress.setVisibility(ProgressBar.VISIBLE);
        worker.execute(() -> {
            Doc d;
            Source src = given;
            try {
                if (src == null) src = Source.fromUri(this, uri);
                d = DocLoader.load(src, renderWidth);
            } catch (Throwable t) {
                Log.w(TAG, "Couldn't open " + (src != null ? src.name : uri), t);
                d = Doc.message("Couldn't open file", Html.esc(friendly(t)));
            }
            final Doc ready = d;
            final Source opened = src;
            runOnUiThread(() -> {
                if (token != loadToken || isDestroyed()) {
                    ready.close();
                    return;
                }
                current = opened;
                Doc old = doc;
                doc = ready;
                if (old != null) old.close();
                progress.setVisibility(ProgressBar.GONE);
                setTitle(ready.title, ready.subtitle);
                if (ready.media != null) {
                    web.setVisibility(View.GONE);
                    player.play(ready.media, ready.audio, ready.title);
                } else {
                    // Scripts run only in HTML files the user opened; everything else stays script-free.
                    web.getSettings().setJavaScriptEnabled(ready.scripts);
                    show(ready.html);
                }
            });
        });
    }

    private static String friendly(Throwable t) {
        if (t instanceof OutOfMemoryError) return "This file is too big to show on this device.";
        String m = t.getMessage();
        return m != null && !m.isEmpty() ? m : t.getClass().getSimpleName();
    }

    /** The page itself is served by LocalClient, the same way as its pictures. */
    private void show(String html) {
        pageHtml = html;
        web.loadUrl(BASE + "page/" + (++pageNo) + ".html");
    }

    private void setTitle(String title, String subtitle) {
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setTitle(title);
            bar.setSubtitle(subtitle);
        }
    }

    private void clearOldCache() {
        File[] files = getCacheDir().listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.getName().startsWith("pdf-")) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        player.pause();
    }

    @Override
    protected void onDestroy() {
        player.stop();
        worker.shutdownNow();
        Doc d = doc;
        doc = null;
        if (d != null) d.close();
        web.destroy();
        super.onDestroy();
    }

    /** Serves the current document's pages and pictures; blocks everything else. */
    private class LocalClient extends WebViewClient {

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            String scheme = u.getScheme();
            // Leave WebView's own internal addresses (data:, about:, blob:) alone.
            if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
            if (!HOST.equals(u.getHost())) return empty(403);
            String path = u.getPath();
            if (path == null) return empty(404);
            if (path.equals("/favicon.ico")) return empty(404);
            if (path.startsWith("/ui/")) {                      // parchment and ornaments for the page styles
                try {
                    return new WebResourceResponse(Html.mimeFor(path), null, getAssets().open("ui/" + path.substring(4)));
                } catch (java.io.IOException e) {
                    return empty(404);
                }
            }
            Log.i(TAG, "Request " + path);
            if (path.startsWith("/page/")) {
                return new WebResourceResponse("text/html", "utf-8",
                        new ByteArrayInputStream(pageHtml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            }
            Doc d = doc;
            if (d == null) return empty(404);
            try {
                if (path.startsWith("/pdf/") && d.pdf != null) {
                    int dot = path.indexOf('.', 5);
                    int page = Integer.parseInt(path.substring(5, dot < 0 ? path.length() : dot));
                    return ok("image/png", d.pdf.renderPng(page, d.renderWidth));
                }
                if (path.startsWith("/res/")) {
                    String key = path.substring(5);
                    byte[] data = d.res.get(key);
                    if (data != null) return ok(Html.mimeFor(key), data);
                }
            } catch (Throwable t) {
                // Document was closed or a page failed to render: show a broken image.
                Log.w(TAG, "Couldn't serve " + path, t);
                return empty(500);
            }
            Log.w(TAG, "Not found: " + path);
            return empty(404);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if ("anyviewer".equals(u.getScheme())) {
                pickFile();
                return true;
            }
            if (HOST.equals(u.getHost())) {
                String path = u.getPath();
                if (path != null && path.startsWith("/open/")) {   // a file inside a ZIP or an email
                    openInner(path.substring(6));
                    return true;
                }
                return false;                                    // in-page jumps such as sheet tabs
            }
            if (!req.hasGesture()) return true;          // scripts can't redirect on their own
            // Links inside documents open in the browser, only when the user taps them.
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, u));
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(MainActivity.this, "No app can open this link", Toast.LENGTH_SHORT).show();
            }
            return true;
        }

        private WebResourceResponse ok(String mime, byte[] data) {
            return new WebResourceResponse(mime, null, new ByteArrayInputStream(data));
        }

        private WebResourceResponse empty(int code) {
            return new WebResourceResponse("text/plain", "utf-8", code, code == 403 ? "Blocked" : "Not Found",
                    null, new ByteArrayInputStream(new byte[0]));
        }
    }
}
