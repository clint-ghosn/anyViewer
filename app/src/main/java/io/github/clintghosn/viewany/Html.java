package io.github.clintghosn.viewany;

import android.net.Uri;

import java.util.Locale;

/** Small HTML helpers and the shared stylesheet. */
final class Html {
    private Html() { }

    private static final String CSS =
        ":root{color-scheme:light dark;--ink:#2b1b0e;--muted:#7a5f3c;--brass:#b8862f;--rule:rgba(110,80,40,.28);--card:rgba(255,250,238,.82);--paper:#fffdf7;--link:#1f5f8b;--head:#3b2a1a}"
        + "body{margin:0;padding:12px;font:15px/1.55 sans-serif;color:var(--ink);background:#efe3c6 url(/ui/parchment.jpg);overflow-wrap:break-word}"
        + "a{color:var(--link)}"
        + "img{max-width:100%;height:auto}"
        + "h1,h2,h3,h4,h5,h6{font-family:serif;color:var(--head);line-height:1.25;margin:.6em 0 .4em}"
        + "body>h3::before,.chapter>h1::before{content:\"\\2731\\00a0\";color:var(--brass);font-size:.8em}"
        + ".doc{background:var(--paper);padding:18px 16px;border-radius:4px;border:1px solid var(--rule);box-shadow:0 2px 6px rgba(60,40,15,.18)}"
        + ".doc table{border-collapse:collapse;margin:.5em 0;max-width:100%}"
        + ".doc td{border:1px solid #cdb68a;padding:4px 6px;vertical-align:top}"
        + ".p{margin:0 0 .55em;min-height:1em}"
        + ".li .mk{display:inline-block;min-width:1.3em}"
        + ".card{background:var(--card);border:1px solid var(--rule);border-radius:8px;padding:14px 16px;margin:0 0 12px;box-shadow:0 1px 3px rgba(60,40,15,.15)}"
        + ".card h2,.card h3{margin-top:0}"
        + ".msg h2{display:flex;align-items:center;gap:10px}.msg h2 img{width:26px;height:26px}"
        + ".muted{color:var(--muted);font-size:13px}"
        + ".scroll{overflow-x:auto;margin-bottom:12px}"
        + "table.sheet{border-collapse:collapse;font-size:13px;background:var(--paper);box-shadow:0 1px 3px rgba(60,40,15,.15)}"
        + ".sheet td,.sheet th{border:1px solid #d9c59c;padding:2px 6px;white-space:pre;text-align:left}"
        + ".sheet th{background:#e8d5ae;color:#5a4022;font-weight:600;font-family:serif}"
        + ".sheet tr.head td{font-weight:600;background:#f6ecd6}"
        + ".sheet td.num{text-align:right}"
        + ".sheet .p{margin:0;min-height:0}"
        + "nav.tabs{margin:0 0 10px}nav.tabs a{display:inline-block;margin:0 6px 6px 0;padding:4px 12px;border-radius:14px;background:linear-gradient(#f3dc9e,#ddb35c);border:1px solid #8b6a2e;color:#2b1b0e;text-decoration:none;font-family:serif;font-weight:600}"
        + "pre{white-space:pre-wrap;font:13px/1.45 monospace;margin:0;tab-size:4}"
        + "body.pdf{padding:6px 0;background:#3a2b1d url(/ui/parchment_dark.jpg)}"
        + "body.pdf img{display:block;width:100%;height:auto;background:#fff;box-shadow:0 2px 8px rgba(0,0,0,.5)}"
        + ".pn{color:#e3cfa5;font:italic 12px serif;text-align:center;padding:4px 0 10px}"
        + "body.img{padding:0;background:#1a130c url(/ui/parchment_dark.jpg);min-height:100vh;display:flex;align-items:center;justify-content:center}"
        + "body.img img{display:block;box-shadow:0 4px 18px rgba(0,0,0,.6)}"
        + ".cap{position:fixed;left:0;right:0;bottom:0;background:rgba(30,20,10,.82);color:#f0e2c4;font:italic 13px serif;padding:10px 14px;border-top:1px solid #b8862f}"
        + ".list{padding:4px 0}.list>b{display:block;padding:8px 16px;font-family:serif}"
        + ".row{display:flex;justify-content:space-between;gap:12px;padding:11px 16px;border-top:1px solid var(--rule);text-decoration:none;color:inherit}"
        + ".row:active{background:rgba(184,134,47,.18)}"
        + ".row .name{overflow-wrap:anywhere}.row .size{white-space:nowrap}"
        + ".kv{display:flex;gap:12px;padding:5px 0;border-top:1px solid var(--rule)}.kv>.muted{min-width:96px;flex:none}"
        + ".kv>span:last-child{overflow-wrap:anywhere}"
        + ".contact h3{margin:4px 0 8px}.avatar{width:72px;height:72px;border-radius:50%;object-fit:cover;float:right;margin-left:10px;border:2px solid var(--brass)}"
        + ".avatar.pixel{border-radius:8px;image-rendering:pixelated;background:#fff}"
        + ".warn{border-left:4px solid var(--brass)}"
        + "code{font-family:monospace;font-size:.92em;background:rgba(110,80,40,.12);padding:1px 4px;border-radius:4px}"
        + "code.wrap{word-break:break-all}"
        + "pre.code{background:rgba(110,80,40,.1);border:1px solid var(--rule);padding:10px 12px;border-radius:6px;overflow-x:auto;white-space:pre}"
        + "pre.code code{background:none;padding:0}"
        + "blockquote{margin:.6em 0;padding:.1em 1em;border-left:4px solid var(--brass);color:var(--muted);font-family:serif;font-style:italic}"
        + "hr{border:0;height:14px;background:url(/ui/asterisk.png) center/14px no-repeat;position:relative;overflow:visible}"
        + "table.md{border-collapse:collapse;margin:.6em 0}table.md th,table.md td{border:1px solid #cdb68a;padding:4px 8px}table.md th{background:#efe0bd;font-family:serif}"
        + ".md li.task{list-style:none;margin-left:-1.2em}"
        + ".nb{margin:0 0 12px}.nb.code{background:var(--paper);border:1px solid var(--rule);border-radius:6px;padding:8px 10px}"
        + ".nb pre.code{margin:4px 0}.out{margin:6px 0 0;max-width:100%}pre.out{white-space:pre-wrap;font-size:12.5px}"
        + "pre.out.err{color:#a3261e}.out.html{overflow-x:auto}"
        + "body.book{max-width:760px;margin:0 auto;line-height:1.75;font-size:17px;font-family:serif}"
        + "body.book img{max-width:100%;height:auto}.chapter{margin-bottom:2.5em}"
        + ".chapter+.chapter{border-top:0;padding-top:28px;background:url(/ui/asterisk.png) top center/16px no-repeat}"
        + ".toc a{display:block;padding:6px 0;text-decoration:none;border-top:1px solid var(--rule);font-family:serif}"
        + ".mailhead h2{margin:0 0 8px;font-size:19px}.mailhead div{padding:2px 0}"
        + ".mailbody{overflow-x:auto}pre.mail{white-space:pre-wrap;font:15px/1.5 sans-serif}"
        + ".hex pre{font-size:11px;white-space:pre;overflow-x:auto}"
        + "ul.perms{padding-left:18px}ul.perms li{margin:4px 0}"
        + ".crumbs{display:flex;flex-wrap:wrap;align-items:center;gap:6px;margin:-12px -12px 12px;padding:10px 14px;background:rgba(255,250,238,.55);border-bottom:1px solid var(--rule);font-size:14px}"
        + ".crumbs a{text-decoration:none}.crumbs .sep{color:var(--muted)}"
        + ".row.folder{align-items:center;justify-content:flex-start}.row.folder .name{flex-grow:1;line-height:1.35}.chev{color:var(--muted);font-size:22px}"
        + ".row.file{padding:0;align-items:center}.row.file .open{display:flex;gap:12px;align-items:center;flex-grow:1;min-width:0;padding:10px 0 10px 14px;text-decoration:none;color:inherit}"
        + ".row.file .name{overflow-wrap:anywhere}.menu{flex:none;width:48px;height:48px;display:flex;align-items:center;justify-content:center;font-size:22px;color:var(--muted);text-decoration:none}"
        + ".seal{flex:none;width:32px;height:40px;border-radius:4px;color:#fff7e6;font:700 10px/40px sans-serif;text-align:center}"
        + ".thumbs{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;margin-bottom:12px}"
        + ".tile{display:flex;flex-direction:column;gap:4px;text-decoration:none;color:var(--muted);font-size:11.5px;min-width:0}"
        + ".tile img{width:100%;aspect-ratio:1/1;object-fit:cover;border-radius:6px;border:1px solid var(--rule);background:#d9c59c}"
        + ".tile span{white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
        + ".center{text-align:center}"
        + ".problem{min-height:calc(100vh - 24px);display:flex;flex-direction:column;align-items:center;justify-content:center;gap:12px;text-align:center;padding:0 16px}"
        + ".problem .eye{position:relative;width:150px;height:150px;margin-bottom:6px}.problem .eye img{width:150px;height:150px;filter:grayscale(.85) brightness(.92)}"
        + ".problem .badge{position:absolute;right:-4px;bottom:2px;width:50px;height:50px;border-radius:25px;background:#3b2a1a;border:2px solid #b8862f;display:flex;align-items:center;justify-content:center}"
        + ".problem h1{margin:0;font-size:24px}.problem p{margin:0 0 10px;color:var(--muted);font-size:15px;line-height:1.5}"
        + ".problem a{display:flex;align-items:center;justify-content:center;width:100%;max-width:360px;height:50px;border-radius:12px;text-decoration:none;font-size:16px;box-sizing:border-box}"
        + ".problem a.brass{background:linear-gradient(#f0d58e,#d4a64a 55%,#b8862f);border:2px solid #5a3d1a;color:#2b1b0e;font-family:serif;font-weight:700}"
        + ".problem a.plain{border:1.5px solid #5a3d1a;background:rgba(255,250,238,.7);color:#3b2a1a}"
        + "body.grid .pagegrid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:14px;padding:10px}"
        + ".pagegrid a{display:flex;flex-direction:column;align-items:center;gap:6px;text-decoration:none;color:#e3cfa5;font:italic 13px serif}"
        + ".pagegrid img{width:100%;height:auto;background:#fff;box-shadow:0 2px 8px rgba(0,0,0,.5)}.pagegrid a.here img{outline:3px solid #e9c46a}"
        + "mark{background:#e9c46a;color:#2b1b0e;border-radius:3px;padding:0 2px}"
        + "a.hit{display:block;text-decoration:none;color:var(--ink);font-family:serif;font-size:15px;line-height:1.5}"
        + ".pgno{font:700 12px sans-serif;letter-spacing:.05em;color:var(--brass)}"
        + "@media(prefers-color-scheme:dark){"
        + ":root{--ink:#ebddc2;--muted:#b09a76;--rule:rgba(210,170,100,.22);--card:rgba(34,26,18,.88);--paper:#221a12;--link:#8cc0e3;--head:#e9c98b}"
        + "body{background:#1e1710 url(/ui/parchment_dark.jpg)}"
        + ".doc{box-shadow:none}.doc td{border-color:#4a3a26}"
        + "table.sheet{box-shadow:none}.sheet td,.sheet th{border-color:#4a3a26}.sheet th{background:#3a2c1c;color:#d9bf8c}"
        + ".sheet tr.head td{background:#2c2116}"
        + "table.md th,table.md td{border-color:#4a3a26}table.md th{background:#33271a}"
        + "nav.tabs a{background:linear-gradient(#5a4320,#3f2f16);border-color:#b8862f;color:#f0d9a0}"
        + "pre.out.err{color:#ff8a80}"
        + ".mailbody{background:#fffdf7;color:#2b1b0e;--link:#1f5f8b}.mailbody a{color:#1f5f8b}"
        + ".crumbs{background:rgba(34,26,18,.6)}.problem a.plain{background:rgba(34,26,18,.7);color:#ebddc2;border-color:#b8862f}.tile img{background:#3a2c1c}"
        + "}";

    static String page(String body, String bodyClass) {
        return page(body, bodyClass, "");
    }

    static String page(String body, String bodyClass, String extraHead) {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, minimum-scale=0.25, maximum-scale=10, user-scalable=yes\">"
            + "<style>" + CSS + "</style>" + extraHead + "</head><body class=\"" + bodyClass + "\">" + body + "</body></html>";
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
