package io.github.clintghosn.viewany;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** PowerPoint 97–2003 (.ppt): each slide's titles, text and pictures, in order. Slide layout is not reproduced. */
final class OldPowerPoint {
    private OldPowerPoint() { }

    private static final int CONTAINER = 0xF;
    private static final Charset CP1252 = Charset.forName("windows-1252");

    private byte[] s, pics;
    private final Map<Integer, Integer> persist = new HashMap<>();
    private final List<Integer> blipOffsets = new ArrayList<>();   // pib-1 -> offset in "Pictures" (or -1)
    private final List<byte[]> embeddedBlips = new ArrayList<>();
    private Doc doc;
    private int pictureCount;

    private static final class Text { int type; String text; }

    static String render(Cfb cfb, Doc d) throws IOException {
        OldPowerPoint p = new OldPowerPoint();
        p.s = cfb.get("PowerPoint Document");
        p.pics = cfb.get("Pictures");
        p.doc = d;
        byte[] cu = cfb.get("Current User");
        try {
            if (p.s == null) throw new IOException("This PowerPoint file looks damaged.");
            return p.build(cu);
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().contains("password")) throw e;
            // PowerPoint 95 and some converted files: fall back to the plain text copy stored alongside.
            byte[] t = cfb.get("Text_Content");
            if (t == null || t.length == 0) {
                if (cfb.get("PP40") != null)
                    throw new IOException("Presentations from PowerPoint 4 can't be opened.");
                throw e;
            }
            d.res.clear();
            d.subtitle = "Presentation \u00b7 text only";
            d.findable = true;
            StringBuilder sb = new StringBuilder("<div class=\"card\">");
            for (String para : new String(t, CP1252).split("\r")) {
                sb.append(para.trim().isEmpty() ? "<div class=\"p\"></div>" : "<div class=\"p\">" + Html.esc(para).replace("\u000b", "<br>") + "</div>");
            }
            return sb.append("</div>").toString();
        }
    }

    private int type(int at) { return Cfb.u16(s, at + 2); }
    private int inst(int at) { return Cfb.u16(s, at) >> 4; }
    private boolean container(int at) { return (Cfb.u16(s, at) & 0xF) == CONTAINER; }
    private int len(int at) { return Cfb.le32(s, at + 4); }
    private int end(int at) { long e = (long) at + 8 + (len(at) & 0xffffffffL); return (int) Math.min(e, s.length); }

    private String build(byte[] cu) throws IOException {
        int edit = cu != null && cu.length >= 20 ? Cfb.le32(cu, 16) : -1;
        int docRef = -1;
        java.util.HashSet<Integer> seen = new java.util.HashSet<>();
        while (edit > 0 && edit + 8 + 28 <= s.length && seen.add(edit) && type(edit) == 0x0FF5) {
            int a = edit + 8;
            if (docRef < 0) {
                docRef = Cfb.le32(s, a + 16);
                if (len(edit) >= 32 && Cfb.le32(s, a + 28) != 0)
                    throw new IOException("This presentation is password-protected. Protected PowerPoint files can't be opened yet.");
            }
            int dir = Cfb.le32(s, a + 12);
            if (dir > 0 && dir + 8 <= s.length && type(dir) == 0x1772) {
                int p = dir + 8, e = end(dir);
                while (p + 4 <= e) {
                    int h = Cfb.le32(s, p);
                    int id = h & 0xFFFFF, n = h >>> 20;
                    p += 4;
                    for (int i = 0; i < n && p + 4 <= e; i++, p += 4) persist.putIfAbsent(id + i, Cfb.le32(s, p));
                }
            }
            edit = Cfb.le32(s, a + 8);
        }
        Integer docAt = persist.get(docRef);
        if (docAt == null || docAt + 8 > s.length || type(docAt) != 0x03E8) docAt = scanFor(0x03E8);
        if (docAt == null) throw new IOException("This PowerPoint file looks damaged.");

        // Pictures used by shapes (the "blip store").
        int dgg = child(docAt, 0x040B);
        if (dgg >= 0) {
            int dc = child(dgg, 0xF000);
            int bstore = dc >= 0 ? child(dc, 0xF001) : -1;
            if (bstore >= 0) {
                for (int p = bstore + 8; p + 8 <= end(bstore); p = end(p)) {
                    if (type(p) != 0xF007) { blipOffsets.add(-1); embeddedBlips.add(null); continue; }
                    int a = p + 8;
                    blipOffsets.add(Cfb.le32(s, a + 28));
                    int cbName = s[a + 33] & 0xff;
                    int blipAt = a + 36 + cbName;
                    embeddedBlips.add(blipAt + 8 <= end(p) ? OldWord.slice(s, blipAt, end(p) - blipAt) : null);
                    if (end(p) <= p) break;
                }
            }
        }

        // The slide list: each slide's persist reference followed by its placeholder texts.
        List<Integer> slideRefs = new ArrayList<>();
        List<List<Text>> slideTexts = new ArrayList<>();
        for (int p = docAt + 8; p + 8 <= end(docAt); p = end(p)) {
            if (type(p) == 0x0FF0 && inst(p) == 0) {
                Text curText = null;
                for (int q = p + 8; q + 8 <= end(p); q = end(q)) {
                    int t = type(q);
                    if (t == 0x03F3) { slideRefs.add(Cfb.le32(s, q + 8)); slideTexts.add(new ArrayList<>()); curText = null; }
                    else if (t == 0x0F9F && !slideTexts.isEmpty()) {
                        curText = new Text();
                        curText.type = Cfb.le32(s, q + 8);
                        slideTexts.get(slideTexts.size() - 1).add(curText);
                    } else if ((t == 0x0FA0 || t == 0x0FA8) && curText != null) curText.text = text(q);
                    if (end(q) <= q) break;
                }
            }
            if (end(p) <= p) break;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < slideRefs.size(); i++) {
            sb.append("<div class=\"card slide\"><div class=\"muted\">Slide ").append(i + 1).append("</div>");
            StringBuilder body = new StringBuilder();
            Integer at = persist.get(slideRefs.get(i));
            boolean[] usedRefs = new boolean[slideTexts.get(i).size()];
            if (at != null && at + 8 <= s.length && type(at) == 0x03EE) walk(at, body, slideTexts.get(i), usedRefs, 0);
            for (int k = 0; k < usedRefs.length; k++)   // placeholder text the drawing didn't point to
                if (!usedRefs[k]) emit(body, slideTexts.get(i).get(k));
            sb.append(body.length() == 0 ? "<div class=\"p muted\">(no text)</div>" : body);
            sb.append("</div>");
        }
        if (slideRefs.isEmpty()) sb.append("<div class=\"card\">This presentation has no slides.</div>");
        doc.subtitle = slideRefs.size() + (slideRefs.size() == 1 ? " slide" : " slides");
        doc.findable = true;
        return sb.toString();
    }

    /** Shapes in drawing order: text boxes, references to placeholder text, and pictures. */
    private void walk(int at, StringBuilder out, List<Text> texts, boolean[] used, int depth) {
        if (depth > 40) return;
        int curType = 4;
        for (int p = at + 8; p + 8 <= end(at); p = end(p)) {
            int t = type(p);
            if (t == 0x0F9E) {
                int idx = Cfb.le32(s, p + 8);
                if (idx >= 0 && idx < texts.size() && !used[idx]) { used[idx] = true; emit(out, texts.get(idx)); }
            } else if (t == 0x0F9F) curType = Cfb.le32(s, p + 8);
            else if (t == 0x0FA0 || t == 0x0FA8) {
                Text x = new Text();
                x.type = curType;
                x.text = text(p);
                emit(out, x);
            } else if (t == 0xF00B) picture(p, out);
            else if (container(p)) walk(p, out, texts, used, depth + 1);
            if (end(p) <= p) break;
        }
    }

    private void emit(StringBuilder out, Text t) {
        if (t.text == null || t.text.trim().isEmpty()) return;
        boolean title = t.type == 0 || t.type == 6;
        for (String para : t.text.split("\r")) {
            if (para.trim().isEmpty()) continue;
            String h = Html.esc(para).replace("\u000b", "<br>");
            out.append(title ? "<h2>" : "<div class=\"p\">").append(h).append(title ? "</h2>" : "</div>");
        }
    }

    private void picture(int fopt, StringBuilder out) {
        int n = inst(fopt);
        for (int i = 0; i < n; i++) {
            int o = fopt + 8 + i * 6;
            if (o + 6 > end(fopt)) return;
            int opid = Cfb.u16(s, o);
            if ((opid & 0x3FFF) != 0x0104) continue;
            int pib = Cfb.le32(s, o + 2);
            if (pib < 1 || pib > blipOffsets.size()) return;
            Object[] img = null;
            int off = blipOffsets.get(pib - 1);
            if (pics != null && off >= 0 && off + 8 <= pics.length) img = Blips.read(pics, off);
            if (img == null && embeddedBlips.get(pib - 1) != null) img = Blips.read(embeddedBlips.get(pib - 1), 0);
            if (img == null) { out.append("<div class=\"p muted\">[picture]</div>"); return; }
            String key = "pic/" + (pictureCount++) + "." + img[0];
            doc.res.put(key, (byte[]) img[1]);
            out.append("<img src=\"").append(Html.resUrl(key)).append("\" alt=\"\">");
            return;
        }
    }

    private String text(int at) {
        int a = at + 8, n = end(at) - a;
        if (n <= 0) return "";
        return type(at) == 0x0FA0 ? new String(s, a, n & ~1, StandardCharsets.UTF_16LE) : new String(s, a, n, CP1252);
    }

    private int child(int at, int wanted) {
        for (int p = at + 8; p + 8 <= end(at); p = end(p)) {
            if (type(p) == wanted) return p;
            if (end(p) <= p) break;
        }
        return -1;
    }

    private Integer scanFor(int wanted) {
        for (int p = 0; p + 8 <= s.length; p = end(p)) {
            if (type(p) == wanted) return p;
            if (end(p) <= p) break;
        }
        return null;
    }
}
