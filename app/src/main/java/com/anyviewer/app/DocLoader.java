package com.anyviewer.app;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Works out what a file is and turns it into a Doc. Runs on a background thread. */
final class DocLoader {
    private DocLoader() { }

    private static final long MAX_BYTES = 150L * 1024 * 1024;
    private static final int MAX_TEXT_CHARS = 3_000_000;

    static Doc load(Context ctx, Uri uri, int renderWidth) throws Exception {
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
        String ext = Html.ext(name);
        byte[] head = readHead(cr, uri);

        Doc d = new Doc();
        d.title = name;
        d.renderWidth = renderWidth;

        if (startsWith(head, "%PDF") || ext.equals("pdf") || "application/pdf".equals(mime)) {
            openPdf(ctx, cr, uri, d);
            return d;
        }
        if (head.length >= 4 && head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4) {
            Map<String, byte[]> zip = unzip(readAll(cr, uri));
            d.res = zip;
            String body = Office.render(zip, d);
            if (body == null) body = zipListing(zip);
            d.html = Html.page(body, "");
            return d;
        }
        if (head.length >= 4 && (head[0] & 0xff) == 0xD0 && (head[1] & 0xff) == 0xCF
                && (head[2] & 0xff) == 0x11 && (head[3] & 0xff) == 0xE0) {
            return Doc.message("Older Office format",
                "This is an old binary Office file (.doc, .xls or .ppt). anyViewer can't read that format yet. "
                + "If you can, save it as .docx, .xlsx or .pptx.");
        }
        String imgMime = imageMime(head, ext, mime);
        if (imgMime != null) {
            openImage(cr, uri, d, imgMime);
            return d;
        }
        String media = mediaKind(head, ext, mime);
        if (media != null) {
            d.media = uri;
            d.audio = media.equals("audio");
            d.subtitle = d.audio ? "Audio" : "Video";
            return d;
        }
        if (ext.equals("csv") || ext.equals("tsv") || "text/csv".equals(mime)
                || "text/tab-separated-values".equals(mime) || "text/comma-separated-values".equals(mime)) {
            String text = decode(readAll(cr, uri));
            char delim = ext.equals("tsv") ? '\t' : guessDelimiter(text);
            Grid g = csv(text, delim);
            StringBuilder sb = new StringBuilder();
            g.toHtml(sb, true);
            d.html = Html.page(sb.toString(), "");
            return d;
        }
        if (ext.equals("html") || ext.equals("htm") || ext.equals("xhtml") || "text/html".equals(mime)) {
            // Shown as a page; scripts are off and nothing can load from the internet.
            String html = decode(readAll(cr, uri));
            if (!html.toLowerCase(Locale.ROOT).contains("name=\"viewport\"")) {
                html = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" + html;
            }
            d.html = html;
            d.scripts = true;
            return d;
        }
        if (looksLikeText(head)) {
            String text = decode(readAll(cr, uri));
            if (ext.equals("json") || "application/json".equals(mime)) text = prettyJson(text);
            String note = "";
            if (text.length() > MAX_TEXT_CHARS) {
                text = text.substring(0, MAX_TEXT_CHARS);
                note = "<p class=\"muted\">File is very long; showing the beginning only.</p>";
            }
            d.html = Html.page("<div class=\"card\"><pre>" + Html.esc(text) + "</pre></div>" + note, "");
            return d;
        }
        return Doc.message(name, "anyViewer can't show this kind of file yet.<br><span class=\"muted\">"
            + Html.esc(mime != null ? mime : (ext.isEmpty() ? "unknown type" : "." + ext))
            + " &middot; " + Html.size(size) + "</span>");
    }

    // ---------- PDF ----------

    private static void openPdf(Context ctx, ContentResolver cr, Uri uri, Doc d) throws Exception {
        ParcelFileDescriptor fd = null;
        try {
            fd = cr.openFileDescriptor(uri, "r");
            if (fd == null) throw new IOException("no descriptor");
            d.pdf = new PdfPages(fd, null);
        } catch (SecurityException e) {
            closeQuietly(fd);
            throw new IOException("This PDF is password-protected. anyViewer can't open protected PDFs yet.");
        } catch (Exception e) {
            // Some apps hand over a stream that can't be read randomly: copy it to a private temp file.
            closeQuietly(fd);
            File tmp = new File(ctx.getCacheDir(), "pdf-" + System.nanoTime() + ".pdf");
            try (InputStream in = open(cr, uri); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            ParcelFileDescriptor tfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY);
            try {
                d.pdf = new PdfPages(tfd, tmp);
            } catch (SecurityException se) {
                closeQuietly(tfd);
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                throw new IOException("This PDF is password-protected. anyViewer can't open protected PDFs yet.");
            } catch (Exception other) {
                closeQuietly(tfd);
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                throw new IOException("This PDF looks damaged or isn't a real PDF.");
            }
        }
        PdfPages p = d.pdf;
        d.subtitle = p.count + (p.count == 1 ? " page" : " pages");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.count; i++) {
            sb.append("<img loading=\"lazy\" src=\"/pdf/").append(i).append(".png\" width=\"").append(p.width[i])
              .append("\" height=\"").append(p.height[i]).append("\" alt=\"Page ").append(i + 1).append("\">")
              .append("<div class=\"pn\">").append(i + 1).append(" / ").append(p.count).append("</div>");
        }
        d.html = Html.page(sb.toString(), "pdf");
    }

    private static void closeQuietly(ParcelFileDescriptor fd) {
        if (fd != null) try { fd.close(); } catch (Exception ignored) { }
    }

    // ---------- Images ----------

    private static String imageMime(byte[] h, String ext, String mime) {
        if (h.length >= 8 && (h[0] & 0xff) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') return "image/png";
        if (h.length >= 3 && (h[0] & 0xff) == 0xFF && (h[1] & 0xff) == 0xD8 && (h[2] & 0xff) == 0xFF) return "image/jpeg";
        if (startsWith(h, "GIF8")) return "image/gif";
        if (h.length >= 12 && startsWith(h, "RIFF") && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "image/webp";
        if (h.length >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            String brand = new String(h, 8, 4, StandardCharsets.US_ASCII);
            if (brand.startsWith("avi")) return "image/avif";
            if (brand.startsWith("hei") || brand.startsWith("hev") || brand.equals("mif1") || brand.equals("msf1")) return "image/heic";
        }
        if (startsWith(h, "BM") && (ext.equals("bmp") || ext.equals("dib"))) return "image/bmp";
        switch (ext) {
            case "png": return "image/png";
            case "jpg": case "jpeg": case "jpe": case "jfif": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "bmp": case "dib": return "image/bmp";
            case "svg": return "image/svg+xml";
            case "ico": return "image/x-icon";
            case "avif": return "image/avif";
            case "heic": case "heif": return "image/heic";
            case "tif": case "tiff": return "image/tiff";
            case "dng": return "image/x-adobe-dng";
        }
        if (mime != null && mime.startsWith("image/")) return mime;
        return null;
    }

    private static void openImage(ContentResolver cr, Uri uri, Doc d, String mime) throws IOException {
        byte[] data = readAll(cr, uri);
        String key;
        switch (mime) {
            case "image/png": key = "image.png"; break;
            case "image/jpeg": key = "image.jpg"; break;
            case "image/gif": key = "image.gif"; break;
            case "image/webp": key = "image.webp"; break;
            case "image/bmp": key = "image.bmp"; break;
            case "image/svg+xml": key = "image.svg"; break;
            case "image/x-icon": case "image/vnd.microsoft.icon": key = "image.ico"; break;
            case "image/avif": key = "image.avif"; break;
            default: {
                // HEIC, DNG etc.: let Android decode it, then hand the WebView a JPEG.
                data = toJpeg(data);
                if (data == null) throw new IOException("This image format can't be shown on this device.");
                key = "image.jpg";
            }
        }
        d.res = new HashMap<>();
        d.res.put(key, data);
        d.html = Html.page("<img src=\"" + Html.resUrl(key) + "\" alt=\"\">", "img");
    }

    private static byte[] toJpeg(byte[] data) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / sample > 4096) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
        if (bmp == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out);
        bmp.recycle();
        return out.toByteArray();
    }

    // ---------- Audio / video ----------

    private static String mediaKind(byte[] h, String ext, String mime) {
        if (mime != null) {
            if (mime.startsWith("video/")) return "video";
            if (mime.startsWith("audio/") || mime.equals("application/ogg")) return "audio";
        }
        switch (ext) {
            case "mp4": case "m4v": case "mov": case "3gp": case "3g2": case "mkv": case "webm": case "ts":
            case "avi":
                return "video";
            case "mp3": case "m4a": case "aac": case "ogg": case "oga": case "opus": case "flac": case "wav":
            case "amr": case "mid": case "midi": case "xmf": case "mxmf": case "rtttl": case "imy": case "ota":
                return "audio";
        }
        if (h.length >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            String brand = new String(h, 8, 4, StandardCharsets.US_ASCII);
            return brand.startsWith("M4A") || brand.startsWith("M4B") ? "audio" : "video";
        }
        if (h.length >= 4 && (h[0] & 0xff) == 0x1A && (h[1] & 0xff) == 0x45 && (h[2] & 0xff) == 0xDF && (h[3] & 0xff) == 0xA3)
            return "video";                                       // Matroska / WebM
        if (startsWith(h, "ID3") || startsWith(h, "OggS") || startsWith(h, "fLaC") || startsWith(h, "MThd")
                || startsWith(h, "#!AMR")) return "audio";
        if (h.length >= 12 && startsWith(h, "RIFF") && h[8] == 'W' && h[9] == 'A' && h[10] == 'V' && h[11] == 'E')
            return "audio";
        if (h.length >= 2 && (h[0] & 0xff) == 0xFF && (h[1] & 0xE0) == 0xE0) return "audio";  // MP3/AAC frame
        return null;
    }

    // ---------- Text ----------

    static String decode(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xff) == 0xEF && (b[1] & 0xff) == 0xBB && (b[2] & 0xff) == 0xBF)
            return new String(b, 3, b.length - 3, StandardCharsets.UTF_8);
        if (b.length >= 2 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xFE)
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
        if (b.length >= 2 && (b[0] & 0xff) == 0xFE && (b[1] & 0xff) == 0xFF)
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        String s = strict(b, StandardCharsets.UTF_8);
        if (s != null) return s;
        try {
            s = strict(b, Charset.forName("windows-31j")); // Japanese Shift_JIS files
            if (s != null) return s;
        } catch (Exception ignored) { }
        try {
            return new String(b, Charset.forName("windows-1252"));
        } catch (Exception e) {
            return new String(b, StandardCharsets.ISO_8859_1);
        }
    }

    private static String strict(byte[] b, Charset cs) {
        try {
            return cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static boolean looksLikeText(byte[] h) {
        if (h.length >= 2 && (((h[0] & 0xff) == 0xFF && (h[1] & 0xff) == 0xFE) || ((h[0] & 0xff) == 0xFE && (h[1] & 0xff) == 0xFF)))
            return true;
        int odd = 0;
        for (byte x : h) {
            int c = x & 0xff;
            if (c == 0) return false;
            if (c < 0x09 || (c > 0x0D && c < 0x20 && c != 0x1B)) odd++;
        }
        return odd <= h.length / 20;
    }

    private static String prettyJson(String text) {
        try {
            String t = text.trim();
            if (t.startsWith("{")) return new JSONObject(t).toString(2);
            if (t.startsWith("[")) return new JSONArray(t).toString(2);
        } catch (Exception ignored) { }
        return text;
    }

    private static char guessDelimiter(String text) {
        int end = text.indexOf('\n');
        String line = end < 0 ? text : text.substring(0, end);
        char best = ',';
        int bestCount = -1;
        for (char c : new char[]{',', '\t', ';'}) {
            int n = 0;
            for (int i = 0; i < line.length(); i++) if (line.charAt(i) == c) n++;
            if (n > bestCount) { best = c; bestCount = n; }
        }
        return best;
    }

    static Grid csv(String s, char delim) {
        Grid g = new Grid();
        int row = 1, col = 1;
        StringBuilder f = new StringBuilder();
        boolean quoted = false, any = false;
        for (int i = 0; i < s.length() && row <= 5000; i++) {
            char c = s.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; }
                    else quoted = false;
                } else f.append(c);
                continue;
            }
            if (c == '"' && f.length() == 0) { quoted = true; any = true; }
            else if (c == delim) { put(g, row, col++, f); any = true; }
            else if (c == '\n') { put(g, row, col, f); row++; col = 1; any = false; }
            else if (c != '\r') { f.append(c); any = true; }
        }
        if (any || f.length() > 0) put(g, row, col, f);
        return g;
    }

    private static void put(Grid g, int row, int col, StringBuilder f) {
        String v = f.toString();
        f.setLength(0);
        g.put(row, col, v, v.trim().matches("[-+]?[\\d,]*\\.?\\d+([eE][-+]?\\d+)?%?"));
    }

    // ---------- ZIP ----------

    private static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> m = new HashMap<>();
        long total = 0;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int n;
                while ((n = z.read(buf)) > 0) {
                    total += n;
                    if (total > 400L * 1024 * 1024) throw new IOException("This archive is too large to preview.");
                    out.write(buf, 0, n);
                }
                m.put(e.getName(), out.toByteArray());
            }
        }
        return m;
    }

    private static String zipListing(Map<String, byte[]> zip) {
        TreeMap<String, byte[]> sorted = new TreeMap<>(zip);
        StringBuilder sb = new StringBuilder("<div class=\"card\"><b>")
            .append(sorted.size()).append(" files in this archive</b></div><div class=\"scroll\"><table class=\"sheet\">");
        int shown = 0;
        for (Map.Entry<String, byte[]> e : sorted.entrySet()) {
            if (++shown > 5000) break;
            sb.append("<tr><td>").append(Html.esc(e.getKey())).append("</td><td class=\"num\">")
              .append(Html.size(e.getValue().length)).append("</td></tr>");
        }
        return sb.append("</table></div>").toString();
    }

    // ---------- I/O ----------

    private static InputStream open(ContentResolver cr, Uri uri) throws IOException {
        InputStream in = cr.openInputStream(uri);
        if (in == null) throw new FileNotFoundException("Couldn't read this file.");
        return in;
    }

    private static byte[] readHead(ContentResolver cr, Uri uri) throws IOException {
        try (InputStream in = open(cr, uri)) {
            byte[] buf = new byte[8192];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            byte[] out = new byte[n];
            System.arraycopy(buf, 0, out, 0, n);
            return out;
        }
    }

    private static byte[] readAll(ContentResolver cr, Uri uri) throws IOException {
        try (InputStream in = open(cr, uri)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new IOException("This file is too large to preview (limit 150 MB).");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static boolean startsWith(byte[] b, String prefix) {
        if (b.length < prefix.length()) return false;
        for (int i = 0; i < prefix.length(); i++) if (b[i] != prefix.charAt(i)) return false;
        return true;
    }
}
