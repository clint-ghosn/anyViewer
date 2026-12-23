package io.github.clintghosn.mreye;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.ActionBar;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.StyleSpan;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The only screen. Home (recent and pinned files) or a file. Every file is turned into a small HTML
 * page shown in a WebView, which gives smooth scrolling and pinch-zoom for free; audio and video use
 * Android's player. Pictures and PDF pages are served to the WebView from memory through a fake local
 * address (https://mreye.local/...). Nothing ever goes to the network.
 */
public class MainActivity extends Activity implements Home.Callbacks {

    static final String TAG = "MrEye";
    static final String HOST = "mreye.local";
    static final String BASE = "https://" + HOST + "/";
    private static final int REQ_OPEN = 1, REQ_SAVE = 2;
    private static final int M_FIND = 1, M_SHARE = 2, M_MORE = 3;

    private WebView web;
    private Home home;
    private Opening opening;
    private Player player;
    private View loading;
    private ProgressBar loadingBar;
    private TextView loadingTitle, loadingStatus;
    private ObjectAnimator haloSpin;
    private LinearLayout pdfBar, findBar, imagePill;
    private TextView pagePill, findCount;
    private EditText findInput;
    private View pillPrev, pillNext;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Recents recents;
    private volatile Doc doc;
    private volatile String pageHtml = "";
    private int pageNo, loadToken, renderWidth;
    /** True from the start of a load until its result is on screen; the loading screen only appears while it is. */
    private boolean loadingNow;
    private boolean openedFromOtherApp, homeShowing, gridShowing, resultsShowing, chromeHidden;

    /** Where Back goes: the archive or email a file was opened from, and which folder/page it was on. */
    private static final class Item {
        final Source src; final String dir; final int page;
        Item(Source src, String dir, int page) { this.src = src; this.dir = dir; this.page = page; }
    }
    private final ArrayDeque<Item> history = new ArrayDeque<>();
    private Source current;
    private Recents.Entry entry;          // the recent-list entry of the file on screen, if any
    private int currentPage, pendingPage = -1, pendingPageFor = -1;
    private String pendingDir;
    /** Pictures next to the one on screen inside the same archive folder, for previous/next. */
    private List<String> siblings;
    private Map<String, byte[]> siblingFiles;
    /** The large container (disc image, big ZIP) whose files may still be opened; closed when another file is opened. */
    private Packed activePacked;
    private int siblingIndex;
    private byte[] pendingSave;

    // ---------- Setup ----------

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        clearOldCache();
        recents = new Recents(this);
        int screen = getResources().getDisplayMetrics().widthPixels;
        renderWidth = Math.max(1080, Math.min(2200, (int) (screen * 1.6f)));

        FrameLayout root = new FrameLayout(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, match());

        findBar = buildFindBar();
        column.addView(findBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        FrameLayout stage = new FrameLayout(this);
        column.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        web = new WebView(this);
        stage.addView(web, match());
        home = new Home(this, recents, this);
        stage.addView(home.view, match());
        player = new Player(this);
        stage.addView(player.view, match());

        pagePill = new TextView(this);
        pagePill.setTextColor(0xFFF3E6C8);
        pagePill.setTextSize(14);
        pagePill.setPadding(dp(12), dp(6), dp(12), dp(6));
        pagePill.setBackground(pill(0xE01E140A));
        pagePill.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        plp.setMargins(0, dp(12), dp(12), 0);
        stage.addView(pagePill, plp);

        imagePill = buildImagePill();
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ilp.bottomMargin = dp(28);
        stage.addView(imagePill, ilp);

        pdfBar = buildPdfBar();
        column.addView(pdfBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(66)));

        loading = buildLoading();
        root.addView(loading, match());
        opening = new Opening(this);
        root.addView(opening, match());
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 35) keepClearOfSystemBars(root);
        // Android 16 no longer calls onBackPressed() by itself; older versions ignore this and still do.
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
        }

        ActionBar bar = getActionBar();
        if (bar != null) bar.setHomeAsUpIndicator(R.drawable.ic_back);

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
        web.setWebChromeClient(new WebChromeClient() {   // also lets HTML files show alert()/confirm()
            @Override public void onReceivedTitle(WebView view, String title) {
                if (title != null && title.startsWith("page:")) {
                    try { onPage(Integer.parseInt(title.substring(5))); } catch (NumberFormatException ignored) { }
                }
            }
        });
        web.setFindListener((active, count, done) -> {
            if (!done) return;
            findCount.setText(count == 0 ? "No matches" : (active + 1) + " of " + count);
        });
        GestureDetector taps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            private Doc touched;
            @Override public boolean onDown(MotionEvent e) { touched = doc; return false; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                Doc d = doc;
                if (d != null && d == touched && d.image && !homeShowing) setChromeHidden(!chromeHidden);
                return false;
            }
        });
        web.setOnTouchListener((v, e) -> { taps.onTouchEvent(e); return false; });

        Uri uri = uriFrom(getIntent());
        openedFromOtherApp = uri != null;
        if (uri != null) open(uri); else showHome();
    }

    /**
     * Android 15 and later draw the app behind the status and navigation bars and ignore the theme's bar
     * colours. This keeps everything clear of them (and of the keyboard and camera cut-out) and paints the
     * strips behind them in ink, as on older versions.
     */
    @android.annotation.TargetApi(35)
    private void keepClearOfSystemBars(View root) {
        final android.graphics.Rect strips = new android.graphics.Rect();
        final android.graphics.Paint ink = new android.graphics.Paint();
        ink.setColor(getColor(R.color.ink_bar_dark));
        final View decor = getWindow().getDecorView();
        final android.graphics.drawable.Drawable paper = getDrawable(R.drawable.parchment_bg);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{paper}) {
            @Override public void draw(android.graphics.Canvas c) {
                super.draw(c);
                android.graphics.Rect b = getBounds();
                c.drawRect(b.left, b.top, b.right, b.top + strips.top, ink);
                c.drawRect(b.left, b.bottom - strips.bottom, b.right, b.bottom, ink);
                c.drawRect(b.left, b.top, b.left + strips.left, b.bottom, ink);
                c.drawRect(b.right - strips.right, b.top, b.right, b.bottom, ink);
            }
        });
        decor.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            strips.set(i.left, i.top, i.right, i.bottom);
            v.invalidate();
            return v.onApplyWindowInsets(insets);
        });
        // What reaches here is only what the title bar's own layout hasn't already made room for.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable pill(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(30));
        g.setStroke(dp(1), 0xB3B8862F);
        return g;
    }

    private ImageButton iconButton(int icon, String label, View.OnClickListener click) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setContentDescription(label);
        b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x40E9C46A), null, null));
        b.setOnClickListener(click);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return b;
    }

    // ---------- Opening files ----------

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
    public void pick(String[] mimeTypes) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        if (mimeTypes != null) i.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No file picker available", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_OPEN) {
            open(data.getData());
        } else if (requestCode == REQ_SAVE && pendingSave != null) {
            byte[] bytes = pendingSave;
            pendingSave = null;
            Uri target = data.getData();
            worker.execute(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(target)) {
                    if (out == null) throw new java.io.IOException();
                    out.write(bytes);
                    ui.post(() -> Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show());
                } catch (Exception e) {
                    ui.post(() -> Toast.makeText(this, "Couldn't save the file", Toast.LENGTH_LONG).show());
                }
            });
        }
    }

    @Override
    public void openRecent(Recents.Entry e) {
        open(Uri.parse(e.uri));
    }

    private void open(final Uri uri) {
        history.clear();
        siblings = null;
        // Every file opens with Mr. Eye: from the home screen's eye, or (from another app) in the middle.
        RectF from = homeShowing ? home.eyeOnScreen() : null;
        ActionBar ab = getActionBar();
        if (ab != null) ab.hide();          // nothing over Mr. Eye while he plays
        opening.start(from, () -> {
            if (!homeShowing) home.view.setVisibility(View.GONE);
            ActionBar bar = getActionBar();
            if (bar != null && !homeShowing) bar.show();
            if (loadingNow && !homeShowing) showLoading(pendingLoadName);   // still reading: now the progress shows
        }, null);
        load(null, uri, null);
    }

    /** Opens a file kept in the current document's memory and remembers where we came from. */
    private void openInner(String key) {
        Doc d = doc;
        Source inner = d == null ? null : Source.inner(this, d.res, key);
        if (inner == null) return;
        if (current != null) history.push(new Item(current, d.dir, currentPage));
        siblings = null;
        if (d.archive && Html.browserImage(key)) {
            String folder = key.substring(0, key.lastIndexOf('/') + 1);
            siblings = new ArrayList<>();
            for (String k : d.res.keySet())
                if (k.startsWith(folder) && k.indexOf('/', folder.length()) < 0 && Html.browserImage(k) && !k.startsWith("__MACOSX/")) siblings.add(k);
            java.util.Collections.sort(siblings, String.CASE_INSENSITIVE_ORDER);
            siblingFiles = d.res;
            siblingIndex = siblings.indexOf(key);
        }
        load(inner, null, null);
    }

    private void stepSibling(int delta) {
        if (siblings == null) return;
        int i = siblingIndex + delta;
        if (i < 0 || i >= siblings.size()) return;
        siblingIndex = i;
        String key = siblings.get(i);
        Source s = Source.inner(this, siblingFiles, key);
        if (s != null) load(s, null, null);
    }

    /** Loads an in-memory Source or a file another app gave us (looked up on the worker thread). */
    private void load(final Source given, final Uri uri, final String dir) {
        final int token = ++loadToken;
        homeShowing = false;
        if (!opening.running()) {           // while Mr. Eye plays, the home screen stays until the reveal
            home.view.setVisibility(View.GONE);
            ActionBar bar = getActionBar();
            if (bar != null) bar.show();
        }
        player.stop();
        setChromeHidden(false);
        hideFind();
        gridShowing = resultsShowing = false;
        pdfBar.setVisibility(View.GONE);
        pagePill.setVisibility(View.GONE);
        imagePill.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
        web.getSettings().setJavaScriptEnabled(false);
        show(Html.page("", ""));            // clear the previous file while loading
        pendingDir = dir;
        final Source[] holder = {given};
        loadingHolder = holder;
        loadingNow = true;
        ui.postDelayed(() -> { if (token == loadToken && loadingNow) showLoading(given == null ? null : given.name); }, 350);

        worker.execute(() -> {
            Doc d;
            Source src = given;
            try {
                if (src == null) { src = Source.fromUri(this, uri); holder[0] = src; }
                d = DocLoader.load(src, renderWidth);
            } catch (Throwable t) {
                Log.w(TAG, "Couldn't open " + (src != null ? src.name : uri), t);
                d = problemFor(t, src);
            }
            if (d.title == null || d.problem) d.title = src != null ? src.name : "Mr. Eye";
            final Doc ready = d;
            final Source opened = src;
            ui.post(() -> {
                if (token != loadToken || isDestroyed()) {
                    ready.close();
                    return;
                }
                loadingNow = false;
                hideLoading();
                showDoc(opened, ready);
            });
        });
    }

    /** Asks for the locked PDF's password, then opens it again with it. */
    private void askPassword(boolean wrong) {
        final Source src = current;
        if (src == null) return;
        Sheets.password(this, src.name, wrong, pw -> {
            src.password = pw;
            src.cancelled = false;
            load(src, null, null);
        });
    }

    private Doc problemFor(Throwable t, Source src) {
        if (t instanceof DocLoader.PdfPasswordNeeded) {
            Doc p = Doc.problem(((DocLoader.PdfPasswordNeeded) t).wrong ? "Wrong password" : "This PDF is locked",
                Html.esc(t.getMessage()) + " Type its password to open it.", true, "/do/password", "Enter password");
            p.askPassword = true;
            p.wrongPassword = ((DocLoader.PdfPasswordNeeded) t).wrong;
            return p;
        }
        String m = t.getMessage() == null ? "" : t.getMessage();
        String low = m.toLowerCase(java.util.Locale.ROOT);
        if (t instanceof OutOfMemoryError || low.contains("too large"))
            return Doc.problem("This file is too big to preview", Html.esc(m.isEmpty() ? "It doesn't fit in this phone's memory." : m), false);
        if (low.contains("password") || low.contains("drm") || low.contains("copy-protected"))
            return Doc.problem("This file is locked", Html.esc(m), true);
        if (t instanceof SecurityException || (src == null && (t instanceof java.io.FileNotFoundException || low.contains("permission"))))
            return Doc.problem("This file can't be reached any more",
                "It came from another app, which only allowed access while it was open. Open it again from that app, or choose it with Open a file.", false);
        if (low.contains("damaged"))
            return Doc.problem("This file looks damaged", Html.esc(m), false);
        if (low.contains("can't") || low.contains("not supported") || low.contains("isn't supported") || low.contains("doesn't know"))
            return Doc.problem("This file type can't be shown yet", Html.esc(m), false);
        if (low.equals("cancelled."))
            return Doc.problem("Opening was cancelled", "Nothing was changed.", false);
        return Doc.problem("This file couldn't be opened", Html.esc(m.isEmpty() ? t.getClass().getSimpleName() : m), false);
    }

    private void showDoc(Source src, Doc ready) {
        Doc old = doc;
        doc = ready;
        if (old != null) old.close();
        current = src;
        if (src != null && src.uri != null && ready.res != activePacked) {   // a new file from outside
            if (activePacked != null) activePacked.close();
            activePacked = ready.res instanceof Packed ? (Packed) ready.res : null;
        } else if (ready.res instanceof Packed && ready.res != activePacked) {
            if (activePacked != null) activePacked.close();
            activePacked = (Packed) ready.res;
        }
        if (ready.askPassword) ui.post(() -> { if (doc == ready) askPassword(ready.wrongPassword); });
        ready.findable = !ready.problem && ready.pdf == null && !ready.image && ready.media == null && !ready.archive;
        entry = null;
        String ext = src != null ? src.ext() : "";
        if (src != null && src.uri != null && !ready.problem) {
            entry = recents.opened(src, Kinds.of(ready, ext));
            if (ready.pdf != null) { entry.pages = ready.pdf.count; recents.setPage(entry.uri, Math.max(0, entry.page), entry.pages); }
            makeThumbnail(src, ready, entry.uri);
        }
        String subtitle = ready.subtitle;
        if (siblings != null && ready.image) subtitle = (siblingIndex + 1) + " of " + siblings.size() + " in this folder";
        setTitle(ready.title, subtitle);
        invalidateOptionsMenu();

        if (ready.media != null) {
            web.setVisibility(View.GONE);
            if (entry != null && entry.position > 0) player.startAt = (int) entry.position;
            player.play(ready.media, ready.audio, ready.title);
            return;
        }
        web.getSettings().setJavaScriptEnabled(ready.scripts);
        if (ready.archive && pendingDir != null) ready.dir = pendingDir;
        pendingPage = -1;
        if (ready.pdf != null) {
            currentPage = 0;
            int resume = entry != null ? entry.page : -1;
            if (resume > 0) {
                pendingPage = resume;
                if (history.isEmpty()) Toast.makeText(this, "Back on page " + (resume + 1), Toast.LENGTH_SHORT).show();
            }
        }
        if (ready.archive) {
            show(Archives.page(ready, ready.dir));
        } else {
            show(ready.html);
        }
        if (ready.pdf != null) {
            pdfBar.setVisibility(View.VISIBLE);
            updatePill();
        }
        if (ready.image) {
            boolean nav = siblings != null && siblings.size() > 1;
            pillPrev.setVisibility(nav ? View.VISIBLE : View.GONE);
            pillNext.setVisibility(nav ? View.VISIBLE : View.GONE);
            pillPrev.setAlpha(nav && siblingIndex > 0 ? 1f : 0.35f);
            pillNext.setAlpha(nav && siblingIndex < siblings.size() - 1 ? 1f : 0.35f);
            imagePill.setVisibility(View.VISIBLE);
        }
    }

    /** Saves a small picture of the file for the recent list (PDF first page, photo, video frame). */
    private void makeThumbnail(Source src, Doc d, String key) {
        worker.execute(() -> {
            Bitmap bmp = null;
            try {
                if (d.pdf != null) bmp = d.pdf.thumbnail(0, 200);
                else if (d.image && !d.res.isEmpty()) {
                    byte[] b = d.res.values().iterator().next();
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(b, 0, b.length, o);
                    int sample = 1;
                    while (o.outWidth / sample > 400) sample *= 2;
                    BitmapFactory.Options o2 = new BitmapFactory.Options();
                    o2.inSampleSize = sample;
                    bmp = BitmapFactory.decodeByteArray(b, 0, b.length, o2);
                } else if (d.media != null && !d.audio) {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    try {
                        r.setDataSource(this, d.media);
                        Bitmap frame = r.getFrameAtTime(1_000_000);
                        if (frame != null) bmp = Bitmap.createScaledBitmap(frame, 240, Math.max(1, 240 * frame.getHeight() / Math.max(1, frame.getWidth())), true);
                    } finally {
                        try { r.release(); } catch (Exception ignored) { }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "No thumbnail for " + src.name, t);
            }
            if (bmp != null) recents.saveThumb(key, bmp);
        });
    }

    private void show(String html) {
        pageHtml = html;
        web.loadUrl(BASE + "page/" + (++pageNo) + ".html");
        // A page jump set before this call belongs to this page, not to one still finishing.
        if (pendingPage >= 0) pendingPageFor = pageNo;
    }

    private void setTitle(String title, String subtitle) {
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setTitle(title);
            bar.setSubtitle(subtitle);
            bar.setDisplayHomeAsUpEnabled(!homeShowing);
        }
    }

    // ---------- Home ----------

    private void showHome() {
        loadToken++;                       // ignore any file still loading
        loadingNow = false;
        hideLoading();
        Doc d = doc;
        doc = null;
        if (d != null) d.close();
        player.stop();
        history.clear();
        current = null;
        entry = null;
        siblings = null;
        homeShowing = true;
        setChromeHidden(false);
        hideFind();
        pdfBar.setVisibility(View.GONE);
        pagePill.setVisibility(View.GONE);
        imagePill.setVisibility(View.GONE);
        web.setVisibility(View.GONE);
        home.refresh();
        home.showLibrary(false);
        home.view.setVisibility(View.VISIBLE);
        setTitle(getString(R.string.app_name), null);
        ActionBar bar = getActionBar();
        if (bar != null) bar.hide();        // the home screen has no title bar: Mr. Eye is the title
        // The guide, once: only when Mr. Eye was opened directly, never when another app sent a file.
        final android.content.SharedPreferences prefs = getSharedPreferences("mreye", MODE_PRIVATE);
        if (!openedFromOtherApp && !prefs.getBoolean("guided", false)) {
            home.view.post(() -> { if (homeShowing) home.showGuide(() -> prefs.edit().putBoolean("guided", true).apply()); });
        }
        invalidateOptionsMenu();
    }

    private static final String[][] FORMATS = {
        {"Documents", "PDF, including password-protected PDFs on Android 15 and later \u00b7 Word (.docx .doc) \u00b7 OpenDocument (.odt) \u00b7 RTF \u00b7 Markdown"},
        {"Spreadsheets", "Excel (.xlsx .xls) \u00b7 OpenDocument (.ods) \u00b7 CSV \u00b7 TSV \u00b7 SQLite databases"},
        {"Presentations", "PowerPoint (.pptx .ppt) \u00b7 OpenDocument (.odp)"},
        {"E-books & email", "EPUB \u00b7 Email (.eml) and Outlook (.msg) messages, with attachments"},
        {"Images", "JPG \u00b7 PNG \u00b7 GIF \u00b7 WebP \u00b7 HEIC \u00b7 AVIF \u00b7 TIFF \u00b7 BMP \u00b7 SVG \u00b7 ICO"},
        {"Design & photo", "Photoshop (.psd .psb) \u00b7 Illustrator (.ai) \u00b7 EPS preview \u00b7 Camera RAW \u00b7 Krita \u00b7 OpenRaster \u00b7 Sketch \u00b7 Procreate \u00b7 Pages, Numbers, Keynote previews"},
        {"Video & audio", "MP4 \u00b7 WebM \u00b7 MKV \u00b7 MOV \u00b7 MP3 \u00b7 M4A \u00b7 FLAC \u00b7 OGG \u00b7 Opus \u00b7 WAV \u00b7 MIDI"},
        {"Web & code", "HTML (with scripts) \u00b7 TXT \u00b7 JSON \u00b7 XML \u00b7 source code \u00b7 Jupyter notebooks"},
        {"Archives & discs", "ZIP \u00b7 TAR \u00b7 GZ \u00b7 TGZ \u00b7 ISO disc images (ISO 9660 and UDF), with folders; open any file inside"},
        {"Game & system files", "Game ROM details: NES, SNES, Game Boy, Game Boy Color, Game Boy Advance, Nintendo 64, Nintendo DS, Genesis / Mega Drive \u00b7 PSP and PlayStation disc details \u00b7 Android update packages \u00b7 Android apps (.apk)"},
        {"And more", "Contacts (.vcf) \u00b7 Calendar (.ics) \u00b7 Fonts \u00b7 Certificates \u00b7 anything else as hex"},
    };

    @Override
    public void showFormats() {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (String[] f : FORMATS) {
            int start = sb.length();
            sb.append("\u2731 ").append(f[0]).append('\n');
            sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(f[1]).append("\n\n");
        }
        int soon = sb.length();
        sb.append("\u2731 Coming soon\n");
        sb.setSpan(new StyleSpan(Typeface.BOLD), soon, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("Kindle and FB2 e-books \u00b7 CBZ comics \u00b7 Subtitles \u00b7 Song tags and cover art \u00b7 7z, XZ and BZ2 archives \u00b7 3D models \u00b7 GPS routes");
        Sheets.info(this, "What files can you view?", sb, null, null, "Privacy", this::showPrivacy);
    }

    /** Google Play asks for the privacy policy inside the app as well as on the store page. Same text as docs/privacy.html. */
    private void showPrivacy() {
        Sheets.info(this, "Privacy", "Files are read on this device only. There is no internet permission, so nothing can be sent anywhere. "
                + "No personal or usage data is collected or shared.\n\n"
                + "The list of recent files, with small previews, is kept in the app's private storage. Clear it from All files, or uninstall the app to delete it.\n\n"
                + "When you share a file, open it in another app or tap a link, it goes to the app you pick, and that app's own policy applies.",
                null, null);
    }

    @Override
    public void recentMenu(Recents.Entry e) {
        List<Sheets.Action> acts = new ArrayList<>();
        acts.add(new Sheets.Action("Open", R.drawable.ic_s_open, () -> openRecent(e)));
        acts.add(new Sheets.Action(e.pinned ? "Unpin from home" : "Pin to home", R.drawable.ic_s_pin, () -> {
            recents.setPinned(e.uri, !e.pinned);
            home.refresh();
        }));
        acts.add(new Sheets.Action("Remove from recent files", R.drawable.ic_s_remove, () -> {
            recents.remove(e.uri);
            home.refresh();
        }));
        Sheets.menu(this, e.kind, e.name, Library.when(e.opened) + (e.size >= 0 ? " \u00b7 " + Html.size(e.size) : ""), acts);
    }

    @Override
    public void clearRecents() {
        Sheets.info(this, "Clear recent files?", "This only clears the list. Your files stay where they are, and pinned files stay on the home screen.",
                "Clear the list", () -> { recents.clearUnpinned(); home.refresh(); });
    }

    // ---------- Toolbar ----------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        Doc d = doc;
        if (homeShowing || d == null) return true;
        if (d.findable) menu.add(0, M_FIND, 0, "Find").setIcon(R.drawable.ic_search).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        if (!d.problem) menu.add(0, M_SHARE, 0, "Share").setIcon(R.drawable.ic_share).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, M_MORE, 0, "Details and more").setIcon(R.drawable.ic_more).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home: onBackPressed(); return true;
            case M_FIND: showFind(); return true;
            case M_SHARE: share(); return true;
            case M_MORE: showDetails(); return true;
            default: return super.onOptionsItemSelected(item);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (opening.running()) return;       // the opening always plays to the end
        if (homeShowing && home.back()) return;
        Doc d = doc;
        if (findBar.getVisibility() == View.VISIBLE) { hideFind(); return; }
        if (chromeHidden) { setChromeHidden(false); return; }
        if (d != null && (gridShowing || resultsShowing)) { backToPages(currentPage); return; }
        if (d != null && d.archive && d.dir.length() > Archives.soleFolder(d.res).length()) {
            String up = d.dir.substring(0, d.dir.length() - 1);
            showFolder(up.contains("/") ? up.substring(0, up.lastIndexOf('/') + 1) : "");
            return;
        }
        if (!homeShowing && !history.isEmpty()) {
            Item it = history.pop();
            siblings = null;
            load(it.src, null, it.dir);
            return;
        }
        if (!homeShowing && !openedFromOtherApp) { showHome(); return; }
        super.onBackPressed();
    }

    private void showFolder(String dir) {
        Doc d = doc;
        if (d == null || !d.archive) return;
        d.dir = dir;
        show(Archives.page(d, dir));
    }

    // ---------- Details, sharing, printing ----------

    private String kindLabel(String kind) {
        switch (kind) {
            case "PDF": return "PDF document";
            case "IMG": return "Picture";
            case "VID": return "Video";
            case "AUD": return "Audio";
            case "DOC": return "Document";
            case "XLS": return "Spreadsheet";
            case "PPT": return "Presentation";
            case "ZIP": return "Archive";
            case "BOOK": return "E-book";
            case "MAIL": return "Email";
            case "WEB": return "Web page";
            default: return kind.equals("FILE") ? "File" : kind + " file";
        }
    }

    private String sourceApp(Uri uri) {
        if (uri == null || uri.getAuthority() == null) return null;
        try {
            ProviderInfo p = getPackageManager().resolveContentProvider(uri.getAuthority(), 0);
            if (p != null) return String.valueOf(p.applicationInfo.loadLabel(getPackageManager()));
        } catch (Exception ignored) { }
        return null;
    }

    private void showDetails() {
        Doc d = doc;
        Source src = current;
        if (d == null || src == null) return;
        String kind = Kinds.of(d, src.ext());
        List<String[]> facts = new ArrayList<>();
        facts.add(new String[]{"Type", kindLabel(kind)});
        if (d.pdf != null) facts.add(new String[]{"Pages", String.valueOf(d.pdf.count)});
        long size = src.size >= 0 ? src.size : src.data != null ? src.data.length : -1;
        if (size >= 0) facts.add(new String[]{"Size", Html.size(size)});
        String from = src.uri != null ? sourceApp(src.uri) : (!history.isEmpty() ? "Inside " + history.peek().src.name : null);
        if (from != null) facts.add(new String[]{"From", from});
        if (entry != null) facts.add(new String[]{"Last opened", Library.when(entry.opened)});
        if (d.subtitle != null && d.pdf == null) facts.add(new String[]{"Contents", d.subtitle});

        List<Sheets.Action> acts = new ArrayList<>();
        if (!d.problem) acts.add(new Sheets.Action("Share", R.drawable.ic_s_share, this::share));
        acts.add(new Sheets.Action("Open with another app", R.drawable.ic_s_openwith, this::openWithOther));
        if (src.data != null) acts.add(new Sheets.Action("Save a copy to your phone", R.drawable.ic_s_save, () -> saveCopy(src.name, src.data)));
        if (entry != null) {
            final Recents.Entry e = entry;
            acts.add(new Sheets.Action(e.pinned ? "Unpin from home" : "Pin to home", R.drawable.ic_s_pin, () -> {
                e.pinned = !e.pinned;
                recents.setPinned(e.uri, e.pinned);
                Toast.makeText(this, e.pinned ? "Pinned to home" : "Unpinned", Toast.LENGTH_SHORT).show();
            }));
        }
        if (!d.problem && d.media == null && !d.archive) acts.add(new Sheets.Action("Print", R.drawable.ic_s_print, this::print));
        if (d.findable || d.pdf != null) acts.add(new Sheets.Action("Find in this file", R.drawable.ic_s_find, this::showFind));

        String subtitle = d.pdf != null ? "You're on page " + (currentPage + 1) + " of " + d.pdf.count : d.subtitle;
        String footer = src.uri != null && !d.problem ? "Open " + plural(kindLabel(kind)) + " here by default" : null;
        Sheets.details(this, kind, src.name, subtitle, facts, acts, footer, () -> defaultHelp(plural(kindLabel(kind))));
    }

    private static String plural(String s) {
        if (s.endsWith("y")) return s.substring(0, s.length() - 1) + "ies";
        if (s.equals("Audio")) return "audio files";
        return s.endsWith("s") ? s : s + "s";
    }

    private void defaultHelp(String what) {
        Sheets.info(this, "Open " + what + " here by default",
                "1.  Open one from your Files app, a download or an email.\n"
                + "2.  When Android asks which app to use, choose Mr. Eye.\n"
                + "3.  Tap Always.\n\n"
                + "If another app already opens them automatically, open that app's settings, tap \u201cOpen by default\u201d and clear its defaults first.",
                "Open app settings", () -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                    } catch (ActivityNotFoundException ignored) { }
                });
    }

    /** A content:// link other apps can read: the original file, or a private copy of an inner file. */
    private Uri shareableUri(Source src) throws java.io.IOException {
        if (src.uri != null) return src.uri;
        return ShareProvider.publish(this, src.name, src.data);
    }

    private String mimeOf(Source src) {
        return src.mime != null && !src.mime.equals("application/octet-stream") ? src.mime : ShareProvider.mimeOf(src.name);
    }

    /** Runs {@code then} with a link other apps can read; files inside large containers are copied out first. */
    private void withShareableUri(Source src, java.util.function.Consumer<Uri> then, String failure) {
        if (src.uri != null || src.data != null) {
            try { then.accept(shareableUri(src)); }
            catch (Exception e) { Toast.makeText(this, failure, Toast.LENGTH_LONG).show(); }
            return;
        }
        worker.execute(() -> {
            try {
                Uri u = ShareProvider.publish(this, src.name, src.readAll());
                ui.post(() -> {
                    try { then.accept(u); }
                    catch (Exception e) { Toast.makeText(this, failure, Toast.LENGTH_LONG).show(); }
                });
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, failure, Toast.LENGTH_LONG).show());
            }
        });
    }

    private void share() {
        Source src = current;
        if (src == null) return;
        if (src.uri == null && src.data == null) { withShareableUri(src, u -> sendShare(src, u), "Couldn't share this file"); return; }
        try {
            Uri uri = shareableUri(src);
            sendShare(src, uri);
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't share this file", Toast.LENGTH_LONG).show();
        }
    }

    private void sendShare(Source src, Uri uri) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mimeOf(src));
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newRawUri(src.name, uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Share " + src.name));
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't share this file", Toast.LENGTH_LONG).show();
        }
    }

    private void openWithOther() {
        Source src = current;
        if (src == null) return;
        if (src.uri == null && src.data == null) { withShareableUri(src, u -> viewWith(src, u), "No other app can open this file"); return; }
        try {
            viewWith(src, shareableUri(src));
        } catch (Exception e) {
            Toast.makeText(this, "No other app can open this file", Toast.LENGTH_LONG).show();
        }
    }

    private void viewWith(Source src, Uri uri) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mimeOf(src));
            view.setClipData(ClipData.newRawUri(src.name, uri));
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(view, "Open with");
            chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new ComponentName[]{new ComponentName(this, MainActivity.class)});
            startActivity(chooser);
        } catch (Exception e) {
            Toast.makeText(this, "No other app can open this file", Toast.LENGTH_LONG).show();
        }
    }

    private void saveCopy(String name, byte[] bytes) {
        pendingSave = bytes;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(ShareProvider.mimeOf(name));
        i.putExtra(Intent.EXTRA_TITLE, name.substring(name.lastIndexOf('/') + 1));
        try {
            startActivityForResult(i, REQ_SAVE);
        } catch (ActivityNotFoundException e) {
            pendingSave = null;
            Toast.makeText(this, "No app can save files here", Toast.LENGTH_LONG).show();
        }
    }

    private void print() {
        Doc d = doc;
        Source src = current;
        if (d == null || src == null) return;
        PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
        if (pm == null) return;
        String job = src.name;
        if (d.pdf != null) {
            final int pages = d.pdf.count;
            pm.print(job, new PrintDocumentAdapter() {
                @Override public void onLayout(PrintAttributes o, PrintAttributes n, CancellationSignal c, LayoutResultCallback cb, Bundle extras) {
                    cb.onLayoutFinished(new PrintDocumentInfo.Builder(job).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), true);
                }
                @Override public void onWrite(PageRange[] ranges, ParcelFileDescriptor dest, CancellationSignal c, WriteResultCallback cb) {
                    new Thread(() -> {
                        try (InputStream in = src.open(); OutputStream out = new FileOutputStream(dest.getFileDescriptor())) {
                            byte[] buf = new byte[65536];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                            ui.post(() -> cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES}));
                        } catch (Exception e) {
                            ui.post(() -> cb.onWriteFailed(e.getMessage()));
                        }
                    }).start();
                }
            }, null);
        } else {
            pm.print(job, web.createPrintDocumentAdapter(job), null);
        }
    }

    /** The menu for one file inside an archive (the ⋮ in design A3). */
    private void fileMenu(String key) {
        Doc d = doc;
        Source inner = d == null ? null : Source.inner(this, d.res, key);
        if (inner == null) return;
        String name = key.substring(key.lastIndexOf('/') + 1);
        List<Sheets.Action> acts = new ArrayList<>();
        acts.add(new Sheets.Action("Open", R.drawable.ic_s_open, () -> openInner(key)));
        acts.add(new Sheets.Action("Share", R.drawable.ic_s_share, () -> {
            Source keep = current;
            current = inner;
            share();
            current = keep;
        }));
        acts.add(new Sheets.Action("Open with another app", R.drawable.ic_s_openwith, () -> {
            Source keep = current;
            current = inner;
            openWithOther();
            current = keep;
        }));
        acts.add(new Sheets.Action("Save a copy to your phone", R.drawable.ic_s_save, () -> {
            if (inner.data != null) { saveCopy(name, inner.data); return; }
            worker.execute(() -> {   // read from the container off the main thread
                try {
                    byte[] b = inner.readAll();
                    ui.post(() -> saveCopy(name, b));
                } catch (Exception e) {
                    ui.post(() -> Toast.makeText(this, "Couldn't read this file", Toast.LENGTH_LONG).show());
                }
            });
        }));
        Sheets.menu(this, Kinds.ofExt(Html.ext(name)), name, Html.size(inner.size), acts);
    }

    // ---------- PDF tools (design A2) ----------

    private LinearLayout buildPdfBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundResource(R.drawable.ink_bar_top);
        bar.setGravity(Gravity.CENTER);
        bar.setVisibility(View.GONE);
        Object[][] tools = {
            {"Pages", R.drawable.ic_pages, (Runnable) this::showPageGrid},
            {"Go to", R.drawable.ic_goto, (Runnable) () -> { Doc d = doc; if (d != null && d.pdf != null) Sheets.goTo(this, currentPage, d.pdf.count, this::goToPage); }},
            {"Find", R.drawable.ic_search, (Runnable) this::showFind},
            {"Fit width", R.drawable.ic_fit, (Runnable) () -> { int guard = 0; while (web.zoomOut() && guard++ < 30) { /* back to whole page width */ } }},
            {"Details", R.drawable.ic_info, (Runnable) this::showDetails},
        };
        for (Object[] t : tools) {
            LinearLayout b = new LinearLayout(this);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER);
            b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x40E9C46A), null, null));
            b.setContentDescription((String) t[0]);
            ImageView ic = new ImageView(this);
            ic.setImageResource((Integer) t[1]);
            b.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView label = new TextView(this);
            label.setText((String) t[0]);
            label.setTextSize(11.5f);
            label.setGravity(Gravity.CENTER);
            label.setTextColor(0xFFF3E6C8);
            label.setPadding(0, dp(3), 0, 0);
            b.addView(label);
            final Runnable run = (Runnable) t[2];
            b.setOnClickListener(v -> run.run());
            bar.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    private void onPage(int n) {
        Doc d = doc;
        if (d == null || d.pdf == null || gridShowing || resultsShowing) return;
        currentPage = n;
        updatePill();
        if (entry != null && pendingPage < 0) recents.setPage(entry.uri, n, d.pdf.count);
    }

    private void updatePill() {
        Doc d = doc;
        if (d == null || d.pdf == null) { pagePill.setVisibility(View.GONE); return; }
        pagePill.setText((currentPage + 1) + " / " + d.pdf.count);
        pagePill.setContentDescription("Page " + (currentPage + 1) + " of " + d.pdf.count);
        pagePill.setVisibility(gridShowing || resultsShowing ? View.GONE : View.VISIBLE);
    }

    private void goToPage(int n) {
        if (gridShowing || resultsShowing) { backToPages(n); return; }
        web.evaluateJavascript("go(" + n + ")", null);
    }

    private void showPageGrid() {
        Doc d = doc;
        if (d == null || d.pdf == null) return;
        gridShowing = true;
        hideFind();
        pagePill.setVisibility(View.GONE);
        web.getSettings().setJavaScriptEnabled(false);
        show(DocLoader.pageGrid(d.pdf, currentPage));
        setTitle(d.title, "Tap a page to go there");
    }

    private void backToPages(int page) {
        Doc d = doc;
        if (d == null) return;
        gridShowing = resultsShowing = false;
        pendingPage = page;
        web.getSettings().setJavaScriptEnabled(d.scripts);
        show(d.html);
        setTitle(d.title, d.subtitle);
        updatePill();
    }

    // ---------- Find (design B3) ----------

    private LinearLayout buildFindBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundResource(R.drawable.ink_bar);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), 0, dp(4), dp(2));
        bar.setVisibility(View.GONE);
        bar.addView(iconButton(R.drawable.ic_close, "Close find", v -> hideFind()));
        findInput = new EditText(this);
        findInput.setSingleLine(true);
        findInput.setHint("Find in this file");
        findInput.setHintTextColor(0xFFA8946E);
        findInput.setTextColor(0xFFF3E6C8);
        findInput.setTextSize(16);
        findInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        GradientDrawable field = new GradientDrawable();
        field.setColor(0xB3140E08);
        field.setCornerRadius(dp(22));
        field.setStroke(dp(1), 0xFFB8862F);
        findInput.setBackground(field);
        findInput.setPadding(dp(16), 0, dp(16), 0);
        bar.addView(findInput, new LinearLayout.LayoutParams(0, dp(44), 1f));
        findCount = new TextView(this);
        findCount.setTextColor(0xFFC9B48C);
        findCount.setTextSize(12.5f);
        findCount.setPadding(dp(8), 0, dp(2), 0);
        bar.addView(findCount);
        bar.addView(iconButton(R.drawable.ic_up, "Previous match", v -> web.findNext(false)));
        bar.addView(iconButton(R.drawable.ic_down, "Next match", v -> web.findNext(true)));
        findInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                Doc d = doc;
                if (d != null && d.pdf == null) {
                    if (s.length() == 0) { web.clearMatches(); findCount.setText(""); }
                    else web.findAllAsync(s.toString());
                }
            }
        });
        findInput.setOnEditorActionListener((v, id, e) -> {
            Doc d = doc;
            if (d != null && d.pdf != null) searchPdf(findInput.getText().toString().trim());
            else web.findNext(true);
            return true;
        });
        return bar;
    }

    private void showFind() {
        Doc d = doc;
        if (d == null) return;
        if (d.pdf != null && Build.VERSION.SDK_INT < 35) {
            Sheets.info(this, "Find isn't available for PDFs here",
                    "Searching inside PDFs needs Android 15 or newer, which can read the text in a PDF. Find works in Word, text, e-books, email and other documents on every phone.",
                    null, null);
            return;
        }
        ActionBar bar = getActionBar();
        if (bar != null) bar.hide();
        findBar.setVisibility(View.VISIBLE);
        findInput.setText("");
        findCount.setText("");
        boolean pdf = d.pdf != null;
        findBar.getChildAt(3).setVisibility(pdf ? View.GONE : View.VISIBLE);
        findBar.getChildAt(4).setVisibility(pdf ? View.GONE : View.VISIBLE);
        findInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT);
    }

    private void hideFind() {
        if (findBar == null || findBar.getVisibility() != View.VISIBLE) return;
        findBar.setVisibility(View.GONE);
        web.clearMatches();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(findInput.getWindowToken(), 0);
        ActionBar bar = getActionBar();
        if (bar != null && !chromeHidden) bar.show();
        if (resultsShowing) backToPages(currentPage);
    }

    private void searchPdf(String q) {
        Doc d = doc;
        if (d == null || d.pdf == null || q.isEmpty()) return;
        findCount.setText("Searching\u2026");
        final PdfPages pages = d.pdf;
        worker.execute(() -> {
            List<PdfPages.Hit> hits = pages.search(q);
            ui.post(() -> {
                if (doc != d) return;
                if (hits == null) { findCount.setText("Needs Android 15"); return; }
                int total = 0;
                for (PdfPages.Hit h : hits) total += h.count;
                findCount.setText(total == 0 ? "No matches" : total + (total == 1 ? " match" : " matches"));
                StringBuilder sb = new StringBuilder("<p class=\"muted\"><b>").append(total).append(total == 1 ? " match" : " matches")
                    .append("</b> on ").append(hits.size()).append(hits.size() == 1 ? " page" : " pages").append(" for \u201c").append(Html.esc(q)).append("\u201d</p>");
                for (PdfPages.Hit h : hits) {
                    String s = h.snippet;
                    int a = Math.max(0, Math.min(h.at, s.length())), b = Math.min(s.length(), a + h.len);
                    sb.append("<a class=\"card hit\" href=\"/goto/").append(h.page).append("\"><b class=\"pgno\">PAGE ").append(h.page + 1)
                      .append(" \u00b7 ").append(h.count).append(h.count == 1 ? " match" : " matches").append("</b><br>")
                      .append(Html.esc(s.substring(0, a))).append("<mark>").append(Html.esc(s.substring(a, b))).append("</mark>")
                      .append(Html.esc(s.substring(b))).append("</a>");
                }
                if (hits.isEmpty()) sb.append("<div class=\"card\">No pages contain \u201c").append(Html.esc(q)).append("\u201d.</div>");
                resultsShowing = true;
                pagePill.setVisibility(View.GONE);
                web.getSettings().setJavaScriptEnabled(false);
                show(Html.page(sb.toString(), ""));
            });
        });
    }

    // ---------- Immersive pictures (design B2) ----------

    private LinearLayout buildImagePill() {
        LinearLayout p = new LinearLayout(this);
        p.setGravity(Gravity.CENTER);
        p.setPadding(dp(6), dp(4), dp(6), dp(4));
        p.setBackground(pill(0xC71E140A));
        p.setElevation(dp(6));
        p.setVisibility(View.GONE);
        pillPrev = iconButton(R.drawable.ic_prev, "Previous picture", v -> stepSibling(-1));
        p.addView(pillPrev);
        p.addView(iconButton(R.drawable.ic_info, "Details", v -> showDetails()));
        p.addView(iconButton(R.drawable.ic_share, "Share", v -> share()));
        pillNext = iconButton(R.drawable.ic_next, "Next picture", v -> stepSibling(1));
        p.addView(pillNext);
        return p;
    }

    @SuppressWarnings("deprecation")
    private void setChromeHidden(boolean hide) {
        if (chromeHidden == hide) return;
        chromeHidden = hide;
        ActionBar bar = getActionBar();
        if (bar != null) { if (hide) bar.hide(); else bar.show(); }
        Doc d = doc;
        imagePill.setVisibility(!hide && d != null && d.image && !homeShowing ? View.VISIBLE : View.GONE);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                if (hide) {
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    c.hide(WindowInsets.Type.systemBars());
                } else c.show(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(hide
                    ? View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    : 0);
        }
    }

    // ---------- Loading (design C1) ----------

    private View buildLoading() {
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundResource(R.drawable.parchment_bg);
        box.setVisibility(View.GONE);
        box.setClickable(true);   // block taps on what's underneath
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(32), 0, dp(32), 0);
        FrameLayout eye = new FrameLayout(this);
        ImageView halo = new ImageView(this);
        halo.setImageResource(R.drawable.halo);
        eye.addView(halo, new FrameLayout.LayoutParams(dp(200), dp(200)));
        ImageView emblem = new ImageView(this);
        emblem.setImageResource(R.drawable.emblem);
        FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(dp(168), dp(168), Gravity.CENTER);
        eye.addView(emblem, elp);
        col.addView(eye, new LinearLayout.LayoutParams(dp(200), dp(200)));
        haloSpin = ObjectAnimator.ofFloat(halo, View.ROTATION, 0f, 360f);
        haloSpin.setDuration(6000);
        haloSpin.setRepeatCount(ValueAnimator.INFINITE);
        haloSpin.setInterpolator(new android.view.animation.LinearInterpolator());

        loadingTitle = new TextView(this);
        loadingTitle.setTextSize(22);
        loadingTitle.setTypeface(Typeface.create("serif", Typeface.BOLD));
        loadingTitle.setTextColor(0xFF2B1B0E);
        loadingTitle.setGravity(Gravity.CENTER);
        loadingTitle.setPadding(0, dp(20), 0, dp(6));
        col.addView(loadingTitle);
        loadingBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loadingBar.setMax(1000);
        loadingBar.setProgressTintList(ColorStateList.valueOf(0xFFB8862F));
        loadingBar.setIndeterminateTintList(ColorStateList.valueOf(0xFFB8862F));
        loadingBar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFFD9C59C));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        blp.topMargin = dp(22);
        col.addView(loadingBar, blp);
        loadingStatus = new TextView(this);
        loadingStatus.setTextSize(13);
        loadingStatus.setTextColor(0xFF5A4022);
        loadingStatus.setGravity(Gravity.CENTER);
        loadingStatus.setPadding(0, dp(8), 0, dp(18));
        col.addView(loadingStatus);
        TextView cancel = new TextView(this);
        cancel.setText("Cancel");
        cancel.setTextSize(15);
        cancel.setTextColor(0xFF3B2A1A);
        cancel.setGravity(Gravity.CENTER);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0xB3FFFAEE);
        cb.setCornerRadius(dp(23));
        cb.setStroke(dp(1.5f), 0xFF5A3D1A);
        cancel.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x40B8862F), cb, null));
        cancel.setOnClickListener(v -> cancelLoading());
        col.addView(cancel, new LinearLayout.LayoutParams(dp(140), dp(46)));
        box.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return box;
    }

    /** The file being read; filled in by the worker once a file from another app has been looked up. */
    private Source[] loadingHolder = new Source[1];

    private String pendingLoadName;

    private void showLoading(String name) {
        pendingLoadName = name;
        if (opening.running()) return;      // under Mr. Eye; shown at the reveal if the file still isn't ready
        loadingTitle.setText(name != null ? "Opening " + name + "\u2026" : "Opening your file\u2026");
        loadingBar.setIndeterminate(true);
        loadingStatus.setText("");
        loading.setVisibility(View.VISIBLE);
        if (ValueAnimator.areAnimatorsEnabled()) haloSpin.start();
        pollLoading();
    }

    private void pollLoading() {
        if (loading.getVisibility() != View.VISIBLE) return;
        Source s = loadingHolder[0];
        if (s != null) {
            if (loadingTitle.getText().toString().startsWith("Opening your")) loadingTitle.setText("Opening " + s.name + "\u2026");
            long done = s.readSoFar;
            if (s.size > 0 && done > 0) {
                loadingBar.setIndeterminate(false);
                loadingBar.setProgress((int) Math.min(1000, done * 1000 / s.size));
                loadingStatus.setText("Read " + Html.size(done) + " of " + Html.size(s.size));
            } else if (done > 0) {
                loadingStatus.setText("Read " + Html.size(done));
            }
        }
        ui.postDelayed(this::pollLoading, 150);
    }

    private void hideLoading() {
        loading.setVisibility(View.GONE);
        haloSpin.cancel();
    }

    private void cancelLoading() {
        Source s = loadingHolder[0];
        if (s != null) s.cancelled = true;
        loadToken++;
        loadingNow = false;
        hideLoading();
        if (!history.isEmpty()) {
            Item it = history.pop();
            load(it.src, null, it.dir);
        } else if (openedFromOtherApp && current == null) {
            finish();
        } else {
            showHome();
        }
    }

    // ---------- Lifecycle ----------

    private void clearOldCache() {
        File[] files = getCacheDir().listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if (n.startsWith("pdf-") || n.startsWith("tmp-") || n.startsWith("media-") || n.startsWith("db-") || n.startsWith("apk-"))
                //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        Doc d = doc;
        if (d != null && d.media != null && entry != null) {
            int dur = player.duration();
            if (dur > 0) recents.setPosition(entry.uri, player.position(), dur);
        }
        player.pause();
    }

    @Override
    protected void onDestroy() {
        player.stop();
        worker.shutdownNow();
        Doc d = doc;
        doc = null;
        if (d != null) d.close();
        if (activePacked != null) activePacked.close();
        web.destroy();
        super.onDestroy();
    }

    // ---------- The local address the pages load from ----------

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
                if ((path.startsWith("/pdf/") || path.startsWith("/thumb/")) && d.pdf != null) {
                    boolean thumb = path.startsWith("/thumb/");
                    int from = thumb ? 7 : 5;
                    int dot = path.indexOf('.', from);
                    int page = Integer.parseInt(path.substring(from, dot < 0 ? path.length() : dot));
                    return ok("image/png", d.pdf.renderPng(page, thumb ? 360 : d.renderWidth));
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
        public void onPageFinished(WebView view, String url) {
            if (pendingPage >= 0 && url != null && url.endsWith("/page/" + pendingPageFor + ".html")) {
                int p = pendingPage;
                pendingPage = -1;
                view.evaluateJavascript("go(" + p + ")", null);
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if ("mreye".equals(u.getScheme())) {
                pick(null);
                return true;
            }
            if (HOST.equals(u.getHost())) {
                String path = u.getPath();
                if (path == null) return false;
                if (path.startsWith("/open/")) { openInner(path.substring(6)); return true; }   // a file inside a ZIP or email
                if (path.startsWith("/dir/")) { showFolder(path.substring(5)); return true; }    // a folder inside an archive
                if (path.startsWith("/act/")) { fileMenu(path.substring(5)); return true; }      // a file's ⋮ menu
                if (path.startsWith("/goto/")) {                                                 // page grid / find results
                    try { backToPages(Integer.parseInt(path.substring(6))); } catch (NumberFormatException ignored) { }
                    hideFind();
                    return true;
                }
                if (path.equals("/do/openwith")) { openWithOther(); return true; }
                if (path.equals("/do/password")) { askPassword(false); return true; }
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
