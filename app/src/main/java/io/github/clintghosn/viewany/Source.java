package io.github.clintghosn.viewany;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * A file to show: either something another app handed us (a content:// link) or a file that sits
 * inside another file (a ZIP entry, an email attachment), held in memory.
 */
final class Source {
    static final long MAX_BYTES = 250L * 1024 * 1024;

    final Context ctx;
    final String name;
    final String mime;   // may be null
    final long size;     // -1 if unknown
    final Uri uri;       // set for files from other apps
    final byte[] data;   // set for files inside other files
    final Packed packed; // set for files inside a large container, read when needed
    final String key;
    /** Bytes read so far, for the loading screen's progress bar. */
    volatile long readSoFar;
    volatile boolean cancelled;
    /** A PDF password typed by the user for this opening only; never stored. */
    volatile String password;

    private Source(Context ctx, String name, String mime, long size, Uri uri, byte[] data) {
        this(ctx, name, mime, size, uri, data, null, null);
    }

    private Source(Context ctx, String name, String mime, long size, Uri uri, byte[] data, Packed packed, String key) {
        this.packed = packed;
        this.key = key;
        this.ctx = ctx.getApplicationContext();
        this.name = name;
        this.mime = mime;
        this.size = size;
        this.uri = uri;
        this.data = data;
    }

    static Source fromUri(Context ctx, Uri uri) {
        ContentResolver cr = ctx.getContentResolver();
        String name = null;
        long size = -1;
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                if (!c.isNull(0)) name = c.getString(0);
                if (!c.isNull(1)) size = c.getLong(1);
            }
        } catch (Exception ignored) { }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) name = "Document";
        String mime = null;
        try { mime = cr.getType(uri); } catch (Exception ignored) { }
        if (mime != null) mime = mime.toLowerCase(Locale.ROOT);
        return new Source(ctx, name, mime, size, uri, null);
    }

    static Source fromBytes(Context ctx, String name, byte[] data) {
        String n = name;
        int slash = n.lastIndexOf('/');
        if (slash >= 0 && slash < n.length() - 1) n = n.substring(slash + 1);
        return new Source(ctx, n, null, data.length, null, data);
    }

    static Source fromPacked(Context ctx, Packed p, String key) {
        String n = key.substring(key.lastIndexOf('/') + 1);
        return new Source(ctx, n, null, p.sizeOf(key), null, null, p, key);
    }

    /** Files inside other files: from memory, or from a large container. */
    static Source inner(Context ctx, java.util.Map<String, byte[]> files, String key) {
        if (files instanceof Packed) return ((Packed) files).containsKey(key) ? fromPacked(ctx, (Packed) files, key) : null;
        byte[] b = files.get(key);
        return b == null ? null : fromBytes(ctx, key, b);
    }

    String ext() { return Html.ext(name); }

    InputStream open() throws IOException {
        if (data != null) return new ByteArrayInputStream(data);
        if (packed != null) return packed.open(key);
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) throw new FileNotFoundException("Couldn't read this file.");
        return in;
    }

    byte[] head(int n) throws IOException {
        if (data != null) {
            byte[] out = new byte[Math.min(n, data.length)];
            System.arraycopy(data, 0, out, 0, out.length);
            return out;
        }
        try (InputStream in = open()) {
            byte[] buf = new byte[n];
            int got = 0, r;
            while (got < n && (r = in.read(buf, got, n - got)) > 0) got += r;
            byte[] out = new byte[got];
            System.arraycopy(buf, 0, out, 0, got);
            return out;
        }
    }

    /** {@code len} bytes starting at {@code offset} (fewer at the end of the file). */
    byte[] range(long offset, int len) throws IOException {
        if (offset < 0 || len <= 0) return new byte[0];
        if (data != null) {
            if (offset >= data.length) return new byte[0];
            byte[] out = new byte[(int) Math.min(len, data.length - offset)];
            System.arraycopy(data, (int) offset, out, 0, out.length);
            return out;
        }
        try (InputStream in = open()) {
            long skipped = 0;
            while (skipped < offset) {
                long k = in.skip(offset - skipped);
                if (k <= 0) { if (in.read() < 0) return new byte[0]; k = 1; }
                skipped += k;
            }
            byte[] buf = new byte[len];
            int got = 0, n;
            while (got < len && (n = in.read(buf, got, len - got)) > 0) got += n;
            if (got == len) return buf;
            byte[] out = new byte[got];
            System.arraycopy(buf, 0, out, 0, got);
            return out;
        }
    }

    byte[] readAll() throws IOException {
        if (data != null) return data;
        try (InputStream in = open()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(size > 0 && size < MAX_BYTES ? (int) size : 65536);
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                readSoFar = total;
                if (cancelled) throw new IOException("Cancelled.");
                if (total > MAX_BYTES) throw new IOException("This file is too large to preview (limit 250 MB).");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /** Copies the file into the app's private cache, for APIs that need a real file. */
    File toTempFile(String prefix) throws IOException {
        File tmp = new File(ctx.getCacheDir(), prefix + System.nanoTime() + (ext().isEmpty() ? "" : "." + ext()));
        try (InputStream in = open(); OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
                readSoFar = total;
                if (cancelled) throw new IOException("Cancelled.");
            }
        }
        return tmp;
    }

    /** A random-access file descriptor (copies to a temp file when needed). tempOut[0] gets that file. */
    ParcelFileDescriptor openFd(File[] tempOut) throws IOException {
        if (uri != null) {
            try {
                ParcelFileDescriptor fd = ctx.getContentResolver().openFileDescriptor(uri, "r");
                if (fd != null && seekable(fd)) return fd;
                if (fd != null) fd.close();
            } catch (SecurityException | IOException ignored) { }
        }
        File tmp = toTempFile("tmp-");
        tempOut[0] = tmp;
        return ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private static boolean seekable(ParcelFileDescriptor fd) {
        try {
            android.system.Os.lseek(fd.getFileDescriptor(), 0, android.system.OsConstants.SEEK_SET);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
