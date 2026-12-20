package io.github.clintghosn.viewany;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;

/** Wraps Android's built-in PdfRenderer and draws one page at a time, on demand. */
final class PdfPages implements Closeable {
    private final ParcelFileDescriptor fd;
    private final PdfRenderer renderer;
    private final File tempFile;
    final int count;
    final int[] width, height;
    private boolean closed;

    /** Android 15 and later can open password-protected PDFs. */
    static boolean passwordsSupported() { return android.os.Build.VERSION.SDK_INT >= 35; }

    PdfPages(ParcelFileDescriptor fd, File tempFile, String password) throws IOException {
        this.fd = fd;
        this.tempFile = tempFile;
        this.renderer = password != null && passwordsSupported() ? withPassword(fd, password) : new PdfRenderer(fd);
        count = renderer.getPageCount();
        width = new int[count];
        height = new int[count];
        for (int i = 0; i < count; i++) {
            PdfRenderer.Page p = renderer.openPage(i);
            width[i] = p.getWidth();
            height[i] = p.getHeight();
            p.close();
        }
    }

    private static PdfRenderer withPassword(ParcelFileDescriptor fd, String password) throws IOException {
        try {
            Class<?> params = Class.forName("android.graphics.pdf.LoadParams");
            Class<?> builder = Class.forName("android.graphics.pdf.LoadParams$Builder");
            Object b = builder.getConstructor().newInstance();
            builder.getMethod("setPassword", String.class).invoke(b, password);
            Object p = builder.getMethod("build").invoke(b);
            return PdfRenderer.class.getConstructor(ParcelFileDescriptor.class, params).newInstance(fd, p);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof SecurityException) throw (SecurityException) c;
            if (c instanceof IOException) throw (IOException) c;
            throw new IOException(String.valueOf(c));
        } catch (ReflectiveOperationException e) {
            return new PdfRenderer(fd);
        }
    }

    /** A small picture of one page, for the recent list. */
    synchronized Bitmap thumbnail(int index, int width) {
        if (closed || index >= count) return null;
        PdfRenderer.Page page = renderer.openPage(index);
        try {
            int h = Math.max(1, Math.round((float) page.getHeight() * width / Math.max(1, page.getWidth())));
            Bitmap bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.WHITE);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bmp;
        } finally {
            page.close();
        }
    }

    static final class Hit {
        final int page, count; final String snippet; final int at, len;
        Hit(int page, int count, String snippet, int at, int len) { this.page = page; this.count = count; this.snippet = snippet; this.at = at; this.len = len; }
    }

    /**
     * Searches the text of every page. Uses Android 15's PDF text APIs through reflection, so the app still
     * runs on older phones; returns null where those APIs don't exist.
     */
    synchronized java.util.List<Hit> search(String query) {
        java.util.List<Hit> hits = new java.util.ArrayList<>();
        if (closed) return hits;
        try {
            for (int i = 0; i < count; i++) {
                PdfRenderer.Page page = renderer.openPage(i);
                try {
                    java.util.List<?> matches = (java.util.List<?>) page.getClass().getMethod("searchText", String.class).invoke(page, query);
                    if (matches == null || matches.isEmpty()) continue;
                    StringBuilder text = new StringBuilder();
                    java.util.List<?> contents = (java.util.List<?>) page.getClass().getMethod("getTextContents").invoke(page);
                    if (contents != null) for (Object c : contents) text.append(c.getClass().getMethod("getText").invoke(c)).append(' ');
                    int start = (Integer) matches.get(0).getClass().getMethod("getTextStartIndex").invoke(matches.get(0));
                    String t = text.toString().replaceAll("\\s+", " ");
                    int from = Math.max(0, Math.min(start, t.length()) - 50), to = Math.min(t.length(), start + query.length() + 60);
                    String snippet = (from > 0 ? "\u2026" : "") + t.substring(from, to) + (to < t.length() ? "\u2026" : "");
                    int at = (from > 0 ? 1 : 0) + Math.min(start, t.length()) - from;
                    hits.add(new Hit(i, matches.size(), snippet, at, query.length()));
                } finally {
                    page.close();
                }
            }
            return hits;
        } catch (NoSuchMethodException e) {
            return null;          // Android 14 or older
        } catch (Exception e) {
            return hits;
        }
    }

    /** PdfRenderer allows only one open page at a time, hence synchronized. */
    synchronized byte[] renderPng(int index, int targetWidth) {
        if (closed) throw new IllegalStateException("closed");
        PdfRenderer.Page page = renderer.openPage(index);
        try {
            int w = targetWidth;
            int h = Math.max(1, Math.round((float) page.getHeight() * w / Math.max(1, page.getWidth())));
            // Keep very tall pages within memory limits.
            if ((long) w * h > 12_000_000L) {
                float k = (float) Math.sqrt(12_000_000.0 / ((double) w * h));
                w = Math.max(1, (int) (w * k));
                h = Math.max(1, (int) (h * k));
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.WHITE);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            ByteArrayOutputStream out = new ByteArrayOutputStream(w * h / 4);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            bmp.recycle();
            return out.toByteArray();
        } finally {
            page.close();
        }
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        try { renderer.close(); } catch (Exception ignored) { }
        try { fd.close(); } catch (Exception ignored) { }
        if (tempFile != null) //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
    }
}
