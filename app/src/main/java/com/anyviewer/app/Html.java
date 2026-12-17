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
        + ".cap{position:fixed;left:0;right:0;bottom:0;background:rgba(0,0,0,.65);color:#ddd;font-size:13px;padding:10px 14px}"
        + ".list{padding:4px 0}.list b{display:block;padding:8px 16px}"
        + ".row{display:flex;justify-content:space-between;gap:12px;padding:11px 16px;border-top:1px solid rgba(128,128,128,.18);text-decoration:none;color:inherit}"
        + ".row .name{overflow-wrap:anywhere}.row .size{white-space:nowrap}"
        + ".kv{display:flex;gap:12px;padding:5px 0;border-top:1px solid rgba(128,128,128,.15)}.kv>.muted{min-width:96px;flex:none}"
        + ".kv>span:last-child{overflow-wrap:anywhere}"
        + ".contact h3{margin:4px 0 8px}.avatar{width:72px;height:72px;border-radius:50%;object-fit:cover;float:right;margin-left:10px}"
        + ".warn{border-left:4px solid #c9822b}"
        + "code{font-family:monospace;font-size:.92em;background:rgba(128,128,128,.15);padding:1px 4px;border-radius:4px}"
        + "code.wrap{word-break:break-all}"
        + "pre.code{background:rgba(128,128,128,.12);padding:10px 12px;border-radius:6px;overflow-x:auto;white-space:pre}"
        + "pre.code code{background:none;padding:0}"
        + "blockquote{margin:.6em 0;padding:.1em 1em;border-left:4px solid rgba(128,128,128,.4);color:#666}"
        + "table.md{border-collapse:collapse;margin:.6em 0}table.md th,table.md td{border:1px solid rgba(128,128,128,.4);padding:4px 8px}"
        + ".md li.task{list-style:none;margin-left:-1.2em}"
        + ".nb{margin:0 0 12px}.nb.code{background:#fff;border-radius:6px;padding:8px 10px;box-shadow:0 1px 2px rgba(0,0,0,.12)}"
        + ".nb pre.code{margin:4px 0}.out{margin:6px 0 0;max-width:100%}pre.out{white-space:pre-wrap;font-size:12.5px}"
        + "pre.out.err{color:#b3261e}.out.html{overflow-x:auto}"
        + "body.book{max-width:760px;margin:0 auto;line-height:1.7;font-size:17px}"
        + "body.book img{max-width:100%;height:auto}.chapter{margin-bottom:2.5em}"
        + ".toc a{display:block;padding:5px 0;text-decoration:none}"
        + ".mailhead h2{margin:0 0 8px;font-size:19px}.mailhead div{padding:2px 0}"
        + ".mailbody{overflow-x:auto}pre.mail{white-space:pre-wrap;font:15px/1.5 sans-serif}"
        + ".hex pre{font-size:11px;white-space:pre;overflow-x:auto}"
        + "ul.perms{padding-left:18px}ul.perms li{margin:4px 0}"
        + "@media(prefers-color-scheme:dark){"
        + "body{color:#e4e4e4;background:#141516}a{color:#8cc0e3}"
        + ".doc,.card{background:#1e2022;box-shadow:none}.doc td{border-color:#444}"
        + "table.sheet{background:#1b1c1e}.sheet td,.sheet th{border-color:#3a3a3a}.sheet th{background:#26282a;color:#999}"
        + ".sheet tr.head td{background:#232527}nav.tabs a{background:#22313d}"
        + ".nb.code{background:#1e2022;box-shadow:none}blockquote{color:#aaa}pre.out.err{color:#ff8a80}"
        + "}";

    static String page(String body, String bodyClass) {
        return page(body, bodyClass, "");
    }

    static String page(String body, String bodyClass, String extraHead) {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, minimum-scale=0.25, maximum-scale=10, user-scalable=yes\">"
            + "<style>" + CSS + "</style>" + extraHead + "</head><body class=\"" + bodyClass + "\">" + body + "</body></html>";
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

    /** Link that opens a file kept in the current document's memory (a ZIP entry, an attachment). */
    static String openUrl(String key) {
        return "/open/" + Uri.encode(key, "/");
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
            case "css": return "text/css";
            case "js": return "text/javascript";
            case "xhtml": case "html": case "htm": return "text/html";
            case "ttf": return "font/ttf";
            case "otf": return "font/otf";
            case "woff": return "font/woff";
            case "woff2": return "font/woff2";
            case "mp3": return "audio/mpeg";
            case "mp4": return "video/mp4";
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
