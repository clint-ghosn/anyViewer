package io.github.clintghosn.viewany;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** EPUB e-books: all chapters on one scrolling page, with the book's own styles and pictures. */
final class Book {
    private Book() { }

    static boolean isEpub(Map<String, byte[]> z) {
        byte[] mt = z.get("mimetype");
        return z.containsKey("META-INF/container.xml")
                && (mt == null || new String(mt, StandardCharsets.US_ASCII).trim().equals("application/epub+zip"));
    }

    private static XmlPullParser parser(byte[] data) throws Exception {
        XmlPullParser p = Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        p.setInput(new ByteArrayInputStream(data), null);
        return p;
    }

    private static String attr(XmlPullParser p, String local) {
        for (int i = 0; i < p.getAttributeCount(); i++) if (local.equals(p.getAttributeName(i))) return p.getAttributeValue(i);
        return null;
    }

    static String dir(String path) {
        int s = path.lastIndexOf('/');
        return s < 0 ? "" : path.substring(0, s + 1);
    }

    static String resolve(String dir, String target) {
        Deque<String> parts = new ArrayDeque<>();
        String full = target.startsWith("/") ? target.substring(1) : dir + target;
        for (String s : full.split("/")) {
            if (s.isEmpty() || s.equals(".")) continue;
            if (s.equals("..")) { if (!parts.isEmpty()) parts.removeLast(); }
            else parts.addLast(s);
        }
        return String.join("/", parts);
    }

    private static String urlDecode(String s) {
        try { return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8"); } catch (Exception e) { return s; }
    }

    static String render(Map<String, byte[]> z, Doc d) throws Exception {
        byte[] enc = z.get("META-INF/encryption.xml");
        if (enc != null) {
            String e = new String(enc, StandardCharsets.UTF_8);
            // Font obfuscation is harmless; anything else means DRM.
            if (e.contains("EncryptedData") && !e.contains("obfuscation") && !e.contains("font"))
                throw new IOException("This e-book is copy-protected (DRM). Only DRM-free e-books can be shown.");
        }
        String opfPath = null;
        XmlPullParser p = parser(z.get("META-INF/container.xml"));
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next())
            if (ev == XmlPullParser.START_TAG && "rootfile".equals(p.getName()) && opfPath == null) opfPath = attr(p, "full-path");
        if (opfPath == null || !z.containsKey(opfPath)) throw new IOException("This e-book looks damaged.");
        String opfDir = dir(opfPath);

        Map<String, String[]> manifest = new HashMap<>();   // id -> {path, media-type, properties}
        List<String> spine = new ArrayList<>();
        String title = null, creator = null, ncxId = null;
        p = parser(z.get(opfPath));
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev != XmlPullParser.START_TAG) continue;
            switch (p.getName()) {
                case "title": if (title == null) title = p.nextText().trim(); break;
                case "creator": if (creator == null) creator = p.nextText().trim(); break;
                case "item": {
                    String href = attr(p, "href");
                    if (href != null) manifest.put(attr(p, "id"), new String[]{
                            resolve(opfDir, urlDecode(href)), String.valueOf(attr(p, "media-type")), String.valueOf(attr(p, "properties"))});
                    break;
                }
                case "spine": ncxId = attr(p, "toc"); break;
                case "itemref": spine.add(attr(p, "idref")); break;
                default: break;
            }
        }
        if (title != null && !title.isEmpty()) d.title = title;
        d.subtitle = creator;

        // Chapter path -> anchor id, so links between chapters become jumps within the page.
        Map<String, String> chapterIds = new HashMap<>();
        List<String> chapters = new ArrayList<>();
        for (String id : spine) {
            String[] it = manifest.get(id);
            if (it == null || !(it[1].contains("html") || it[1].contains("xml"))) continue;
            if (it[2].contains("nav")) continue;   // the book's own contents page: shown once, at the top
            chapterIds.put(it[0], "ch" + chapters.size());
            chapters.add(it[0]);
        }

        StringBuilder head = new StringBuilder();
        for (String[] it : manifest.values())
            if (it[1].equals("text/css")) head.append("<link rel=\"stylesheet\" href=\"").append(Html.resUrl(it[0])).append("\">");

        StringBuilder body = new StringBuilder();
        String toc = toc(z, manifest, ncxId, chapterIds);
        if (!toc.isEmpty()) body.append("<nav class=\"toc card\"><b>Contents</b>").append(toc).append("</nav>");
        for (int i = 0; i < chapters.size(); i++) {
            String path = chapters.get(i);
            byte[] bytes = z.get(path);
            if (bytes == null) continue;
            String html = new String(bytes, StandardCharsets.UTF_8);
            body.append("<section class=\"chapter\" id=\"ch").append(i).append("\">")
                .append(rewrite(bodyOf(html), dir(path), z, chapterIds)).append("</section>");
        }
        if (chapters.isEmpty()) throw new IOException("This e-book has no readable chapters.");
        return Html.page(body.toString(), "book", head.toString());
    }

    private static final Pattern BODY = Pattern.compile("<body[^>]*>(.*)</body>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static String bodyOf(String html) {
        Matcher m = BODY.matcher(html);
        return m.find() ? m.group(1) : html.replaceAll("(?is)<\\?xml.*?\\?>|<!DOCTYPE.*?>|<head.*?</head>", "");
    }

    private static final Pattern URL_ATTR = Pattern.compile("(\\s(?:src|href|xlink:href|poster))\\s*=\\s*(\"([^\"]*)\"|'([^']*)')",
            Pattern.CASE_INSENSITIVE);

    /** Points pictures/styles at the in-memory book files and turns chapter links into in-page jumps. */
    static String rewrite(String html, String baseDir, Map<String, byte[]> z, Map<String, String> chapterIds) {
        Matcher m = URL_ATTR.matcher(html);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String v = m.group(3) != null ? m.group(3) : m.group(4);
            String nv = v;
            String low = v.toLowerCase(java.util.Locale.ROOT);
            if (!(low.startsWith("http:") || low.startsWith("https:") || low.startsWith("mailto:") || low.startsWith("data:") || v.startsWith("#"))) {
                int hash = v.indexOf('#');
                String pathPart = hash >= 0 ? v.substring(0, hash) : v;
                String frag = hash >= 0 ? v.substring(hash + 1) : null;
                String target = resolve(baseDir, urlDecode(pathPart));
                if (chapterIds != null && chapterIds.containsKey(target)) nv = "#" + (frag != null ? frag : chapterIds.get(target));
                else if (z.containsKey(target)) nv = Html.resUrl(target);
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + "=\"" + nv.replace("\"", "&quot;") + "\""));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String toc(Map<String, byte[]> z, Map<String, String[]> manifest, String ncxId, Map<String, String> chapterIds) {
        StringBuilder out = new StringBuilder();
        try {
            // EPUB 3: the navigation document
            for (String[] it : manifest.values()) {
                if (!it[2].contains("nav") || z.get(it[0]) == null) continue;
                String nav = new String(z.get(it[0]), StandardCharsets.UTF_8);
                Matcher tocNav = Pattern.compile("<nav[^>]*toc[^>]*>(.*?)</nav>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(nav);
                if (!tocNav.find()) continue;
                Matcher a = Pattern.compile("<a[^>]*href\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>(.*?)</a>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(tocNav.group(1));
                while (a.find()) {
                    String text = a.group(2).replaceAll("<[^>]+>", "").trim();
                    out.append("<a href=\"").append(jump(dir(it[0]), a.group(1), chapterIds)).append("\">").append(text).append("</a>");
                }
                if (out.length() > 0) return out.toString();
            }
            // EPUB 2: the NCX file
            String[] ncx = ncxId == null ? null : manifest.get(ncxId);
            if (ncx != null && z.get(ncx[0]) != null) {
                XmlPullParser p = parser(z.get(ncx[0]));
                String label = null;
                for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                    if (ev != XmlPullParser.START_TAG) continue;
                    if ("text".equals(p.getName())) label = p.nextText().trim();
                    else if ("content".equals(p.getName()) && label != null) {
                        out.append("<a href=\"").append(jump(dir(ncx[0]), String.valueOf(attr(p, "src")), chapterIds)).append("\">")
                           .append(Html.esc(label)).append("</a>");
                        label = null;
                    }
                }
            }
        } catch (Exception ignored) { }
        return out.toString();
    }

    private static String jump(String baseDir, String href, Map<String, String> chapterIds) {
        int hash = href.indexOf('#');
        String target = resolve(baseDir, urlDecode(hash >= 0 ? href.substring(0, hash) : href));
        if (hash >= 0) return "#" + Html.esc(href.substring(hash + 1));
        String id = chapterIds.get(target);
        return id == null ? "#" : "#" + id;
    }
}
