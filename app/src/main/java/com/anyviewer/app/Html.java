package com.anyviewer.app;

import android.net.Uri;

import java.util.Locale;

/** Small HTML helpers and the shared stylesheet. */
final class Html {
    private Html() { }

    private static final String CSS =
        ":root{color-scheme:light dark}"
        + "body{margin:0;padding:12px;font:15px/1.5 sans-serif;color:#1b1b1b;background:#f3f3f1;overflow-wrap:break-word}"
        + "a{color:#1f5f8b}"
        + "img{max-width:100%;height:auto}"
        + "h1,h2,h3,h4,h5,h6{line-height:1.25;margin:.6em 0 .4em}"
        + ".doc{background:#fff;padding:18px 16px;border-radius:6px;box-shadow:0 1px 2px rgba(0,0,0,.12)}"
        + ".doc table{border-collapse:collapse;margin:.5em 0;max-width:100%}"
        + ".doc td{border:1px solid #c8c8c8;padding:4px 6px;vertical-align:top}"
        + ".p{margin:0 0 .55em;min-height:1em}"
        + ".card{background:#fff;border-radius:8px;padding:14px 16px;margin:0 0 12px;box-shadow:0 1px 2px rgba(0,0,0,.15)}"
        + ".muted{color:#888;font-size:13px}"
        + ".scroll{overflow-x:auto;margin-bottom:12px}"
        + "table.sheet{border-collapse:collapse;font-size:13px;background:#fff}"
        + ".sheet td,.sheet th{border:1px solid #d6d6d6;padding:2px 6px;white-space:pre;text-align:left}"
        + ".sheet th{background:#ececec;color:#666;font-weight:500}"
        + ".sheet tr.head td{font-weight:600;background:#f6f6f6}"
        + ".sheet td.num{text-align:right}"
        + ".sheet .p{margin:0;min-height:0}"
        + "nav.tabs{margin:0 0 10px}nav.tabs a{display:inline-block;margin:0 6px 6px 0;padding:4px 10px;border-radius:14px;background:#e2ebf2;text-decoration:none}"
        + "pre{white-space:pre-wrap;font:13px/1.45 monospace;margin:0;tab-size:4}"
        + "body.pdf{padding:6px 0;background:#5a5d60}"
        + "body.pdf img{display:block;width:100%;height:auto;background:#fff}"
        + ".pn{color:#ddd;font-size:11px;text-align:center;padding:3px 0 8px}"
        + "body.img{padding:0;background:#111;min-height:100vh;display:flex;align-items:center;justify-content:center}"
        + "body.img img{display:block}"
        + ".home{text-align:center;padding:40px 16px}"
        + ".home h1{font-size:30px;margin:10px 0 4px}"
        + ".btn{display:inline-block;margin:22px 0;padding:14px 30px;border-radius:28px;background:#1f5f8b;color:#fff!important;text-decoration:none;font-size:17px}"
        + "@media(prefers-color-scheme:dark){"
        + "body{color:#e4e4e4;background:#141516}a{color:#8cc0e3}"
        + ".doc,.card{background:#1e2022;box-shadow:none}.doc td{border-color:#444}"
        + "table.sheet{background:#1b1c1e}.sheet td,.sheet th{border-color:#3a3a3a}.sheet th{background:#26282a;color:#999}"
        + ".sheet tr.head td{background:#232527}nav.tabs a{background:#22313d}"
        + "}";

    static String page(String body, String bodyClass) {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, minimum-scale=0.25, maximum-scale=10, user-scalable=yes\">"
            + "<style>" + CSS + "</style></head><body class=\"" + bodyClass + "\">" + body + "</body></html>";
    }

    static String home() {
        return page("<div class=\"home\"><h1>anyViewer</h1>"
            + "<div class=\"muted\">No ads. No tracking. No internet access.</div>"
            + "<a class=\"btn\" href=\"anyviewer://open\">Open a file</a>"
            + "<div class=\"card\" style=\"text-align:left\"><b>Opens</b><br>"
            + "PDF &middot; Word (.docx) &middot; Excel (.xlsx) &middot; PowerPoint (.pptx)<br>"
            + "OpenDocument (.odt .ods .odp) &middot; CSV / TSV<br>"
            + "Images (JPG, PNG, GIF, WebP, HEIC, SVG, BMP, AVIF)<br>"
            + "Text, code, JSON, XML, Markdown, HTML &middot; ZIP (file list)"
            + "<p class=\"muted\">Tip: choose anyViewer in any app's \"Open with\" menu.</p></div></div>", "");
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                case '\'': b.append("&#39;"); break;
                default: b.append(c);
            }
        }
        return b.toString();
    }

    /** src="..." value for a resource kept in Doc.res under this key. */
    static String resUrl(String key) {
        return "/res/" + Uri.encode(key, "/");
    }

    static String ext(String name) {
        if (name == null) return "";
        int slash = name.lastIndexOf('/');
        int dot = name.lastIndexOf('.');
        return dot > slash && dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    /** Image types the WebView can draw directly. */
    static boolean browserImage(String path) {
        switch (ext(path)) {
            case "png": case "jpg": case "jpeg": case "jpe": case "jfif": case "gif": case "webp":
            case "bmp": case "svg": case "ico": case "avif":
                return true;
            default:
                return false;
        }
    }

    static String mimeFor(String path) {
        switch (ext(path)) {
            case "png": return "image/png";
            case "jpg": case "jpeg": case "jpe": case "jfif": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "bmp": return "image/bmp";
            case "svg": return "image/svg+xml";
            case "ico": return "image/x-icon";
            case "avif": return "image/avif";
            default: return "application/octet-stream";
        }
    }

    static boolean webLink(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.ROOT);
        return u.startsWith("http://") || u.startsWith("https://") || u.startsWith("mailto:");
    }

    static String size(long bytes) {
        if (bytes < 0) return "unknown size";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
    }
}
