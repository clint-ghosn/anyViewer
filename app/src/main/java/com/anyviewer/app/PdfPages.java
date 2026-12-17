package com.anyviewer.app;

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

    PdfPages(ParcelFileDescriptor fd, File tempFile) throws IOException {
        this.fd = fd;
        this.tempFile = tempFile;
        this.renderer = new PdfRenderer(fd);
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
