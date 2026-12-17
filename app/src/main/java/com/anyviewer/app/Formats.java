package com.anyviewer.app;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Smaller formats: fonts, contacts, calendars, notebooks, databases, apps, certificates, RTF, hex. */
final class Formats {
    private Formats() { }

    // ---------- Fonts ----------

    static boolean isFont(byte[] h, String ext) {
        if (ext.equals("ttf") || ext.equals("otf") || ext.equals("woff") || ext.equals("woff2")) return true;
        return h.length >= 4 && ((h[0] == 0 && h[1] == 1 && h[2] == 0 && h[3] == 0)
                || startsWith(h, "OTTO") || startsWith(h, "wOFF") || startsWith(h, "wOF2") || startsWith(h, "true"));
    }

    static String font(byte[] data, Doc d) {
        String ext = startsWith(data, "wOF2") ? "woff2" : startsWith(data, "wOFF") ? "woff" : startsWith(data, "OTTO") ? "otf" : "ttf";
        String key = "font." + ext;
        d.res.put(key, data);
        String family = fontName(data);
        if (family != null) d.subtitle = family;
        StringBuilder sb = new StringBuilder("<style>@font-face{font-family:'Preview';src:url('")
            .append(Html.resUrl(key)).append("')}.f{font-family:'Preview',serif}</style>");
        sb.append("<div class=\"card f\">");
        if (family != null) sb.append("<div class=\"muted\" style=\"font-family:sans-serif\">").append(Html.esc(family)).append("</div>");
        sb.append("<div style=\"font-size:40px;line-height:1.2;margin:6px 0 14px\">The quick brown fox jumps over the lazy dog</div>");
        for (int px : new int[]{12, 16, 22, 30, 48, 72})
            sb.append("<div style=\"font-size:").append(px).append("px;line-height:1.25\"><span class=\"muted\" style=\"font:11px sans-serif\">")
              .append(px).append(" </span>Sphinx of black quartz, judge my vow</div>");
        sb.append("<div style=\"font-size:28px;margin-top:16px;word-break:break-all\">ABCDEFGHIJKLMNOPQRSTUVWXYZ<br>abcdefghijklmnopqrstuvwxyz<br>0123456789 !?&amp;@#$%()[]{}*+=/\\\"'.,;:</div>")
          .append("<div style=\"font-size:26px;margin-top:12px\">\u3042\u3044\u3046\u3048\u304a \u30a2\u30a4\u30a6\u30a8\u30aa \u65e5\u672c\u8a9e \u00e9\u00e8\u00fc\u00f1\u00e7 \u03b1\u03b2\u03b3 \u0416\u0418\u042f</div>")
          .append("<p class=\"muted\" style=\"font-family:sans-serif\">Characters missing from this font are shown in a fallback font.</p></div>");
        return sb.toString();
    }

    /** The font's family name from its 'name' table (plain TTF/OTF only). */
    static String fontName(byte[] b) {
        try {
            if (startsWith(b, "wOFF") || startsWith(b, "wOF2")) return null;
            int numTables = u16(b, 4);
            for (int i = 0; i < numTables; i++) {
                int rec = 12 + i * 16;
                if (!new String(b, rec, 4, StandardCharsets.US_ASCII).equals("name")) continue;
                int off = (int) u32(b, rec + 8);
                int count = u16(b, off + 2), strOff = off + u16(b, off + 4);
                String best = null;
                for (int k = 0; k < count; k++) {
                    int r = off + 6 + k * 12;
                    int platform = u16(b, r), nameId = u16(b, r + 6), len = u16(b, r + 8), so = u16(b, r + 10);
                    if (nameId != 4 && nameId != 1) continue;
                    String s = platform == 3 || platform == 0 ? new String(b, strOff + so, len, StandardCharsets.UTF_16BE)
                            : new String(b, strOff + so, len, StandardCharsets.ISO_8859_1);
                    if (nameId == 4) return s;
                    if (best == null) best = s;
                }
                return best;
            }
        } catch (Exception ignored) { }
        return null;
    }

    // ---------- Contacts (.vcf) ----------

    private static List<String[]> props(String text) {
        // Unfold lines (a line starting with a space continues the previous one; QP soft breaks end with '=').
        List<String> lines = new ArrayList<>();
        for (String raw : text.replace("\r\n", "\n").split("\n")) {
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && !lines.isEmpty()) {
                lines.set(lines.size() - 1, lines.get(lines.size() - 1) + raw.substring(1));
            } else if (!lines.isEmpty() && lines.get(lines.size() - 1).endsWith("=") && lines.get(lines.size() - 1).toUpperCase(Locale.ROOT).contains("QUOTED-PRINTABLE")) {
                String prev = lines.get(lines.size() - 1);
                lines.set(lines.size() - 1, prev.substring(0, prev.length() - 1) + raw);
            } else lines.add(raw);
        }
        List<String[]> out = new ArrayList<>();
        for (String l : lines) {
            int colon = indexOfUnquoted(l, ':');
            if (colon <= 0) continue;
            String left = l.substring(0, colon), value = l.substring(colon + 1);
            String[] parts = left.split(";");
            String name = parts[0];
            int dot = name.indexOf('.');
            if (dot >= 0) name = name.substring(dot + 1);       // item1.TEL -> TEL
            out.add(new String[]{name.toUpperCase(Locale.ROOT), left.toUpperCase(Locale.ROOT), value, left});
        }
        return out;
    }

    private static int indexOfUnquoted(String s, char c) {
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"') q = !q;
            else if (ch == c && !q) return i;
        }
        return -1;
    }

    /** Applies QUOTED-PRINTABLE / CHARSET parameters (vCard 2.1, common on older Japanese phones). */
    private static String vvalue(String[] p) {
        String v = p[2];
        if (p[1].contains("QUOTED-PRINTABLE")) {
            Matcher cs = Pattern.compile("(?i)CHARSET=([^;:]+)").matcher(p[3]);
            Charset charset = StandardCharsets.UTF_8;
            if (cs.find()) try { charset = Charset.forName(cs.group(1)); } catch (Exception ignored) { }
            v = new String(Mail.quotedPrintable(v.getBytes(StandardCharsets.ISO_8859_1), false), charset);
        }
        return v.replace("\\n", "\n").replace("\\N", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\");
    }

    static String vcard(String text, Doc d) {
        List<String[]> ps = props(text);
        StringBuilder sb = new StringBuilder();
        int count = 0;
        StringBuilder card = null;
        String name = null, photo = null;
        List<String> rows = new ArrayList<>();
        for (String[] p : ps) {
            switch (p[0]) {
                case "BEGIN": card = new StringBuilder(); name = null; photo = null; rows.clear(); break;
                case "FN": name = vvalue(p); break;
                case "N": if (name == null) {
                    String[] n = vvalue(p).split(";", -1);
                    boolean cjk = n[0].codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN
                            || Character.UnicodeScript.of(c) == Character.UnicodeScript.HIRAGANA
                            || Character.UnicodeScript.of(c) == Character.UnicodeScript.KATAKANA
                            || Character.UnicodeScript.of(c) == Character.UnicodeScript.HANGUL);
                    String given = n.length > 1 ? n[1] : "";
                    name = cjk ? n[0] + " " + given : (given.isEmpty() ? "" : given + " ") + n[0];
                } break;
                case "TEL": rows.add(row(typeLabel(p[1], "Phone"), "<a href=\"tel:" + Html.esc(p[2].replaceAll("[^+\\d]", "")) + "\">" + Html.esc(vvalue(p)) + "</a>")); break;
                case "EMAIL": rows.add(row(typeLabel(p[1], "Email"), "<a href=\"mailto:" + Html.esc(vvalue(p)) + "\">" + Html.esc(vvalue(p)) + "</a>")); break;
                case "ADR": rows.add(row(typeLabel(p[1], "Address"), Html.esc(String.join(" ", vvalue(p).split(";")).trim().replaceAll("\\s+", " ")))); break;
                case "ORG": rows.add(row("Organisation", Html.esc(vvalue(p).replace(";", ", ").replaceAll(",\\s*$", "")))); break;
                case "TITLE": rows.add(row("Title", Html.esc(vvalue(p)))); break;
                case "BDAY": rows.add(row("Birthday", Html.esc(vvalue(p)))); break;
                case "URL": rows.add(row("Website", Html.webLink(p[2]) ? "<a href=\"" + Html.esc(p[2]) + "\">" + Html.esc(p[2]) + "</a>" : Html.esc(p[2]))); break;
                case "NOTE": rows.add(row("Note", Html.esc(vvalue(p)).replace("\n", "<br>"))); break;
                case "X-PHONETIC-FIRST-NAME": case "X-PHONETIC-LAST-NAME": case "SORT-STRING":
                    rows.add(row("Reading", Html.esc(vvalue(p)))); break;
                case "PHOTO": {
                    String v = p[2].trim();
                    if (v.startsWith("data:image/")) photo = v;
                    else if (p[1].contains("ENCODING=B") || p[1].contains("BASE64")) {
                        String type = p[1].contains("PNG") ? "png" : "jpeg";
                        photo = "data:image/" + type + ";base64," + v.replaceAll("\\s", "");
                    }
                    break;
                }
                case "END": {
                    if (card == null) break;
                    count++;
                    sb.append("<div class=\"card contact\">");
                    if (photo != null) sb.append("<img class=\"avatar\" src=\"").append(Html.esc(photo)).append("\" alt=\"\">");
                    sb.append("<h3>").append(Html.esc(name == null ? "(no name)" : name)).append("</h3>");
                    for (String r : rows) sb.append(r);
                    sb.append("</div>");
                    card = null;
                    break;
                }
                default: break;
            }
        }
        d.subtitle = count + (count == 1 ? " contact" : " contacts");
        return count == 0 ? "<div class=\"card\">No contacts found in this file.</div>" : sb.toString();
    }

    private static String typeLabel(String left, String def) {
        String l = left.toUpperCase(Locale.ROOT);
        String kind = l.contains("CELL") ? "Mobile" : l.contains("HOME") ? "Home" : l.contains("WORK") ? "Work" : l.contains("FAX") ? "Fax" : null;
        return kind == null ? def : def + " (" + kind.toLowerCase(Locale.ROOT) + ")";
    }

    private static String row(String label, String valueHtml) {
        return "<div class=\"kv\"><span class=\"muted\">" + Html.esc(label) + "</span><span>" + valueHtml + "</span></div>";
    }

    // ---------- Calendar (.ics) ----------

    static String calendar(String text, Doc d) {
        List<String[]> ps = props(text);
        List<Map<String, String[]>> events = new ArrayList<>();
        Map<String, String[]> cur = null;
        int depth = 0;
        for (String[] p : ps) {
            if (p[0].equals("BEGIN")) {
                if (p[2].trim().equalsIgnoreCase("VEVENT") || p[2].trim().equalsIgnoreCase("VTODO")) { cur = new TreeMap<>(); cur.put("_KIND", new String[]{"", "", p[2].trim()}); }
                else if (cur != null) depth++;     // nested VALARM etc.
            } else if (p[0].equals("END")) {
                if (cur != null && depth == 0 && (p[2].trim().equalsIgnoreCase("VEVENT") || p[2].trim().equalsIgnoreCase("VTODO"))) { events.add(cur); cur = null; }
                else if (depth > 0) depth--;
            } else if (cur != null && depth == 0 && !cur.containsKey(p[0])) cur.put(p[0], p);
        }
        Collections.sort(events, (a, b) -> String.valueOf(a.get("DTSTART") == null ? "" : a.get("DTSTART")[2])
                .compareTo(String.valueOf(b.get("DTSTART") == null ? "" : b.get("DTSTART")[2])));
        d.subtitle = events.size() + (events.size() == 1 ? " event" : " events");
        if (events.isEmpty()) return "<div class=\"card\">No events found in this calendar file.</div>";
        StringBuilder sb = new StringBuilder();
        for (Map<String, String[]> e : events) {
            sb.append("<div class=\"card\"><h3>").append(Html.esc(e.containsKey("SUMMARY") ? vvalue(e.get("SUMMARY")) : "(untitled)")).append("</h3>");
            if (e.containsKey("DTSTART")) sb.append(row("Starts", Html.esc(when(e.get("DTSTART")))));
            if (e.containsKey("DTEND")) sb.append(row("Ends", Html.esc(when(e.get("DTEND")))));
            if (e.containsKey("DUE")) sb.append(row("Due", Html.esc(when(e.get("DUE")))));
            if (e.containsKey("RRULE")) sb.append(row("Repeats", Html.esc(repeat(e.get("RRULE")[2]))));
            if (e.containsKey("LOCATION")) sb.append(row("Where", Html.esc(vvalue(e.get("LOCATION")))));
            if (e.containsKey("ORGANIZER")) sb.append(row("Organiser", Html.esc(e.get("ORGANIZER")[2].replaceFirst("(?i)^mailto:", ""))));
            if (e.containsKey("URL")) sb.append(row("Link", Html.esc(e.get("URL")[2])));
            if (e.containsKey("DESCRIPTION")) sb.append(row("Notes", Html.esc(vvalue(e.get("DESCRIPTION"))).replace("\n", "<br>")));
            sb.append("</div>");
        }
        return sb.toString();
    }

    private static String when(String[] p) {
        String v = p[2].trim();
        Matcher tz = Pattern.compile("(?i)TZID=([^;:]+)").matcher(p[3]);
        Matcher m = Pattern.compile("(\\d{4})(\\d{2})(\\d{2})(?:T(\\d{2})(\\d{2})(\\d{2})?(Z)?)?").matcher(v);
        if (!m.find()) return v;
        String s = m.group(1) + "-" + m.group(2) + "-" + m.group(3);
        if (m.group(4) != null) {
            s += " " + m.group(4) + ":" + m.group(5);
            if (m.group(7) != null) s += " UTC";
            else if (tz.find()) s += " (" + tz.group(1).replace("\"", "") + ")";
        } else s += " (all day)";
        return s;
    }

    private static String repeat(String rule) {
        Matcher f = Pattern.compile("FREQ=(\\w+)").matcher(rule);
        String freq = f.find() ? f.group(1).toLowerCase(Locale.ROOT) : "";
        Matcher i = Pattern.compile("INTERVAL=(\\d+)").matcher(rule);
        String every = i.find() && !i.group(1).equals("1") ? "every " + i.group(1) + " " : "";
        String base;
        switch (freq) {
            case "daily": base = every.isEmpty() ? "Daily" : every + "days"; break;
            case "weekly": base = every.isEmpty() ? "Weekly" : every + "weeks"; break;
            case "monthly": base = every.isEmpty() ? "Monthly" : every + "months"; break;
            case "yearly": base = every.isEmpty() ? "Yearly" : every + "years"; break;
            default: base = rule;
        }
        Matcher by = Pattern.compile("BYDAY=([\\w,]+)").matcher(rule);
        if (by.find()) base += " on " + by.group(1);
        Matcher until = Pattern.compile("UNTIL=(\\d{8})").matcher(rule);
        if (until.find()) base += " until " + until.group(1).replaceFirst("(\\d{4})(\\d{2})(\\d{2})", "$1-$2-$3");
        Matcher count = Pattern.compile("COUNT=(\\d+)").matcher(rule);
        if (count.find()) base += ", " + count.group(1) + " times";
        return base;
    }

    // ---------- Jupyter notebooks (.ipynb) ----------

    static String notebook(String text, Doc d) throws Exception {
        JSONObject nb = new JSONObject(text);
        JSONArray cells = nb.optJSONArray("cells");
        if (cells == null) {   // very old format: worksheets
            JSONArray ws = nb.optJSONArray("worksheets");
            cells = ws != null && ws.length() > 0 ? ws.getJSONObject(0).optJSONArray("cells") : new JSONArray();
        }
        String lang = nb.optJSONObject("metadata") != null && nb.getJSONObject("metadata").optJSONObject("kernelspec") != null
                ? nb.getJSONObject("metadata").getJSONObject("kernelspec").optString("display_name", "") : "";
        d.subtitle = "Notebook" + (lang.isEmpty() ? "" : " \u00b7 " + lang) + " \u00b7 " + cells.length() + " cells";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.length(); i++) {
            JSONObject c = cells.getJSONObject(i);
            String type = c.optString("cell_type");
            String src = joined(c.opt("source") != null ? c.opt("source") : c.opt("input"));
            if (type.equals("markdown")) {
                sb.append("<div class=\"nb md\">").append(Markdown.toHtml(src)).append("</div>");
            } else if (type.equals("code")) {
                Object count = c.opt("execution_count");
                sb.append("<div class=\"nb code\"><div class=\"muted\">In [").append(count == null || count == JSONObject.NULL ? " " : count)
                  .append("]</div><pre class=\"code\">").append(Html.esc(src)).append("</pre>");
                JSONArray outs = c.optJSONArray("outputs");
                if (outs != null) for (int k = 0; k < outs.length(); k++) sb.append(output(outs.getJSONObject(k)));
                sb.append("</div>");
            } else {
                sb.append("<div class=\"nb\"><pre>").append(Html.esc(src)).append("</pre></div>");
            }
        }
        return sb.toString();
    }

    private static String joined(Object o) {
        if (o instanceof JSONArray) {
            StringBuilder s = new StringBuilder();
            JSONArray a = (JSONArray) o;
            for (int i = 0; i < a.length(); i++) s.append(a.optString(i));
            return s.toString();
        }
        return o == null ? "" : o.toString();
    }

    private static String output(JSONObject o) {
        String t = o.optString("output_type");
        if (t.equals("stream")) return "<pre class=\"out\">" + Html.esc(joined(o.opt("text"))) + "</pre>";
        if (t.equals("error") || t.equals("pyerr")) {
            String tb = joined(o.opt("traceback")).replaceAll("\u001B\\[[;\\d]*m", "");
            if (tb.isEmpty()) tb = o.optString("ename") + ": " + o.optString("evalue");
            return "<pre class=\"out err\">" + Html.esc(tb) + "</pre>";
        }
        JSONObject data = o.optJSONObject("data");
        if (data == null) data = o;   // nbformat 3 keeps mime types on the output itself
        for (String img : new String[]{"image/png", "png", "image/jpeg", "jpeg"}) {
            if (data.has(img)) {
                String mime = img.contains("/") ? img : "image/" + img;
                return "<img class=\"out\" src=\"data:" + mime + ";base64," + joined(data.opt(img)).replaceAll("\\s", "") + "\" alt=\"\">";
            }
        }
        if (data.has("image/svg+xml")) return "<div class=\"out\">" + joined(data.opt("image/svg+xml")) + "</div>";
        if (data.has("text/html")) return "<div class=\"out html\">" + joined(data.opt("text/html")).replaceAll("(?is)<script.*?</script>", "") + "</div>";
        if (data.has("text/markdown")) return "<div class=\"out\">" + Markdown.toHtml(joined(data.opt("text/markdown"))) + "</div>";
        if (data.has("text/plain")) return "<pre class=\"out\">" + Html.esc(joined(data.opt("text/plain"))) + "</pre>";
        if (data.has("text")) return "<pre class=\"out\">" + Html.esc(joined(data.opt("text"))) + "</pre>";
        return "";
    }

    // ---------- SQLite databases ----------

    static boolean isSqlite(byte[] h) { return startsWith(h, "SQLite format 3\0"); }

    static String sqlite(File file, Doc d) {
        StringBuilder sb = new StringBuilder();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            List<String[]> tables = new ArrayList<>();
            try (Cursor c = db.rawQuery("SELECT name, type FROM sqlite_master WHERE type IN ('table','view') AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata' ORDER BY type, name", null)) {
                while (c.moveToNext()) tables.add(new String[]{c.getString(0), c.getString(1)});
            }
            d.subtitle = "Database \u00b7 " + tables.size() + (tables.size() == 1 ? " table" : " tables");
            if (tables.size() > 1) {
                sb.append("<nav class=\"tabs\">");
                for (int i = 0; i < tables.size(); i++) sb.append("<a href=\"#t").append(i).append("\">").append(Html.esc(tables.get(i)[0])).append("</a>");
                sb.append("</nav>");
            }
            for (int i = 0; i < tables.size(); i++) {
                String t = tables.get(i)[0];
                String q = "\"" + t.replace("\"", "\"\"") + "\"";
                long rows = -1;
                try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + q, null)) { if (c.moveToFirst()) rows = c.getLong(0); }
                catch (Exception ignored) { }
                sb.append("<h3 id=\"t").append(i).append("\">").append(Html.esc(t)).append(" <span class=\"muted\">")
                  .append(tables.get(i)[1].equals("view") ? "view \u00b7 " : "").append(rows >= 0 ? rows + " rows" : "").append("</span></h3>");
                try (Cursor c = db.rawQuery("SELECT * FROM " + q + " LIMIT 500", null)) {
                    sb.append("<div class=\"scroll\"><table class=\"sheet\"><tr>");
                    for (String col : c.getColumnNames()) sb.append("<th>").append(Html.esc(col)).append("</th>");
                    sb.append("</tr>");
                    while (c.moveToNext()) {
                        sb.append("<tr>");
                        for (int k = 0; k < c.getColumnCount(); k++) {
                            int type = c.getType(k);
                            String v;
                            boolean num = type == Cursor.FIELD_TYPE_INTEGER || type == Cursor.FIELD_TYPE_FLOAT;
                            if (type == Cursor.FIELD_TYPE_NULL) v = "<span class=\"muted\">NULL</span>";
                            else if (type == Cursor.FIELD_TYPE_BLOB) v = "<span class=\"muted\">[data, " + Html.size(c.getBlob(k).length) + "]</span>";
                            else {
                                String s = c.getString(k);
                                if (s.length() > 300) s = s.substring(0, 300) + "\u2026";
                                v = Html.esc(s);
                            }
                            sb.append(num ? "<td class=\"num\">" : "<td>").append(v).append("</td>");
                        }
                        sb.append("</tr>");
                    }
                    sb.append("</table></div>");
                    if (rows > 500) sb.append("<p class=\"muted\">Showing the first 500 rows.</p>");
                } catch (Exception e) {
                    sb.append("<p class=\"muted\">Couldn't read this table.</p>");
                }
            }
            if (tables.isEmpty()) sb.append("<div class=\"card\">This database has no tables.</div>");
        }
        return sb.toString();
    }

    // ---------- Android apps (.apk) ----------

    static boolean looksLikeApk(Map<String, byte[]> z) {
        return z.containsKey("AndroidManifest.xml") && z.containsKey("classes.dex");
    }

    static String apk(Context ctx, File file, Doc d) {
        PackageManager pm = ctx.getPackageManager();
        PackageInfo info = pm.getPackageArchiveInfo(file.getPath(), PackageManager.GET_PERMISSIONS);
        if (info == null || info.applicationInfo == null) return null;
        ApplicationInfo ai = info.applicationInfo;
        ai.sourceDir = file.getPath();
        ai.publicSourceDir = file.getPath();
        String label = String.valueOf(ai.loadLabel(pm));
        d.title = label;
        d.subtitle = "Android app";
        StringBuilder sb = new StringBuilder("<div class=\"card contact\">");
        try {
            Drawable icon = ai.loadIcon(pm);
            int px = 192;
            Bitmap bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            icon.setBounds(0, 0, px, px);
            icon.draw(canvas);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, png);
            d.res.put("appicon.png", png.toByteArray());
            sb.append("<img class=\"avatar\" src=\"").append(Html.resUrl("appicon.png")).append("\" alt=\"\">");
        } catch (Exception ignored) { }
        sb.append("<h3>").append(Html.esc(label)).append("</h3>")
          .append(row("Package", Html.esc(info.packageName)))
          .append(row("Version", Html.esc(String.valueOf(info.versionName)) + " (" + versionCode(info) + ")"))
          .append(row("Needs Android", sdkName(ai.minSdkVersion) + " or newer"))
          .append(row("Built for", sdkName(ai.targetSdkVersion)))
          .append(row("Size", Html.size(file.length())))
          .append("</div>");
        String[] perms = info.requestedPermissions;
        sb.append("<div class=\"card\"><b>Permissions it asks for</b>");
        if (perms == null || perms.length == 0) sb.append("<p>None.</p>");
        else {
            sb.append("<ul class=\"perms\">");
            List<String> list = new ArrayList<>();
            Collections.addAll(list, perms);
            Collections.sort(list);
            for (String p : list) {
                String nice = p.replaceFirst("^android\\.permission\\.", "").replace('_', ' ').toLowerCase(Locale.ROOT);
                sb.append("<li>").append(Html.esc(nice)).append(" <span class=\"muted\">").append(Html.esc(p)).append("</span></li>");
            }
            sb.append("</ul>");
        }
        sb.append("<p class=\"muted\">anyViewer only shows information about this app; it doesn't install it.</p></div>");
        return sb.toString();
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(PackageInfo info) {
        return android.os.Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static String sdkName(int sdk) {
        String[] v = {"", "1.0", "1.1", "1.5", "1.6", "2.0", "2.0.1", "2.1", "2.2", "2.3", "2.3.3", "3.0", "3.1", "3.2", "4.0",
                "4.0.3", "4.1", "4.2", "4.3", "4.4", "4.4W", "5.0", "5.1", "6", "7", "7.1", "8", "8.1", "9", "10", "11", "12",
                "12L", "13", "14", "15", "16"};
        return sdk > 0 && sdk < v.length ? "Android " + v[sdk] + " (API " + sdk + ")" : "API " + sdk;
    }

    // ---------- Certificates ----------

    static boolean looksLikeCert(byte[] h, String ext) {
        String s = new String(h, StandardCharsets.ISO_8859_1);
        return s.contains("-----BEGIN CERTIFICATE-----") || s.contains("-----BEGIN TRUSTED CERTIFICATE-----")
                || ext.equals("crt") || ext.equals("cer") || ext.equals("der") || ext.equals("pem");
    }

    static String certificates(byte[] data, Doc d) throws Exception {
        String text = new String(data, StandardCharsets.ISO_8859_1);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        Collection<? extends java.security.cert.Certificate> certs;
        if (text.contains("-----BEGIN")) {
            Matcher m = Pattern.compile("-----BEGIN (?:TRUSTED )?CERTIFICATE-----(.*?)-----END (?:TRUSTED )?CERTIFICATE-----", Pattern.DOTALL).matcher(text);
            List<java.security.cert.Certificate> list = new ArrayList<>();
            while (m.find()) list.add(cf.generateCertificate(new ByteArrayInputStream(Base64.getMimeDecoder().decode(m.group(1)))));
            certs = list;
        } else {
            certs = cf.generateCertificates(new ByteArrayInputStream(data));
        }
        StringBuilder sb = new StringBuilder();
        if (text.contains("PRIVATE KEY-----"))
            sb.append("<div class=\"card warn\">This file also contains a <b>private key</b>. anyViewer doesn't display it. Keep this file secret.</div>");
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        int n = 0;
        for (java.security.cert.Certificate c : certs) {
            if (!(c instanceof X509Certificate)) continue;
            X509Certificate x = (X509Certificate) c;
            n++;
            Date now = new Date();
            String status = now.before(x.getNotBefore()) ? "Not valid yet" : now.after(x.getNotAfter()) ? "Expired" : "Currently valid";
            sb.append("<div class=\"card\"><h3>").append(Html.esc(cn(x.getSubjectX500Principal().getName()))).append("</h3>")
              .append(row("Status", Html.esc(status)))
              .append(row("Issued to", Html.esc(x.getSubjectX500Principal().getName())))
              .append(row("Issued by", Html.esc(x.getIssuerX500Principal().getName())))
              .append(row("Valid from", Html.esc(f.format(x.getNotBefore()))))
              .append(row("Valid until", Html.esc(f.format(x.getNotAfter()))));
            try {
                Collection<List<?>> sans = x.getSubjectAlternativeNames();
                if (sans != null) {
                    List<String> names = new ArrayList<>();
                    for (List<?> s : sans) if (s.size() > 1) names.add(String.valueOf(s.get(1)));
                    if (!names.isEmpty()) sb.append(row("Also valid for", Html.esc(String.join(", ", names))));
                }
            } catch (Exception ignored) { }
            sb.append(row("Key", Html.esc(x.getPublicKey().getAlgorithm())))
              .append(row("Serial number", Html.esc(x.getSerialNumber().toString(16).toUpperCase(Locale.ROOT))))
              .append(row("SHA-256", "<code class=\"wrap\">" + hex(MessageDigest.getInstance("SHA-256").digest(x.getEncoded()), ":") + "</code>"))
              .append("</div>");
        }
        if (n == 0) throw new java.io.IOException("No certificates found in this file.");
        d.subtitle = n == 1 ? "Certificate" : n + " certificates";
        return sb.toString();
    }

    private static String cn(String dn) {
        Matcher m = Pattern.compile("CN=([^,]+)").matcher(dn);
        return m.find() ? m.group(1) : dn;
    }

    // ---------- RTF ----------

    static boolean isRtf(byte[] h) { return startsWith(h, "{\\rtf"); }

    /** Text with paragraphs, bold/italic/underline; skips fonts, colours, pictures and other metadata. */
    static String rtf(byte[] data) {
        String s = new String(data, StandardCharsets.ISO_8859_1);
        Charset cs = Charset.forName("windows-1252");
        Matcher cp = Pattern.compile("\\\\ansicpg(\\d+)").matcher(s);
        if (cp.find()) try { cs = Charset.forName(cp.group(1).equals("932") ? "windows-31j" : "windows-" + cp.group(1)); } catch (Exception ignored) { }

        StringBuilder out = new StringBuilder("<div class=\"doc\"><div class=\"p\">");
        ByteArrayOutputStream pending = new ByteArrayOutputStream();   // \'xx bytes, decoded together
        Deque<int[]> stack = new java.util.ArrayDeque<>();              // {skip, b, i, u, uc}
        int[] st = {0, 0, 0, 0, 1};
        int ucSkip = 0;
        final Charset charset = cs;
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '{') {
                flushBytes(pending, charset, out, st);
                stack.push(st.clone());
                i++;
                if (i + 1 < n && s.charAt(i) == '\\' && s.charAt(i + 1) == '*') st[0] = 1;
                continue;
            }
            if (c == '}') {
                flushBytes(pending, charset, out, st);
                int[] prev = stack.isEmpty() ? st : stack.pop();
                closeFmt(out, st, prev);
                st = prev;
                i++;
                continue;
            }
            if (c == '\\' && i + 1 < n) {
                char d = s.charAt(i + 1);
                if (d == '\'' && i + 3 < n) {
                    if (ucSkip > 0) { ucSkip--; i += 4; continue; }
                    try { if (st[0] == 0) pending.write(Integer.parseInt(s.substring(i + 2, i + 4), 16)); } catch (NumberFormatException ignored) { }
                    i += 4;
                    continue;
                }
                if (!Character.isLetter(d)) {
                    flushBytes(pending, charset, out, st);
                    if (st[0] == 0) {
                        if (d == '\\' || d == '{' || d == '}') out.append(Html.esc(String.valueOf(d)));
                        else if (d == '~') out.append("&nbsp;");
                        else if (d == '-') { /* optional hyphen */ }
                        else if (d == '\n' || d == '\r') newPara(out, st);
                    }
                    i += 2;
                    continue;
                }
                int j = i + 1;
                while (j < n && Character.isLetter(s.charAt(j))) j++;
                String word = s.substring(i + 1, j);
                int k = j;
                if (k < n && (s.charAt(k) == '-' || Character.isDigit(s.charAt(k)))) { k++; while (k < n && Character.isDigit(s.charAt(k))) k++; }
                String num = s.substring(j, k);
                if (k < n && s.charAt(k) == ' ') k++;
                i = k;
                int arg = num.isEmpty() ? -1 : safeInt(num);
                flushBytes(pending, charset, out, st);
                switch (word) {
                    case "fonttbl": case "colortbl": case "stylesheet": case "info": case "pict": case "header": case "footer":
                    case "headerl": case "headerr": case "footerl": case "footerr": case "listtable": case "listoverridetable":
                    case "themedata": case "colorschememapping": case "latentstyles": case "datastore": case "xmlnstbl":
                    case "rsidtbl": case "generator": case "object": case "fldinst": case "bkmkstart": case "bkmkend":
                        st[0] = 1; break;
                    case "par": case "sect": case "row": if (st[0] == 0) newPara(out, st); break;
                    case "line": if (st[0] == 0) out.append("<br>"); break;
                    case "tab": if (st[0] == 0) out.append("&emsp;"); break;
                    case "cell": if (st[0] == 0) out.append(" \u2502 "); break;
                    case "emdash": if (st[0] == 0) out.append("\u2014"); break;
                    case "endash": if (st[0] == 0) out.append("\u2013"); break;
                    case "bullet": if (st[0] == 0) out.append("\u2022"); break;
                    case "lquote": if (st[0] == 0) out.append("\u2018"); break;
                    case "rquote": if (st[0] == 0) out.append("\u2019"); break;
                    case "ldblquote": if (st[0] == 0) out.append("\u201c"); break;
                    case "rdblquote": if (st[0] == 0) out.append("\u201d"); break;
                    case "uc": st[4] = Math.max(0, arg); break;
                    case "u": if (st[0] == 0) out.appendCodePoint(symbolFix(arg < 0 ? arg + 65536 : arg)); ucSkip = st[4]; break;
                    case "b": setFmt(out, st, 1, arg != 0, "b"); break;
                    case "i": setFmt(out, st, 2, arg != 0, "i"); break;
                    case "ul": setFmt(out, st, 3, arg != 0, "u"); break;
                    case "ulnone": setFmt(out, st, 3, false, "u"); break;
                    case "plain": setFmt(out, st, 1, false, "b"); setFmt(out, st, 2, false, "i"); setFmt(out, st, 3, false, "u"); break;
                    default: break;
                }
                continue;
            }
            if (c == '\r' || c == '\n') { i++; continue; }
            if (ucSkip > 0) { ucSkip--; i++; continue; }
            if (st[0] == 0) pending.write(c);
            i++;
        }
        flushBytes(pending, charset, out, st);
        return out.append("</div></div>").toString().replace("<div class=\"p\"></div>", "<div class=\"p\">&nbsp;</div>");
    }

    /** Word stores Symbol-font characters (like list bullets) in a private range; map them to real ones. */
    private static int symbolFix(int cp) {
        if (cp < 0xF000 || cp > 0xF0FF) return cp;
        int c = cp - 0xF000;
        switch (c) {
            case 0xB7: case 0xA7: return 0x2022;   // bullet
            case 0xD8: return 0x27A2;              // arrow bullet
            case 0xFC: return 0x2713;              // check mark
            case 0x6F: case 0x71: return 0x25A0;   // square bullet
            default: return c >= 0x20 ? c : 0x2022;
        }
    }

    /** Ends the paragraph without letting bold/italic/underline tags cross it. */
    private static void newPara(StringBuilder out, int[] st) {
        String[] tags = {null, "b", "i", "u"};
        for (int k = 3; k >= 1; k--) if (st[k] == 1) out.append("</").append(tags[k]).append('>');
        out.append("</div><div class=\"p\">");
        for (int k = 1; k <= 3; k++) if (st[k] == 1) out.append('<').append(tags[k]).append('>');
    }

    private static void flushBytes(ByteArrayOutputStream pending, Charset cs, StringBuilder out, int[] st) {
        if (pending.size() == 0) return;
        if (st[0] == 0) out.append(Html.esc(new String(pending.toByteArray(), cs)));
        pending.reset();
    }

    private static void setFmt(StringBuilder out, int[] st, int idx, boolean on, String tag) {
        if (st[0] != 0) return;
        if (on && st[idx] == 0) { out.append('<').append(tag).append('>'); st[idx] = 1; }
        else if (!on && st[idx] == 1) { out.append("</").append(tag).append('>'); st[idx] = 0; }
    }

    private static void closeFmt(StringBuilder out, int[] cur, int[] prev) {
        if (cur[0] != 0) return;
        String[] tags = {null, "b", "i", "u"};
        for (int k = 3; k >= 1; k--) {
            if (cur[k] == 1 && prev[k] == 0) out.append("</").append(tags[k]).append('>');
            else if (cur[k] == 0 && prev[k] == 1) out.append('<').append(tags[k]).append('>');
        }
    }

    private static int safeInt(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; }
    }

    // ---------- Hex view ----------

    static String hex(byte[] data, long totalSize) {
        int n = Math.min(data.length, 64 * 1024);
        StringBuilder sb = new StringBuilder("<div class=\"card hex\"><pre>");
        for (int off = 0; off < n; off += 16) {
            sb.append(String.format(Locale.US, "%08x  ", off));
            StringBuilder ascii = new StringBuilder();
            for (int k = 0; k < 16; k++) {
                if (off + k < n) {
                    int b = data[off + k] & 0xff;
                    sb.append(String.format(Locale.US, "%02x ", b));
                    ascii.append(b >= 32 && b < 127 ? (char) b : '.');
                } else sb.append("   ");
                if (k == 7) sb.append(' ');
            }
            sb.append(' ').append(Html.esc(ascii.toString())).append('\n');
        }
        sb.append("</pre></div>");
        if (totalSize > n) sb.append("<p class=\"muted\">Showing the first 64 KB of ").append(Html.size(totalSize)).append(".</p>");
        return sb.toString();
    }

    // ---------- helpers ----------

    static String hex(byte[] b, String sep) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length; i++) {
            if (i > 0) s.append(sep);
            s.append(String.format(Locale.US, "%02X", b[i] & 0xff));
        }
        return s.toString();
    }

    static boolean startsWith(byte[] b, String prefix) {
        if (b.length < prefix.length()) return false;
        for (int i = 0; i < prefix.length(); i++) if (b[i] != (byte) prefix.charAt(i)) return false;
        return true;
    }

    private static int u16(byte[] b, int p) { return ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff); }
    private static long u32(byte[] b, int p) { return ((long) u16(b, p) << 16) | u16(b, p + 2); }

}
