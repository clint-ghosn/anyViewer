package com.anyviewer.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/** ZIP, TAR and GZIP: lists the files inside; each one can be tapped to open it. */
final class Archives {
    private Archives() { }

    private static final long MAX_TOTAL = 500L * 1024 * 1024;

    static boolean isZip(byte[] h) {
        return h.length >= 4 && h[0] == 'P' && h[1] == 'K' && (h[2] == 3 || h[2] == 5) && (h[3] == 4 || h[3] == 6);
    }

    static boolean isGzip(byte[] h) {
        return h.length >= 2 && (h[0] & 0xff) == 0x1F && (h[1] & 0xff) == 0x8B;
    }

    static boolean isTar(byte[] h) {
        return h.length >= 262 && h[257] == 'u' && h[258] == 's' && h[259] == 't' && h[260] == 'a' && h[261] == 'r';
    }

    /** Reads every file in a ZIP. Names that aren't UTF-8 (older Japanese Windows ZIPs) are read as Shift_JIS. */
    static Map<String, byte[]> unzip(byte[] data) throws IOException {
        try {
            return unzip(data, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException badName) {
            return unzip(data, Charset.forName("windows-31j"));
        }
    }

    private static Map<String, byte[]> unzip(byte[] data, Charset cs) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(data), cs)) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int n;
                while ((n = z.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_TOTAL) throw new IOException("This archive is too large to preview.");
                    out.write(buf, 0, n);
                }
                m.put(e.getName(), out.toByteArray());
            }
        } catch (ZipException e) {
            String msg = String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
            if (msg.contains("encrypt")) throw new IOException("This ZIP is password-protected. anyViewer can't open protected archives.");
            if (m.isEmpty()) throw new IOException("This ZIP file looks damaged.");
        }
        return m;
    }

    static byte[] gunzip(byte[] data) throws IOException {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_TOTAL) throw new IOException("This file is too large to preview.");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    static Map<String, byte[]> untar(byte[] d) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<>();
        int p = 0;
        String longName = null;
        while (p + 512 <= d.length) {
            if (allZero(d, p, 512)) break;
            String name = str(d, p, 100);
            long size = octal(d, p + 124, 12);
            char type = (char) d[p + 156];
            String prefix = isTar(slice(d, p, 512)) ? str(d, p + 345, 155) : "";
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            int dataStart = p + 512;
            if (size < 0 || dataStart + size > d.length) throw new IOException("This TAR file looks damaged.");
            if (type == 'L') {
                longName = str(d, dataStart, (int) size);
            } else if (type == 'x') {
                String pax = new String(d, dataStart, (int) size, StandardCharsets.UTF_8);
                for (String line : pax.split("\n")) {
                    int eq = line.indexOf(" path=");
                    if (eq >= 0) longName = line.substring(eq + 6);
                }
            } else {
                if (longName != null) { name = longName; longName = null; }
                if (type == '0' || type == 0 || type == '7') {
                    byte[] content = new byte[(int) size];
                    System.arraycopy(d, dataStart, content, 0, (int) size);
                    m.put(name, content);
                }
            }
            p = dataStart + (int) ((size + 511) / 512 * 512);
        }
        return m;
    }

    private static byte[] slice(byte[] d, int p, int n) {
        byte[] o = new byte[n];
        System.arraycopy(d, p, o, 0, n);
        return o;
    }

    private static boolean allZero(byte[] d, int p, int n) {
        for (int i = 0; i < n; i++) if (d[p + i] != 0) return false;
        return true;
    }

    private static String str(byte[] d, int p, int n) {
        int e = p;
        while (e < p + n && e < d.length && d[e] != 0) e++;
        return new String(d, p, e - p, StandardCharsets.UTF_8);
    }

    private static long octal(byte[] d, int p, int n) {
        if ((d[p] & 0x80) != 0) {   // GNU base-256 for very large files
            long v = 0;
            for (int i = 1; i < n; i++) v = (v << 8) | (d[p + i] & 0xff);
            return v;
        }
        long v = 0;
        for (int i = 0; i < n; i++) {
            int c = d[p + i];
            if (c == 0 || c == ' ') { if (v > 0) break; else continue; }
            if (c < '0' || c > '7') break;
            v = v * 8 + (c - '0');
        }
        return v;
    }

    private static boolean hidden(String path) {
        return path.startsWith("__MACOSX/") || path.endsWith(".DS_Store") || path.endsWith("/Thumbs.db");
    }

    /** A tappable list of the files; tapping one opens it inside anyViewer. */
    static String listing(Map<String, byte[]> files) {
        List<String> names = new ArrayList<>();
        for (String k : files.keySet()) if (!hidden(k)) names.add(k);
        java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        StringBuilder sb = new StringBuilder("<div class=\"card\"><b>").append(names.size())
            .append(names.size() == 1 ? " file" : " files").append("</b> <span class=\"muted\">\u00b7 tap one to open it</span></div>")
            .append("<div class=\"card list\">");
        int shown = 0;
        for (String path : names) {
            if (++shown > 5000) { sb.append("<p class=\"muted\">\u2026and more</p>"); break; }
            int slash = path.lastIndexOf('/');
            String dir = slash >= 0 ? path.substring(0, slash + 1) : "";
            String file = path.substring(slash + 1);
            sb.append("<a class=\"row\" href=\"").append(Html.openUrl(path)).append("\"><span class=\"name\">");
            if (!dir.isEmpty()) sb.append("<span class=\"muted\">").append(Html.esc(dir)).append("</span>");
            sb.append(Html.esc(file)).append("</span><span class=\"muted size\">")
              .append(Html.size(files.get(path).length)).append("</span></a>");
        }
        return sb.append("</div>").toString();
    }
}
