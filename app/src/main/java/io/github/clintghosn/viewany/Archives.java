package io.github.clintghosn.viewany;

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
            if (msg.contains("encrypt")) throw new IOException("This ZIP is password-protected. Protected archives can't be opened yet.");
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

    /** The one top folder, when everything in the archive sits inside a single folder (else ""). */
    static String soleFolder(Map<String, byte[]> files) {
        String top = null;
        for (String k : files.keySet()) {
            if (hidden(k)) continue;
            int slash = k.indexOf('/');
            if (slash < 0) return "";
            String t = k.substring(0, slash + 1);
            if (top == null) top = t; else if (!top.equals(t)) return "";
        }
        return top == null ? "" : top;
    }

    private static final String FOLDER_SVG = "<svg width=\"28\" height=\"28\" viewBox=\"0 0 24 24\" aria-hidden=\"true\">"
        + "<path d=\"M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z\" fill=\"#d4a64a\" stroke=\"#5a3d1a\" stroke-width=\"1.4\" stroke-linejoin=\"round\"/></svg>";

    /**
     * One folder of an archive (design A3): breadcrumb, sub-folders, a photo grid and the other files.
     * Links: /dir/... changes folder, /open/... opens a file, /act/... shows that file's menu.
     */
    static String listing(Map<String, byte[]> files, String dir, String archiveName) {
        java.util.TreeMap<String, long[]> folders = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<String> photos = new ArrayList<>(), others = new ArrayList<>();
        int total = 0;
        for (String k : files.keySet()) {
            if (hidden(k)) continue;
            total++;
            if (!k.startsWith(dir)) continue;
            String rest = k.substring(dir.length());
            int slash = rest.indexOf('/');
            if (slash >= 0) {
                long[] info = folders.computeIfAbsent(rest.substring(0, slash), x -> new long[2]);
                info[0]++;
                info[1] += sizeOf(files, k);
            } else if (Html.browserImage(k)) photos.add(k);
            else others.add(k);
        }
        java.util.Collections.sort(photos, String.CASE_INSENSITIVE_ORDER);
        java.util.Collections.sort(others, String.CASE_INSENSITIVE_ORDER);

        StringBuilder sb = new StringBuilder("<nav class=\"crumbs\" aria-label=\"Location\">");
        sb.append(dir.isEmpty() ? "<b>" + Html.esc(archiveName) + "</b>" : "<a href=\"/dir/\">" + Html.esc(archiveName) + "</a>");
        String[] parts = dir.isEmpty() ? new String[0] : dir.substring(0, dir.length() - 1).split("/");
        StringBuilder acc = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            acc.append(parts[i]).append('/');
            sb.append("<span class=\"sep\">\u203a</span>");
            if (i == parts.length - 1) sb.append("<b>").append(Html.esc(parts[i])).append("</b>");
            else sb.append("<a href=\"").append(dirUrl(acc.toString())).append("\">").append(Html.esc(parts[i])).append("</a>");
        }
        sb.append("</nav>");

        if (!folders.isEmpty()) {
            sb.append("<div class=\"card list\">");
            for (Map.Entry<String, long[]> f : folders.entrySet()) {
                sb.append("<a class=\"row folder\" href=\"").append(dirUrl(dir + f.getKey() + "/")).append("\">").append(FOLDER_SVG)
                  .append("<span class=\"name\"><b>").append(Html.esc(f.getKey())).append("</b><br><span class=\"muted\">")
                  .append(f.getValue()[0]).append(f.getValue()[0] == 1 ? " file" : " files").append(" \u00b7 ").append(Html.size(f.getValue()[1]))
                  .append("</span></span><span class=\"chev\">\u203a</span></a>");
            }
            sb.append("</div>");
        }
        if (!photos.isEmpty()) {
            sb.append("<h3>Photos <span class=\"muted\">").append(photos.size()).append("</span></h3><div class=\"thumbs\">");
            int n = 0;
            for (String p : photos) {
                if (++n > 600) break;
                sb.append("<a class=\"tile\" href=\"").append(Html.openUrl(p)).append("\"><img loading=\"lazy\" src=\"")
                  .append(Html.resUrl(p)).append("\" alt=\"\"><span>").append(Html.esc(p.substring(p.lastIndexOf('/') + 1))).append("</span></a>");
            }
            sb.append("</div>");
        }
        if (!others.isEmpty()) {
            sb.append("<h3>Files <span class=\"muted\">").append(others.size()).append("</span></h3><div class=\"card list\">");
            int n = 0;
            for (String p : others) {
                if (++n > 5000) { sb.append("<p class=\"muted\">\u2026and more</p>"); break; }
                String name = p.substring(p.lastIndexOf('/') + 1);
                String kind = Kinds.ofExt(Html.ext(name));
                sb.append("<div class=\"row file\"><a class=\"open\" href=\"").append(Html.openUrl(p)).append("\">")
                  .append("<span class=\"seal\" style=\"background:#").append(String.format("%06X", Kinds.color(kind) & 0xFFFFFF)).append("\">")
                  .append(Html.esc(kind)).append("</span><span class=\"name\">").append(Html.esc(name)).append("<br><span class=\"muted\">")
                  .append(Html.size(sizeOf(files, p))).append("</span></span></a><a class=\"menu\" href=\"").append(actUrl(p))
                  .append("\" aria-label=\"Share or save ").append(Html.esc(name)).append("\">\u22ee</a></div>");
            }
            sb.append("</div>");
        }
        if (folders.isEmpty() && photos.isEmpty() && others.isEmpty()) sb.append("<div class=\"card\">This folder is empty.</div>");
        if (dir.isEmpty()) sb.append("<p class=\"muted center\">").append(total).append(total == 1 ? " file" : " files").append(" in this archive</p>");
        return sb.toString();
    }

    static long sizeOf(Map<String, byte[]> files, String key) {
        if (files instanceof Packed) return ((Packed) files).sizeOf(key);
        byte[] b = files.get(key);
        return b == null ? 0 : b.length;
    }

    /** The page for one folder, with the archive's intro card above its top folder. */
    static String page(Doc d, String dir) {
        String body = listing(d.res, dir, d.archiveName);
        if (d.intro != null && dir.equals(soleFolder(d.res))) body = d.intro + body;
        return Html.page(body, "");
    }

    static String dirUrl(String dir) { return "/dir/" + android.net.Uri.encode(dir, "/"); }
    static String actUrl(String key) { return "/act/" + android.net.Uri.encode(key, "/"); }
}
