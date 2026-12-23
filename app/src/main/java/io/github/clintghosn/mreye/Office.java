package io.github.clintghosn.mreye;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Read-only renderers for Office files. .docx/.xlsx/.pptx and .odt/.ods/.odp are ZIP files of
 * XML, so they can be read with Android's built-in XML parser, without any libraries.
 */
final class Office {
    private Office() { }

    /** Returns body HTML, or null if the ZIP isn't a known document type. */
    static String render(Map<String, byte[]> z, Doc d) throws Exception {
        String main = mainPart(z);
        if (main != null && z.containsKey(main)) {
            if (main.startsWith("word/")) return docx(z, main);
            if (main.startsWith("xl/")) return xlsx(z, main, d);
            if (main.startsWith("ppt/")) return pptx(z, main, d);
        }
        if (z.containsKey("content.xml")) {
            byte[] mt = z.get("mimetype");
            String mime = mt == null ? "" : new String(mt, StandardCharsets.US_ASCII).trim();
            return odf(z, mime);
        }
        if (z.containsKey("META-INF/container.xml")) {
            return "<div class=\"card\"><h2>E-book (EPUB)</h2><p>This e-book can't be shown yet.</p></div>";
        }
        return null;
    }

    // ---------- XML helpers ----------

    private static XmlPullParser parser(byte[] data) throws Exception {
        XmlPullParser p = Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        p.setInput(new ByteArrayInputStream(data), null);
        return p;
    }

    private static String attr(XmlPullParser p, String local) {
        for (int i = 0; i < p.getAttributeCount(); i++) {
            if (local.equals(p.getAttributeName(i))) return p.getAttributeValue(i);
        }
        return null;
    }

    /** r:id / r:embed style attributes (relationship namespace). */
    private static String relAttr(XmlPullParser p, String local) {
        for (int i = 0; i < p.getAttributeCount(); i++) {
            String ns = p.getAttributeNamespace(i);
            if (local.equals(p.getAttributeName(i)) && ns != null && ns.contains("relationships"))
                return p.getAttributeValue(i);
        }
        return null;
    }

    private static int intAttr(XmlPullParser p, String local, int def) {
        try { return Integer.parseInt(attr(p, local)); } catch (Exception e) { return def; }
    }

    /** Skips the element the parser is on; leaves the parser on its end tag. */
    private static void skip(XmlPullParser p) throws Exception {
        int depth = 1;
        while (depth > 0) {
            int ev = p.next();
            if (ev == XmlPullParser.START_TAG) depth++;
            else if (ev == XmlPullParser.END_TAG) depth--;
            else if (ev == XmlPullParser.END_DOCUMENT) return;
        }
    }

    private static boolean isOn(XmlPullParser p) {
        String v = attr(p, "val");
        return v == null || !(v.equals("0") || v.equals("false") || v.equals("off") || v.equals("none"));
    }

    private static String mainPart(Map<String, byte[]> z) throws Exception {
        byte[] rels = z.get("_rels/.rels");
        if (rels != null) {
            XmlPullParser p = parser(rels);
            for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                if (ev == XmlPullParser.START_TAG && "Relationship".equals(p.getName())) {
                    String type = attr(p, "Type");
                    if (type != null && type.endsWith("/officeDocument")) return resolve("", attr(p, "Target"));
                }
            }
        }
        for (String k : new String[]{"word/document.xml", "xl/workbook.xml", "ppt/presentation.xml"})
            if (z.containsKey(k)) return k;
        return null;
    }

    /** Relationship id -> resolved part path (or raw URL for external links). */
    private static Map<String, String> rels(Map<String, byte[]> z, String part) throws Exception {
        Map<String, String> out = new HashMap<>();
        int slash = part.lastIndexOf('/');
        String dir = slash < 0 ? "" : part.substring(0, slash + 1);
        byte[] data = z.get(dir + "_rels/" + part.substring(slash + 1) + ".rels");
        if (data == null) return out;
        XmlPullParser p = parser(data);
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG && "Relationship".equals(p.getName())) {
                String id = attr(p, "Id"), target = attr(p, "Target");
                if (id == null || target == null) continue;
                out.put(id, "External".equals(attr(p, "TargetMode")) ? target : resolve(dir, target));
            }
        }
        return out;
    }

    private static String resolve(String dir, String target) {
        if (target == null) return null;
        if (target.startsWith("/")) return target.substring(1);
        Deque<String> parts = new ArrayDeque<>();
        for (String s : (dir + target).split("/")) {
            if (s.isEmpty() || s.equals(".")) continue;
            if (s.equals("..")) { if (!parts.isEmpty()) parts.removeLast(); }
            else parts.addLast(s);
        }
        return String.join("/", parts);
    }

    private static void image(StringBuilder sb, Map<String, byte[]> z, String path) {
        if (path == null) return;
        if (z.containsKey(path) && Html.browserImage(path)) {
            sb.append("<img src=\"").append(Html.resUrl(path)).append("\" alt=\"\">");
        } else {
            sb.append("<span class=\"muted\">[picture]</span>");
        }
    }

    /** Bold/italic/etc. of the current text run. */
    private static final class Fmt {
        boolean b, i, u, s;
        String va;
        void reset() { b = i = u = s = false; va = null; }
        String wrap(String escaped) {
            if (escaped.isEmpty()) return escaped;
            String o = "", c = "";
            if (b) { o += "<b>"; c = "</b>" + c; }
            if (i) { o += "<i>"; c = "</i>" + c; }
            if (u) { o += "<u>"; c = "</u>" + c; }
            if (s) { o += "<s>"; c = "</s>" + c; }
            if ("superscript".equals(va)) { o += "<sup>"; c = "</sup>" + c; }
            if ("subscript".equals(va)) { o += "<sub>"; c = "</sub>" + c; }
            return o + escaped + c;
        }
    }

    // ---------- Word (.docx) ----------

    private static final class Para {
        int heading;          // 0 = normal
        String align;
        int list = -1;        // list level, -1 = not a list
        int num = -1;         // Word's numbering id; -1 = not given, 0 = numbering switched off
        String style;
        boolean counted;
        boolean opened;
        String close = "</div>";
    }

    private static final Pattern HEADING = Pattern.compile("heading\\s*(\\d)");

    private static Map<String, Integer> headingStyles(Map<String, byte[]> z, Map<String, String> rel) throws Exception {
        Map<String, Integer> out = new HashMap<>();
        String path = null;
        for (String t : rel.values()) if (t.endsWith("/styles.xml") || t.equals("styles.xml")) path = t;
        byte[] data = path == null ? null : z.get(path);
        if (data == null) return out;
        XmlPullParser p = parser(data);
        String id = null;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev != XmlPullParser.START_TAG) continue;
            String n = p.getName();
            if ("style".equals(n)) id = attr(p, "styleId");
            else if ("numPr".equals(n) && id != null) out.putIfAbsent(id, -1);
            else if ("name".equals(n) && id != null) {
                String name = String.valueOf(attr(p, "val")).toLowerCase(Locale.ROOT);
                if (name.equals("title")) out.put(id, 1);
                else if (name.startsWith("list bullet") || name.startsWith("list number")) out.put(id, -1);
                else {
                    Matcher m = HEADING.matcher(name);
                    if (m.matches()) out.put(id, Math.max(1, Math.min(6, Integer.parseInt(m.group(1)))));
                }
            }
        }
        return out;
    }

    /** Word's list numbering: numbering.xml plus the styles that carry a list of their own. */
    private static final class Numbering {
        private static final class Level { int start = 1; String fmt = "decimal", text = ""; }
        private final Map<Integer, Map<Integer, Level>> lists = new HashMap<>();
        private final Map<Integer, Integer> listOf = new HashMap<>();
        private final Map<Integer, Map<Integer, Integer>> restarts = new HashMap<>();
        private final Map<Integer, int[]> counters = new HashMap<>();
        private final java.util.Set<Integer> begun = new java.util.HashSet<>();
        private final Map<String, int[]> styleNum = new HashMap<>();       // style -> {numId, level}
        private final Map<String, String> basedOn = new HashMap<>();

        static Numbering read(Map<String, byte[]> z, Map<String, String> rel) {
            Numbering n = new Numbering();
            try {
                for (String path : rel.values()) {
                    byte[] data = z.get(path);
                    if (data == null) continue;
                    if (path.endsWith("numbering.xml")) n.numbering(parser(data));
                    else if (path.endsWith("styles.xml")) n.styles(parser(data));
                }
            } catch (Exception ignored) { }      // a damaged part only costs the numbers
            return n;
        }

        private void numbering(XmlPullParser p) throws Exception {
            Map<Integer, Level> list = null;
            Level lvl = null;
            int num = -1, over = -1;
            for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                if (ev == XmlPullParser.END_TAG && "lvl".equals(p.getName())) lvl = null;
                if (ev != XmlPullParser.START_TAG) continue;
                switch (p.getName()) {
                    case "abstractNum": lists.put(intAttr(p, "abstractNumId", -1), list = new HashMap<>()); num = -1; break;
                    case "num": num = intAttr(p, "numId", -1); list = null; break;
                    case "abstractNumId": if (num >= 0) listOf.put(num, intAttr(p, "val", -1)); break;
                    case "lvl": lvl = new Level(); if (list != null) list.put(intAttr(p, "ilvl", 0), lvl); break;
                    case "start": if (lvl != null) lvl.start = intAttr(p, "val", 1); break;
                    case "numFmt": if (lvl != null) lvl.fmt = String.valueOf(attr(p, "val")); break;
                    case "lvlText": if (lvl != null) { String s = attr(p, "val"); lvl.text = s == null ? "" : s; } break;
                    case "lvlOverride": over = intAttr(p, "ilvl", 0); break;
                    case "startOverride":
                        restarts.computeIfAbsent(num, k -> new HashMap<>()).put(over, intAttr(p, "val", 1)); break;
                    default: break;
                }
            }
        }

        private void styles(XmlPullParser p) throws Exception {
            String id = null;
            for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                if (ev != XmlPullParser.START_TAG) continue;
                String n = p.getName();
                if ("style".equals(n)) id = attr(p, "styleId");
                else if (id == null) continue;
                else if ("basedOn".equals(n)) basedOn.put(id, attr(p, "val"));
                else if ("numId".equals(n)) styleNum.computeIfAbsent(id, k -> new int[2])[0] = intAttr(p, "val", 0);
                else if ("ilvl".equals(n)) styleNum.computeIfAbsent(id, k -> new int[2])[1] = intAttr(p, "val", 0);
            }
        }

        /** Counts this paragraph and returns its marker ("3.", "b)", a bullet), or null if it has none. */
        String next(Para para) {
            int num = para.num, level = Math.max(0, para.list);
            if (num < 0) {
                String s = para.style;
                for (int guard = 0; s != null && guard < 12; guard++, s = basedOn.get(s)) {
                    int[] v = styleNum.get(s);
                    if (v != null) { num = v[0]; level = Math.max(level, v[1]); break; }
                }
            }
            if (num == 0) return null;
            Integer id = listOf.get(num);
            Map<Integer, Level> list = id == null ? null : lists.get(id);
            Level l = list == null ? null : list.get(level);
            if (l == null || level > 8) return para.list >= 0 ? "\u2022" : null;
            if (para.list < 0) para.list = level;
            if ("bullet".equals(l.fmt)) return "\u2022";
            int[] c = counters.get(id);
            if (c == null) { c = new int[9]; java.util.Arrays.fill(c, Integer.MIN_VALUE); counters.put(id, c); }
            if (begun.add(num) && restarts.containsKey(num))
                for (int k : restarts.get(num).keySet()) if (k >= 0 && k < 9) c[k] = restarts.get(num).get(k) - 1;
            for (int k = 0; k < level; k++) if (c[k] == Integer.MIN_VALUE) c[k] = start(list, k);
            c[level] = c[level] == Integer.MIN_VALUE ? l.start : c[level] + 1;
            for (int k = level + 1; k < 9; k++) c[k] = Integer.MIN_VALUE;
            String out = l.text;
            for (int k = 0; k <= level; k++) {
                Level lk = list.get(k);
                out = out.replace("%" + (k + 1), format(c[k], lk == null ? "decimal" : lk.fmt));
            }
            return out;
        }

        private static int start(Map<Integer, Level> list, int k) { Level l = list.get(k); return l == null ? 1 : l.start; }

        private static String format(int n, String fmt) {
            boolean upper = fmt.startsWith("upper");
            String s = String.valueOf(n);
            if ("none".equals(fmt)) return "";
            if ("decimalZero".equals(fmt)) return n >= 0 && n < 10 ? "0" + n : s;
            if (fmt.endsWith("Letter") && n > 0 && n <= 780) {       // a..z, then aa, bb
                StringBuilder b = new StringBuilder();
                for (int i = 0; i <= (n - 1) / 26; i++) b.append((char) ('a' + (n - 1) % 26));
                s = b.toString();
            } else if (fmt.endsWith("Roman") && n > 0 && n < 4000) {
                int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
                String[] r = {"m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < v.length; i++) while (n >= v[i]) { b.append(r[i]); n -= v[i]; }
                s = b.toString();
            }
            return upper ? s.toUpperCase(Locale.ROOT) : s;
        }
    }

    private static void openPara(StringBuilder sb, Deque<Para> paras, Numbering numbering) {
        Para p = paras.peek();
        if (p == null || p.opened) return;
        p.opened = true;
        p.counted = true;
        String marker = numbering.next(p);
        if (marker == null) p.list = -1;
        String style = "";
        if ("center".equals(p.align)) style += "text-align:center;";
        else if ("right".equals(p.align) || "end".equals(p.align)) style += "text-align:right;";
        else if ("both".equals(p.align) || "distribute".equals(p.align)) style += "text-align:justify;";
        if (p.list >= 0 && p.heading == 0) style += "margin-left:" + (1.2 + p.list * 1.5) + "em;";
        String st = style.isEmpty() ? "" : " style=\"" + style + "\"";
        if (p.heading > 0) {
            sb.append("<h").append(p.heading).append(st).append('>');
            p.close = "</h" + p.heading + ">";
        } else {
            sb.append("<div class=\"p\"").append(st).append('>');
        }
        if (marker != null && !marker.isEmpty()) sb.append(Html.esc(marker)).append(' ');
    }

    private static String docx(Map<String, byte[]> z, String main) throws Exception {
        Map<String, String> rel = rels(z, main);
        Map<String, Integer> headings = headingStyles(z, rel);
        Numbering numbering = Numbering.read(z, rel);
        XmlPullParser p = parser(z.get(main));
        StringBuilder sb = new StringBuilder("<div class=\"doc\">");
        Deque<Para> paras = new ArrayDeque<>();
        Deque<String> links = new ArrayDeque<>();
        Fmt f = new Fmt();
        boolean inPPr = false, inRPr = false;

        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                Para top = paras.peek();
                switch (p.getName()) {
                    case "Fallback": skip(p); break;            // duplicate of mc:Choice content
                    case "p": paras.push(new Para()); break;
                    case "pPr": inPPr = true; break;
                    case "pStyle": {
                        Integer h = headings.get(attr(p, "val"));
                        if (inPPr && top != null) top.style = attr(p, "val");
                        if (inPPr && top != null && h != null) {
                            if (h > 0) top.heading = h;
                            else if (top.list < 0) top.list = 0;
                        }
                        break;
                    }
                    case "jc": if (inPPr && top != null) top.align = attr(p, "val"); break;
                    case "numPr": if (inPPr && top != null && top.list < 0) top.list = 0; break;
                    case "numId": if (inPPr && top != null) top.num = intAttr(p, "val", 0); break;
                    case "ilvl": if (inPPr && top != null) top.list = Math.max(0, intAttr(p, "val", 0)); break;
                    case "r": f.reset(); break;
                    case "rPr": inRPr = true; break;
                    case "b": if (inRPr && !inPPr) f.b = isOn(p); break;
                    case "i": if (inRPr && !inPPr) f.i = isOn(p); break;
                    case "u": if (inRPr && !inPPr) f.u = isOn(p); break;
                    case "strike": case "dstrike": if (inRPr && !inPPr) f.s = isOn(p); break;
                    case "vertAlign": if (inRPr && !inPPr) f.va = attr(p, "val"); break;
                    case "t": {
                        if (inPPr) break;
                        String text = p.nextText();
                        openPara(sb, paras, numbering);
                        sb.append(f.wrap(Html.esc(text)));
                        break;
                    }
                    case "tab": if (!inPPr) { openPara(sb, paras, numbering); sb.append("&emsp;"); } break;
                    case "br": case "cr": if (!inPPr) { openPara(sb, paras, numbering); sb.append("<br>"); } break;
                    case "noBreakHyphen": if (!inPPr) sb.append("&#8209;"); break;
                    case "blip": openPara(sb, paras, numbering); image(sb, z, rel.get(relAttr(p, "embed"))); break;
                    case "imagedata": openPara(sb, paras, numbering); image(sb, z, rel.get(relAttr(p, "id"))); break;
                    case "hyperlink": {
                        openPara(sb, paras, numbering);
                        String id = relAttr(p, "id");
                        String url = id == null ? null : rel.get(id);
                        if (Html.webLink(url)) {
                            sb.append("<a href=\"").append(Html.esc(url)).append("\">");
                            links.push("</a>");
                        } else links.push("");
                        break;
                    }
                    case "tbl": sb.append("<table>"); break;
                    case "tr": sb.append("<tr>"); break;
                    case "tc": sb.append("<td>"); break;
                    default: break;
                }
            } else if (ev == XmlPullParser.END_TAG) {
                switch (p.getName()) {
                    case "pPr": inPPr = false; break;
                    case "rPr": inRPr = false; break;
                    case "p": {
                        Para para = paras.poll();
                        if (para == null) break;
                        if (!para.counted && para.num > 0) numbering.next(para);     // empty, but Word still counts it
                        if (!para.opened) sb.append("<div class=\"p\"></div>");
                        else sb.append(para.close);
                        break;
                    }
                    case "hyperlink": if (!links.isEmpty()) sb.append(links.pop()); break;
                    case "tbl": sb.append("</table>"); break;
                    case "tr": sb.append("</tr>"); break;
                    case "tc": sb.append("</td>"); break;
                    default: break;
                }
            }
        }
        return sb.append("</div>").toString();
    }

    // ---------- Excel (.xlsx) ----------

    static final int K_NONE = 0, K_DATE = 1, K_TIME = 2, K_DATETIME = 3, K_PERCENT = 4;

    private static String xlsx(Map<String, byte[]> z, String main, Doc d) throws Exception {
        Map<String, String> rel = rels(z, main);
        List<String[]> sheets = new ArrayList<>();
        XmlPullParser p = parser(z.get(main));
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG && "sheet".equals(p.getName())) {
                sheets.add(new String[]{attr(p, "name"), rel.get(relAttr(p, "id"))});
            }
        }
        String ssPath = null, stylesPath = null;
        for (String t : rel.values()) {
            if (t.endsWith("sharedStrings.xml")) ssPath = t;
            else if (t.endsWith("styles.xml")) stylesPath = t;
        }
        List<String> shared = sharedStrings(ssPath == null ? null : z.get(ssPath));
        int[] kinds = cellKinds(stylesPath == null ? null : z.get(stylesPath));

        d.subtitle = sheets.size() + (sheets.size() == 1 ? " sheet" : " sheets");
        StringBuilder sb = new StringBuilder();
        if (sheets.size() > 1) {
            sb.append("<nav class=\"tabs\">");
            for (int i = 0; i < sheets.size(); i++)
                sb.append("<a href=\"#s").append(i).append("\">").append(Html.esc(sheets.get(i)[0])).append("</a>");
            sb.append("</nav>");
        }
        for (int i = 0; i < sheets.size(); i++) {
            sb.append("<h3 id=\"s").append(i).append("\">").append(Html.esc(sheets.get(i)[0])).append("</h3>");
            byte[] data = sheets.get(i)[1] == null ? null : z.get(sheets.get(i)[1]);
            if (data == null) { sb.append("<p class=\"muted\">(nothing to show)</p>"); continue; }
            sheet(data, shared, kinds).toHtml(sb, false);
        }
        return sb.toString();
    }

    private static List<String> sharedStrings(byte[] data) throws Exception {
        List<String> out = new ArrayList<>();
        if (data == null) return out;
        XmlPullParser p = parser(data);
        StringBuilder cur = null;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                String n = p.getName();
                if ("si".equals(n)) cur = new StringBuilder();
                else if ("rPh".equals(n)) skip(p);             // Japanese furigana guides
                else if ("t".equals(n) && cur != null) cur.append(p.nextText());
            } else if (ev == XmlPullParser.END_TAG && "si".equals(p.getName()) && cur != null) {
                out.add(cur.toString());
                cur = null;
            }
        }
        return out;
    }

    private static int[] cellKinds(byte[] data) throws Exception {
        if (data == null) return new int[0];
        Map<Integer, String> fmts = new HashMap<>();
        List<Integer> xf = new ArrayList<>();
        boolean inCellXfs = false;
        XmlPullParser p = parser(data);
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                String n = p.getName();
                if ("numFmt".equals(n)) fmts.put(intAttr(p, "numFmtId", -1), attr(p, "formatCode"));
                else if ("cellXfs".equals(n)) inCellXfs = true;
                else if ("xf".equals(n) && inCellXfs) xf.add(intAttr(p, "numFmtId", 0));
            } else if (ev == XmlPullParser.END_TAG && "cellXfs".equals(p.getName())) inCellXfs = false;
        }
        int[] kinds = new int[xf.size()];
        for (int i = 0; i < kinds.length; i++) kinds[i] = classify(xf.get(i), fmts.get(xf.get(i)));
        return kinds;
    }

    static int classify(int id, String code) {
        if (code == null) {
            if (id >= 14 && id <= 17) return K_DATE;
            if ((id >= 18 && id <= 21) || (id >= 45 && id <= 47) || (id >= 32 && id <= 35) || id == 55 || id == 56) return K_TIME;
            if (id == 22) return K_DATETIME;
            if (id == 9 || id == 10) return K_PERCENT;
            if ((id >= 27 && id <= 31) || id == 36 || (id >= 50 && id <= 54) || id == 57 || id == 58) return K_DATE;
            return K_NONE;
        }
        String c = code.replaceAll("\"[^\"]*\"", "").replaceAll("\\[[^\\]]*\\]", "")
            .replaceAll("\\\\.", "").toLowerCase(Locale.ROOT);
        int semi = c.indexOf(';');
        if (semi > 0) c = c.substring(0, semi);   // the format for positive numbers decides
        if (c.contains("general") || c.contains("@")) return K_NONE;
        if (c.contains("%")) return K_PERCENT;
        if (c.contains("0") || c.contains("#") || c.contains("?")) return K_NONE;   // plain number formats
        boolean date = c.contains("y") || c.contains("d") || c.contains("g") || c.contains("e");
        boolean time = c.contains("h") || c.contains("s") || c.contains("am/pm");
        if (date && time) return K_DATETIME;
        if (date) return K_DATE;
        if (time) return K_TIME;
        return K_NONE;
    }

    private static Grid sheet(byte[] data, List<String> shared, int[] kinds) throws Exception {
        Grid g = new Grid();
        XmlPullParser p = parser(data);
        int row = 0, col = 0, style = 0;
        String type = null, value = null;
        StringBuilder inline = null;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                switch (p.getName()) {
                    case "row": {
                        int r = intAttr(p, "r", -1);
                        row = r > 0 ? r : row + 1;
                        col = 0;
                        break;
                    }
                    case "c": {
                        String ref = attr(p, "r");
                        int c = ref == null ? 0 : Grid.colIndex(ref);
                        col = c > 0 ? c : col + 1;
                        type = attr(p, "t");
                        style = intAttr(p, "s", 0);
                        value = null;
                        inline = null;
                        break;
                    }
                    case "v": value = p.nextText(); break;
                    case "is": inline = new StringBuilder(); break;
                    case "rPh": skip(p); break;
                    case "t": if (inline != null) inline.append(p.nextText()); break;
                    case "f": skip(p); break;   // formula text; the cached result is in <v>
                    default: break;
                }
            } else if (ev == XmlPullParser.END_TAG && "c".equals(p.getName())) {
                int kind = style >= 0 && style < kinds.length ? kinds[style] : K_NONE;
                if ("inlineStr".equals(type)) g.put(row, col, inline == null ? null : inline.toString(), false);
                else if (value == null) { /* empty */ }
                else if ("s".equals(type)) {
                    try { g.put(row, col, shared.get(Integer.parseInt(value.trim())), false); }
                    catch (Exception ignored) { }
                } else if ("str".equals(type) || "e".equals(type)) g.put(row, col, value, false);
                else if ("b".equals(type)) g.put(row, col, "1".equals(value.trim()) ? "TRUE" : "FALSE", false);
                else g.put(row, col, number(value, kind), true);
            }
        }
        return g;
    }

    static String number(String raw, int kind) {
        double v;
        try { v = Double.parseDouble(raw.trim()); } catch (Exception e) { return raw; }
        if (Double.isNaN(v) || Double.isInfinite(v)) return raw;
        switch (kind) {
            case K_PERCENT: return plain(v * 100) + "%";
            case K_DATE: case K_TIME: case K_DATETIME: {
                long days = (long) Math.floor(v);
                long secs = Math.round((v - days) * 86400);
                if (secs >= 86400) { days++; secs -= 86400; }
                String time = String.format(Locale.US, "%02d:%02d", secs / 3600, (secs / 60) % 60)
                    + (secs % 60 != 0 ? String.format(Locale.US, ":%02d", secs % 60) : "");
                if (kind == K_TIME) return time;
                String date;
                try { date = LocalDate.of(1899, 12, 30).plusDays(days).toString(); }
                catch (Exception e) { return plain(v); }
                return kind == K_DATETIME || secs > 0 ? date + " " + time : date;
            }
            default: return plain(v);
        }
    }

    private static String plain(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
        return new BigDecimal(v).round(new MathContext(12)).stripTrailingZeros().toPlainString();
    }

    // ---------- PowerPoint (.pptx) ----------

    private static String pptx(Map<String, byte[]> z, String main, Doc d) throws Exception {
        Map<String, String> rel = rels(z, main);
        List<String> slides = new ArrayList<>();
        XmlPullParser p = parser(z.get(main));
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG && "sldId".equals(p.getName())) {
                String path = rel.get(relAttr(p, "id"));
                if (path != null) slides.add(path);
            }
        }
        d.subtitle = slides.size() + (slides.size() == 1 ? " slide" : " slides");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < slides.size(); i++) {
            sb.append("<div class=\"card\"><div class=\"muted\">Slide ").append(i + 1).append("</div>");
            byte[] data = z.get(slides.get(i));
            if (data != null) slide(sb, z, slides.get(i), data);
            sb.append("</div>");
        }
        if (slides.isEmpty()) sb.append("<div class=\"card\">This presentation has no slides.</div>");
        return sb.toString();
    }

    private static void slide(StringBuilder sb, Map<String, byte[]> z, String path, byte[] data) throws Exception {
        Map<String, String> rel = rels(z, path);
        XmlPullParser p = parser(data);
        Fmt f = new Fmt();
        int paraStart = -1;
        boolean paraHasText = false;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                switch (p.getName()) {
                    case "Fallback": skip(p); break;
                    case "p": paraStart = sb.length(); paraHasText = false; sb.append("<div class=\"p\">"); break;
                    case "r": f.reset(); break;
                    case "rPr": {
                        f.b = "1".equals(attr(p, "b")) || "true".equals(attr(p, "b"));
                        f.i = "1".equals(attr(p, "i")) || "true".equals(attr(p, "i"));
                        String u = attr(p, "u");
                        f.u = u != null && !"none".equals(u);
                        break;
                    }
                    case "t": {
                        String text = p.nextText();
                        if (!text.isEmpty()) paraHasText = true;
                        sb.append(f.wrap(Html.esc(text)));
                        break;
                    }
                    case "br": sb.append("<br>"); break;
                    case "blip": image(sb, z, rel.get(relAttr(p, "embed"))); break;
                    case "tbl": sb.append("<table class=\"sheet\">"); break;
                    case "tr": sb.append("<tr>"); break;
                    case "tc": sb.append("<td>"); break;
                    default: break;
                }
            } else if (ev == XmlPullParser.END_TAG) {
                switch (p.getName()) {
                    case "p":
                        if (paraStart >= 0 && !paraHasText) sb.setLength(paraStart);
                        else sb.append("</div>");
                        paraStart = -1;
                        break;
                    case "tbl": sb.append("</table>"); break;
                    case "tr": sb.append("</tr>"); break;
                    case "tc": sb.append("</td>"); break;
                    default: break;
                }
            }
        }
    }

    // ---------- OpenDocument (.odt .ods .odp) ----------

    private static final class Frame {
        final String end; final int mark, repeat, kind;
        Frame(String end, int mark, int repeat, int kind) { this.end = end; this.mark = mark; this.repeat = repeat; this.kind = kind; }
    }
    private static final int F_OTHER = 0, F_ROW = 1, F_CELL = 2, F_PARA = 3;

    private static String odf(Map<String, byte[]> z, String mime) throws Exception {
        boolean sheet = mime.contains("spreadsheet");
        boolean pres = mime.contains("presentation");
        XmlPullParser p = parser(z.get("content.xml"));
        StringBuilder sb = new StringBuilder(sheet || pres ? "" : "<div class=\"doc\">");
        Deque<Frame> stack = new ArrayDeque<>();
        int slide = 0, inPara = 0;

        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                String n = p.getName();
                if (n.equals("annotation") || n.equals("tracked-changes") || n.equals("notes")
                        || n.equals("automatic-styles") || n.equals("font-face-decls")) {
                    skip(p);
                    continue;
                }
                int mark = sb.length();
                String open = "", end = "";
                int repeat = 1, kind = F_OTHER;
                switch (n) {
                    case "h": {
                        int l = Math.max(1, Math.min(6, intAttr(p, "outline-level", 1)));
                        open = "<h" + l + ">"; end = "</h" + l + ">"; kind = F_PARA;
                        break;
                    }
                    case "p": open = "<div class=\"p\">"; end = "</div>"; kind = F_PARA; break;
                    case "list": open = "<ul>"; end = "</ul>"; break;
                    case "list-item": open = "<li>"; end = "</li>"; break;
                    case "s": {
                        int c = Math.max(1, Math.min(200, intAttr(p, "c", 1)));
                        StringBuilder sp = new StringBuilder();
                        for (int i = 0; i < c; i++) sp.append("&nbsp;");
                        open = sp.toString();
                        break;
                    }
                    case "tab": open = "&emsp;"; break;
                    case "line-break": open = "<br>"; break;
                    case "a": {
                        String href = attr(p, "href");
                        if (Html.webLink(href)) { open = "<a href=\"" + Html.esc(href) + "\">"; end = "</a>"; }
                        break;
                    }
                    case "image": {
                        StringBuilder img = new StringBuilder();
                        image(img, z, resolve("", attr(p, "href")));
                        open = img.toString();
                        break;
                    }
                    case "page":
                        if (pres) {
                            slide++;
                            open = "<div class=\"card\"><div class=\"muted\">Slide " + slide + "</div>";
                            end = "</div>";
                        }
                        break;
                    case "table":
                        if (sheet) {
                            open = "<h3>" + Html.esc(attr(p, "name")) + "</h3><div class=\"scroll\"><table class=\"sheet\">";
                            end = "</table></div>";
                        } else { open = "<table>"; end = "</table>"; }
                        break;
                    case "table-row":
                        open = "<tr>"; end = "</tr>"; kind = F_ROW;
                        repeat = intAttr(p, "number-rows-repeated", 1);
                        break;
                    case "table-cell": case "covered-table-cell":
                        open = "<td>"; end = "</td>"; kind = F_CELL;
                        repeat = intAttr(p, "number-columns-repeated", 1);
                        break;
                    default: break;
                }
                sb.append(open);
                if (kind == F_PARA) inPara++;
                stack.push(new Frame(end, mark, repeat, kind));
            } else if (ev == XmlPullParser.TEXT) {
                if (inPara > 0) sb.append(Html.esc(p.getText()));
            } else if (ev == XmlPullParser.END_TAG) {
                Frame fr = stack.poll();
                if (fr == null) continue;
                sb.append(fr.end);
                if (fr.kind == F_PARA) inPara--;
                if (fr.kind == F_CELL && fr.repeat > 1) {
                    String cell = sb.substring(fr.mark);
                    int times = Math.min(fr.repeat, cell.equals("<td></td>") ? 64 : 256);
                    for (int i = 1; i < times; i++) sb.append(cell);
                } else if (fr.kind == F_ROW) {
                    String row = sb.substring(fr.mark);
                    while (row.endsWith("<td></td></tr>"))
                        row = row.substring(0, row.length() - "<td></td></tr>".length()) + "</tr>";
                    boolean empty = row.equals("<tr></tr>");
                    int times = empty ? Math.min(fr.repeat, 2) : Math.min(fr.repeat, 1000);
                    sb.setLength(fr.mark);
                    for (int i = 0; i < times; i++) sb.append(row);
                }
            }
        }
        if (!sheet && !pres) sb.append("</div>");
        return sb.toString();
    }
}
