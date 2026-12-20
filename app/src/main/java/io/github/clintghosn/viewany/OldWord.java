package io.github.clintghosn.viewany;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Word 97–2003 documents (.doc): text in reading order with headings, bold/italic/underline,
 * lists, tables and inline pictures. Layout (columns, floating shapes, headers) is not reproduced.
 */
final class OldWord {
    private OldWord() { }

    private static final Charset CP1252 = Charset.forName("windows-1252");

    private static final class Piece { int cp0, cp1, fc; boolean compressed; }
    private static final class Run { int fc0, fc1; byte[] prl; int istd; }

    private byte[] wd, table, data;
    private final List<Piece> pieces = new ArrayList<>();
    private final List<Run> papx = new ArrayList<>(), chpx = new ArrayList<>();
    private final Map<Integer, Integer> sti = new HashMap<>();   // style index -> built-in style id
    private final List<int[]> lfoToList = new ArrayList<>();       // ilfo-1 -> {list index}
    private final List<int[]> listNfc = new ArrayList<>();         // list index -> nfc per level
    private final List<Integer> lsids = new ArrayList<>();
    private int pictures;

    static String render(Cfb cfb, Doc d) throws IOException {
        byte[] wd = cfb.get("WordDocument");
        if (wd == null || wd.length < 0x200) throw new IOException("This Word file looks damaged.");
        int ident = Cfb.u16(wd, 0), nFib = Cfb.u16(wd, 2), flags = Cfb.u16(wd, 0x0A);
        if ((flags & 0x0100) != 0)
            throw new IOException("This document is password-protected. Protected Word files can't be opened yet.");
        if (ident != 0xA5EC || nFib < 101) return word95(wd, d);
        OldWord w = new OldWord();
        w.wd = wd;
        w.table = cfb.get((flags & 0x0200) != 0 ? "1Table" : "0Table");
        w.data = cfb.get("Data");
        if (w.table == null) throw new IOException("This Word file looks damaged.");
        return w.build(d);
    }

    private int fibRgLw, fcLcb, cbFcLcb;

    private int fc(int index) { return index < cbFcLcb ? Cfb.le32(wd, fcLcb + index * 8) : 0; }
    private int lcb(int index) { return index < cbFcLcb ? Cfb.le32(wd, fcLcb + index * 8 + 4) : 0; }

    private String build(Doc d) throws IOException {
        int csw = Cfb.u16(wd, 32);
        int cslwAt = 34 + csw * 2;
        int cslw = Cfb.u16(wd, cslwAt);
        fibRgLw = cslwAt + 2;
        int cbAt = fibRgLw + cslw * 4;
        cbFcLcb = Cfb.u16(wd, cbAt);
        fcLcb = cbAt + 2;
        int ccpText = Cfb.le32(wd, fibRgLw + 12);

        readPieces(fc(33), lcb(33));
        if (pieces.isEmpty()) {   // no piece table: one run of 8-bit text
            Piece p = new Piece();
            p.cp0 = 0; p.cp1 = ccpText; p.fc = Cfb.le32(wd, 0x18); p.compressed = true;
            pieces.add(p);
        }
        int maxCp = 0;
        for (Piece p : pieces) maxCp = Math.max(maxCp, p.cp1);
        ccpText = Math.max(0, Math.min(ccpText, Math.min(maxCp, 20_000_000)));
        readBte(fc(13), lcb(13), true);
        readBte(fc(12), lcb(12), false);
        readStyles(fc(1), lcb(1));
        try { readLists(fc(73), lcb(73), fc(74), lcb(74)); } catch (Exception ignored) { lfoToList.clear(); }

        StringBuilder text = new StringBuilder(Math.max(16, ccpText));
        int[] fcs = new int[Math.max(0, ccpText)];
        for (Piece p : pieces) {
            for (int cp = Math.max(0, p.cp0); cp < Math.min(p.cp1, ccpText); cp++) {
                int at = p.compressed ? p.fc + (cp - p.cp0) : p.fc + (cp - p.cp0) * 2;
                char c;
                if (p.compressed) c = at < wd.length ? (char) (wd[at] & 0xff) : ' ';
                else c = at + 1 < wd.length ? (char) Cfb.u16(wd, at) : ' ';
                if (p.compressed && c >= 0x80 && c < 0xA0) c = new String(new byte[]{(byte) c}, CP1252).charAt(0);
                while (text.length() < cp) { text.append(' '); }
                if (text.length() == cp) { text.append(c); fcs[cp] = at; }
            }
        }
        d.subtitle = "Word document";
        d.findable = true;
        return emit(text, fcs, d);
    }

    // ---------- Structure ----------

    private void readPieces(int fc, int lcb) {
        if (lcb <= 0 || fc < 0 || fc + lcb > table.length) return;
        int p = fc, end = fc + lcb;
        while (p < end) {
            int type = table[p] & 0xff;
            if (type == 1) { p += 3 + Cfb.u16(table, p + 1); continue; }
            if (type != 2) return;
            int len = Cfb.le32(table, p + 1);
            int start = p + 5;
            int n = (len - 4) / 12;
            for (int i = 0; i < n; i++) {
                Piece pc = new Piece();
                pc.cp0 = Cfb.le32(table, start + i * 4);
                pc.cp1 = Cfb.le32(table, start + (i + 1) * 4);
                int raw = Cfb.le32(table, start + (n + 1) * 4 + i * 8 + 2);
                pc.compressed = (raw & 0x40000000) != 0;
                pc.fc = pc.compressed ? (raw & 0x3FFFFFFF) / 2 : raw & 0x3FFFFFFF;
                pieces.add(pc);
            }
            return;
        }
    }

    private void readBte(int fc, int lcb, boolean para) {
        if (lcb <= 4 || fc < 0 || fc + lcb > table.length) return;
        int n = (lcb - 4) / 8;
        for (int i = 0; i < n; i++) {
            int pn = Cfb.le32(table, fc + (n + 1) * 4 + i * 4) & 0x3FFFFF;
            int page = pn * 512;
            if (page + 512 > wd.length) continue;
            int crun = wd[page + 511] & 0xff;
            for (int r = 0; r < crun; r++) {
                Run run = new Run();
                run.fc0 = Cfb.le32(wd, page + r * 4);
                run.fc1 = Cfb.le32(wd, page + (r + 1) * 4);
                if (para) {
                    int bOff = (wd[page + (crun + 1) * 4 + r * 13] & 0xff) * 2;
                    if (bOff > 0 && bOff < 511) {
                        int cb = wd[page + bOff] & 0xff, start, len;
                        if (cb != 0) { start = page + bOff + 1; len = 2 * cb - 1; }
                        else { start = page + bOff + 2; len = 2 * (wd[page + bOff + 1] & 0xff); }
                        if (len >= 2 && start + len <= page + 512) {
                            run.istd = Cfb.u16(wd, start);
                            run.prl = slice(wd, start + 2, len - 2);
                        }
                    }
                } else {
                    int off = (wd[page + (crun + 1) * 4 + r] & 0xff) * 2;
                    if (off > 0 && off < 511) {
                        int cb = wd[page + off] & 0xff;
                        if (page + off + 1 + cb <= page + 512) run.prl = slice(wd, page + off + 1, cb);
                    }
                }
                (para ? papx : chpx).add(run);
            }
        }
        (para ? papx : chpx).sort((a, b) -> Integer.compare(a.fc0, b.fc0));
    }

    private void readStyles(int fc, int lcb) {
        if (lcb <= 0 || fc < 0 || fc + lcb > table.length) return;
        int cbStshi = Cfb.u16(table, fc);
        int cstd = Cfb.u16(table, fc + 2);
        int p = fc + 2 + cbStshi, end = fc + lcb;
        for (int i = 0; i < cstd && p + 2 <= end; i++) {
            int cb = Cfb.u16(table, p);
            if (cb >= 2) sti.put(i, Cfb.u16(table, p + 2) & 0x0FFF);
            p += 2 + cb;
        }
    }

    private void readLists(int fcLst, int lcbLst, int fcLfo, int lcbLfo) {
        if (lcbLst <= 0 || lcbLfo <= 0 || fcLst + lcbLst > table.length || fcLfo + lcbLfo > table.length) return;
        int n = Math.min(Cfb.u16(table, fcLst), (lcbLst - 2) / 28);
        int p = fcLst + 2;
        boolean[] simple = new boolean[n];
        for (int i = 0; i < n; i++) {
            lsids.add(Cfb.le32(table, p));
            simple[i] = (table[p + 26] & 1) != 0;
            p += 28;
        }
        for (int i = 0; i < n; i++) {
            int levels = simple[i] ? 1 : 9;
            int[] nfc = new int[9];
            for (int l = 0; l < levels; l++) {
                nfc[l] = table[p + 4] & 0xff;
                int cbChpx = table[p + 24] & 0xff, cbPapx = table[p + 25] & 0xff;
                p += 28 + cbPapx + cbChpx;
                int cch = Cfb.u16(table, p);
                p += 2 + cch * 2;
            }
            for (int l = levels; l < 9; l++) nfc[l] = nfc[0];
            listNfc.add(nfc);
        }
        int lfoMac = Math.min(Cfb.le32(table, fcLfo), (lcbLfo - 4) / 16);
        for (int i = 0; i < lfoMac; i++) {
            int lsid = Cfb.le32(table, fcLfo + 4 + i * 16);
            lfoToList.add(new int[]{lsids.indexOf(lsid)});
        }
    }

    private static Run find(List<Run> runs, int fc) {
        int lo = 0, hi = runs.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Run r = runs.get(mid);
            if (fc < r.fc0) hi = mid - 1;
            else if (fc >= r.fc1) lo = mid + 1;
            else return r;
        }
        return null;
    }

    /** Calls back with each sprm code and the offset of its operand. */
    private interface SprmVisitor { void on(int sprm, byte[] b, int op); }

    private static void sprms(byte[] b, SprmVisitor v) {
        if (b == null) return;
        int p = 0;
        while (p + 2 <= b.length) {
            int sprm = Cfb.u16(b, p);
            int op = p + 2, len;
            switch (sprm >> 13) {
                case 0: case 1: len = 1; break;
                case 2: case 4: case 5: len = 2; break;
                case 3: len = 4; break;
                case 7: len = 3; break;
                default:
                    if (sprm == 0xD608 || sprm == 0xD606) { len = Cfb.u16(b, op) + 1; }
                    else if (sprm == 0xC615 && op < b.length && (b[op] & 0xff) == 255) { len = 1 + (b[op + 1] & 0xff) * 4 + 1; len += (op + len < b.length ? (b[op + len - 1] & 0xff) * 3 : 0); }
                    else { len = op < b.length ? 1 + (b[op] & 0xff) : 1; op += 0; }
            }
            if (op + len > b.length + 1) return;
            v.on(sprm, b, op);
            p = op + len;
        }
    }

    // ---------- Output ----------

    private static final class Para {
        boolean inTable, rowEnd; int heading; int ilfo = 0, ilvl;
    }

    private Para paraProps(int fc) {
        Para p = new Para();
        Run r = find(papx, fc);
        if (r == null) return p;
        Integer s = sti.get(r.istd);
        if (s != null && s >= 1 && s <= 9) p.heading = s;
        else if (s != null && s == 62) p.heading = 1;
        int[] itap = {0};
        sprms(r.prl, (sprm, b, op) -> {
            switch (sprm) {
                case 0x2416: p.inTable = b[op] != 0; break;
                case 0x2417: p.rowEnd = b[op] != 0; break;
                case 0x6649: itap[0] = Cfb.le32(b, op); break;
                case 0x244C: if (b[op] != 0) p.rowEnd = true; break;
                case 0x460B: p.ilfo = (short) Cfb.u16(b, op); break;
                case 0x260A: p.ilvl = b[op] & 0xff; break;
                default:
            }
        });
        if (itap[0] > 0) p.inTable = true;
        return p;
    }

    private static final int BOLD = 1, ITALIC = 2, UNDER = 4, HIDDEN = 8, STRIKE = 16, SUPER = 32, SUB = 64;

    private int charProps(int fc, int[] picOut) {
        Run r = find(chpx, fc);
        if (r == null) return 0;
        int[] f = {0};
        picOut[0] = -1;
        sprms(r.prl, (sprm, b, op) -> {
            int v = b[op] & 0xff;
            boolean on = v == 1 || v == 0x81;
            switch (sprm) {
                case 0x0835: if (on) f[0] |= BOLD; break;
                case 0x0836: if (on) f[0] |= ITALIC; break;
                case 0x0837: if (on) f[0] |= STRIKE; break;
                case 0x083C: if (on) f[0] |= HIDDEN; break;
                case 0x2A3E: if (v != 0) f[0] |= UNDER; break;
                case 0x2A48: if (v == 1) f[0] |= SUPER; else if (v == 2) f[0] |= SUB; break;
                case 0x6A03: picOut[0] = Cfb.le32(b, op); break;
                default:
            }
        });
        return f[0];
    }

    private String emit(CharSequence t, int[] fcs, Doc d) {
        StringBuilder sb = new StringBuilder("<div class=\"doc\">");
        int n = t.length();
        int start = 0;
        boolean inTable = false, rowOpen = false;
        StringBuilder cell = null;
        String listOpen = null;
        Map<Long, Integer> counters = new HashMap<>();
        int[] fieldStack = new int[64];
        int depth = 0;
        int[] pic = new int[1];

        while (start < n) {
            int end = start;
            while (end < n) {
                char c = t.charAt(end);
                if (c == '\r' || c == 0x07 || c == 0x0C) break;
                end++;
            }
            char term = end < n ? t.charAt(end) : '\r';
            Para pp = paraProps(fcs[Math.min(end, n - 1)]);

            // Paragraph content with character formatting.
            StringBuilder body = new StringBuilder();
            int cur = 0;
            for (int i = start; i < end; i++) {
                char c = t.charAt(i);
                if (c == 0x13) { if (depth < 64) fieldStack[depth] = 0; depth++; continue; }
                if (c == 0x14) { if (depth > 0 && depth <= 64) fieldStack[depth - 1] = 1; continue; }
                if (c == 0x15) { if (depth > 0) depth--; continue; }
                boolean hiddenByField = false;
                for (int k = 0; k < Math.min(depth, 64); k++) if (fieldStack[k] == 0) { hiddenByField = true; break; }
                if (hiddenByField) continue;
                int f = charProps(fcs[i], pic);
                if ((f & HIDDEN) != 0) continue;
                if (f != cur) { closeFmt(body, cur); openFmt(body, f); cur = f; }
                if (c == 0x01) { picture(body, pic[0], d); continue; }
                if (c == 0x0B) { body.append("<br>"); continue; }
                if (c == 0x1E) { body.append('-'); continue; }
                if (c == 0x09) { body.append("&emsp;"); continue; }
                if (c == 0xA0) { body.append("&nbsp;"); continue; }
                if (c < 0x20 || c == 0x1F) continue;
                if (c == '<') body.append("&lt;"); else if (c == '>') body.append("&gt;"); else if (c == '&') body.append("&amp;");
                else body.append(c);
            }
            closeFmt(body, cur);

            boolean tableCell = term == 0x07;
            if ((pp.inTable || tableCell) && !inTable) {
                if (listOpen != null) { sb.append("</").append(listOpen).append('>'); listOpen = null; }
                sb.append("<div class=\"scroll\"><table>");
                inTable = true;
            } else if (!pp.inTable && !tableCell && inTable) {
                if (rowOpen) sb.append("</tr>");
                sb.append("</table></div>");
                inTable = false; rowOpen = false; cell = null;
            }

            if (inTable) {
                if (tableCell && pp.rowEnd) {
                    if (rowOpen) sb.append("</tr>");
                    rowOpen = false;
                } else {
                    if (!rowOpen) { sb.append("<tr>"); rowOpen = true; }
                    if (cell == null) cell = new StringBuilder();
                    if (cell.length() > 0) cell.append("<br>");
                    cell.append(body);
                    if (tableCell) { sb.append("<td>").append(cell).append("</td>"); cell = null; }
                }
            } else {
                boolean list = pp.ilfo > 0 && pp.ilfo <= lfoToList.size();
                if (list) {
                    int li = lfoToList.get(pp.ilfo - 1)[0];
                    int lvl = Math.min(8, pp.ilvl);
                    int nfc = li >= 0 && li < listNfc.size() ? listNfc.get(li)[lvl] : 23;
                    String marker;
                    if (nfc == 23 || nfc == 255) marker = nfc == 23 ? "\u2022" : "";
                    else {
                        long key = ((long) li << 8) | lvl;
                        int num = counters.getOrDefault(key, 0) + 1;
                        counters.put(key, num);
                        for (int deeper = lvl + 1; deeper < 9; deeper++) counters.remove(((long) li << 8) | deeper);
                        marker = number(num, nfc) + ".";
                    }
                    sb.append("<div class=\"p li\" style=\"margin-left:").append(1.4 * (lvl + 1)).append("em\"><span class=\"mk\">")
                      .append(marker).append("</span> ").append(body).append("</div>");
                } else if (pp.heading > 0 && body.length() > 0) {
                    int h = Math.min(6, pp.heading);
                    sb.append("<h").append(h).append('>').append(body).append("</h").append(h).append('>');
                } else {
                    sb.append("<div class=\"p\">").append(body).append("</div>");
                }
                if (term == 0x0C) sb.append("<hr class=\"pagebreak\">");
            }
            start = end + 1;
        }
        if (inTable) { if (rowOpen) sb.append("</tr>"); sb.append("</table></div>"); }
        return sb.append("</div>").toString();
    }

    private static String number(int n, int nfc) {
        switch (nfc) {
            case 1: return roman(n).toUpperCase(java.util.Locale.ROOT);
            case 2: return roman(n);
            case 3: return letters(n).toUpperCase(java.util.Locale.ROOT);
            case 4: return letters(n);
            default: return Integer.toString(n);
        }
    }

    private static String letters(int n) {
        StringBuilder s = new StringBuilder();
        while (n > 0) { n--; s.insert(0, (char) ('a' + n % 26)); n /= 26; }
        return s.toString();
    }

    private static String roman(int n) {
        if (n <= 0 || n >= 4000) return Integer.toString(n);
        String[] r = {"m", "cm", "d", "cd", "c", "xc", "l", "xl", "x", "ix", "v", "iv", "i"};
        int[] v = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < v.length; i++) while (n >= v[i]) { s.append(r[i]); n -= v[i]; }
        return s.toString();
    }

    private static void openFmt(StringBuilder b, int f) {
        if ((f & BOLD) != 0) b.append("<b>");
        if ((f & ITALIC) != 0) b.append("<i>");
        if ((f & UNDER) != 0) b.append("<u>");
        if ((f & STRIKE) != 0) b.append("<s>");
        if ((f & SUPER) != 0) b.append("<sup>");
        if ((f & SUB) != 0) b.append("<sub>");
    }

    private static void closeFmt(StringBuilder b, int f) {
        if ((f & SUB) != 0) b.append("</sub>");
        if ((f & SUPER) != 0) b.append("</sup>");
        if ((f & STRIKE) != 0) b.append("</s>");
        if ((f & UNDER) != 0) b.append("</u>");
        if ((f & ITALIC) != 0) b.append("</i>");
        if ((f & BOLD) != 0) b.append("</b>");
    }

    /** An inline picture: the PICF block in the Data stream ends with the picture's own bytes. */
    private void picture(StringBuilder b, int at, Doc d) {
        if (data == null || at < 0 || at + 68 > data.length) return;
        int lcb = Cfb.le32(data, at);
        if (lcb <= 68 || at + lcb > data.length) return;
        int[] found = Blips.findImage(data, at + 68, at + lcb);
        if (found == null) return;
        String key = "pic/" + (pictures++) + (found[2] == 1 ? ".png" : ".jpg");
        d.res.put(key, slice(data, found[0], found[1] - found[0]));
        b.append("<img src=\"").append(Html.resUrl(key)).append("\" alt=\"\">");
    }

    /** Word 6 and Word 95: plain text only. */
    private static String word95(byte[] wd, Doc d) {
        int fcMin = Cfb.le32(wd, 0x18), fcMac = Cfb.le32(wd, 0x1C);
        if (fcMin < 0 || fcMac > wd.length || fcMac <= fcMin) { fcMin = 0x300; fcMac = wd.length; }
        String s = new String(wd, fcMin, fcMac - fcMin, CP1252);
        StringBuilder sb = new StringBuilder("<div class=\"doc\">");
        for (String para : s.split("[\r\u000c]")) {
            String clean = para.replaceAll("\u0013[^\u0014\u0015]*\u0014?", "").replaceAll("[\u0000-\u0008\u000e-\u001f]", "");
            sb.append("<div class=\"p\">").append(Html.esc(clean).replace("\u000b", "<br>")).append("</div>");
        }
        d.subtitle = "Word 95 document";
        d.findable = true;
        return sb.append("</div>").toString();
    }

    static byte[] slice(byte[] b, int off, int len) {
        byte[] o = new byte[Math.max(0, Math.min(len, b.length - off))];
        System.arraycopy(b, off, o, 0, o.length);
        return o;
    }
}
