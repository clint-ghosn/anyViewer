package com.anyviewer.app;

import android.app.ActionBar;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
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

    static final String HOST = "anyviewer.local";
    static final String BASE = "https://" + HOST + "/";
    private static final int REQ_OPEN = 1;
    private static final int MENU_OPEN = 1;

    private WebView web;
    private ProgressBar progress;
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
        progress = new ProgressBar(this);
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
        web.setWebViewClient(new LocalClient());

        Uri uri = uriFrom(getIntent());
        if (uri != null) open(uri); else showHome();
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
        setTitle(getString(R.string.app_name), null);
        show(Html.home());
    }

    private void open(final Uri uri) {
        final int token = ++loadToken;
        progress.setVisibility(ProgressBar.VISIBLE);
        worker.execute(() -> {
            Doc d;
            try {
                d = DocLoader.load(this, uri, renderWidth);
            } catch (Throwable t) {
                d = Doc.message("Couldn't open file", Html.esc(friendly(t)));
            }
            final Doc ready = d;
            runOnUiThread(() -> {
                if (token != loadToken || isDestroyed()) {
                    ready.close();
                    return;
                }
                Doc old = doc;
                doc = ready;
                if (old != null) old.close();
                progress.setVisibility(ProgressBar.GONE);
                setTitle(ready.title, ready.subtitle);
                show(ready.html);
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
    protected void onDestroy() {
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
            } catch (Throwable ignored) {
                // Document was closed or a page failed to render: show a broken image.
            }
            return empty(404);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if ("anyviewer".equals(u.getScheme())) {
                pickFile();
                return true;
            }
            if (HOST.equals(u.getHost())) return false; // in-page jumps such as sheet tabs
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
