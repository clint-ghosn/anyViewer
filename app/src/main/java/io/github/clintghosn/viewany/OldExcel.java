package io.github.clintghosn.viewany;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Excel 97–2003 (.xls, BIFF8) and Excel 5/95 (BIFF5) workbooks: every sheet's cell values, numbers formatted like Excel. */
final class OldExcel {
    private OldExcel() { }

    private static final class Sheet { String name; int offset; boolean show = true; final Grid grid = new Grid(); }

    static String render(Cfb cfb, Doc d) throws IOException {
        byte[] b = cfb.get("Workbook");
        if (b == null) b = cfb.get("Book");
        if (b == null) throw new IOException("This Excel file looks damaged.");

        List<Sheet> sheets = new ArrayList<>();
        Map<Integer, Sheet> byOffset = new HashMap<>();
        List<String> sst = new ArrayList<>();
        Map<Integer, String> formats = new HashMap<>();
        List<Integer> xfFormat = new ArrayList<>();
        int[] kinds = null;
        boolean biff8 = true, date1904 = false;
        Charset cp = Charset.forName("windows-1252");
        Sheet cur = null;
        int pendingRow = -1, pendingCol = -1, pendingXf = 0;

        int p = 0;
        while (p + 4 <= b.length) {
            int type = Cfb.u16(b, p), len = Cfb.u16(b, p + 2);
            int at = p + 4;
            if (at + len > b.length) break;
            int next = at + len;
            switch (type) {
                case 0x0809: {   // BOF
                    int ver = Cfb.u16(b, at);
                    if (p == 0) biff8 = ver == 0x0600;
                    Sheet s = byOffset.get(p);
                    if (s != null) cur = s;
                    break;
                }
                case 0x000A: cur = null; break;   // EOF
                case 0x002F: throw new IOException("This workbook is password-protected. Protected Excel files can't be opened yet.");
                case 0x0042: { // CODEPAGE
                    int c = Cfb.u16(b, at);
                    try { if (c != 1200) cp = Charset.forName(c == 1252 || c == 0x8001 ? "windows-1252" : c == 932 ? "windows-31j" : "cp" + c); }
                    catch (Exception ignored) { }
                    break;
                }
                case 0x0022: date1904 = Cfb.u16(b, at) == 1; break;
                case 0x0085: {   // BOUNDSHEET
                    Sheet s = new Sheet();
                    s.offset = Cfb.le32(b, at);
                    int hidden = b[at + 4] & 0x03, kind = b[at + 5] & 0xff;
                    s.show = hidden == 0 && kind == 0;
                    s.name = biff8 ? shortString(b, at + 6) : new String(b, at + 7, Math.min(b[at + 6] & 0xff, len - 7), cp);
                    sheets.add(s);
                    byOffset.put(s.offset, s);
                    break;
                }
                case 0x041E: {   // FORMAT
                    int id = Cfb.u16(b, at);
                    String code = biff8 ? unicode(b, at + 2, cp)
                        : new String(b, at + 3, Math.min(b[at + 2] & 0xff, len - 3), cp);
                    formats.put(id, code);
                    break;
                }
                case 0x00E0: xfFormat.add(Cfb.u16(b, at + 2)); kinds = null; break;   // XF
                case 0x00FC: {   // SST (and CONTINUE records after it)
                    List<int[]> segs = new ArrayList<>();
                    segs.add(new int[]{at, next});
                    int q = next;
                    while (q + 4 <= b.length && Cfb.u16(b, q) == 0x003C) {
                        int l = Cfb.u16(b, q + 2);
                        segs.add(new int[]{q + 4, Math.min(b.length, q + 4 + l)});
                        q += 4 + l;
                    }
                    readSst(b, segs, sst);
                    next = q;
                    break;
                }
                default:
                    if (cur == null) break;
                    if (kinds == null) kinds = kinds(xfFormat, formats);
                    int row = Cfb.u16(b, at) + 1, col = Cfb.u16(b, at + 2) + 1, xf = Cfb.u16(b, at + 4);
                    switch (type) {
                        case 0x00FD: {   // LABELSST
                            int i = Cfb.le32(b, at + 6);
                            if (i >= 0 && i < sst.size()) cur.grid.put(row, col, sst.get(i), false);
                            break;
                        }
                        case 0x0204: case 0x00D6:   // LABEL, RSTRING
                            cur.grid.put(row, col, biff8 ? unicode(b, at + 6, cp) : new String(b, at + 8, Math.min(Cfb.u16(b, at + 6), len - 8), cp), false);
                            break;
                        case 0x0203:   // NUMBER
                            num(cur.grid, row, col, Double.longBitsToDouble(Cfb.le64(b, at + 6)), xf, kinds, date1904);
                            break;
                        case 0x027E:   // RK
                            num(cur.grid, row, col, rk(Cfb.le32(b, at + 6)), xf, kinds, date1904);
                            break;
                        case 0x00BD: {   // MULRK
                            int n = (len - 6) / 6;
                            for (int i = 0; i < n; i++)
                                num(cur.grid, row, col + i, rk(Cfb.le32(b, at + 4 + i * 6 + 2)), Cfb.u16(b, at + 4 + i * 6), kinds, date1904);
                            break;
                        }
                        case 0x0006: {   // FORMULA: show the cached result
                            if ((b[at + 12] & 0xff) == 0xFF && (b[at + 13] & 0xff) == 0xFF) {
                                int t = b[at + 6] & 0xff;
                                if (t == 0) { pendingRow = row; pendingCol = col; pendingXf = xf; }
                                else if (t == 1) cur.grid.put(row, col, b[at + 8] != 0 ? "TRUE" : "FALSE", false);
                                else if (t == 2) cur.grid.put(row, col, error(b[at + 8] & 0xff), false);
                            } else {
                                num(cur.grid, row, col, Double.longBitsToDouble(Cfb.le64(b, at + 6)), xf, kinds, date1904);
                            }
                            break;
                        }
                        case 0x0207: {   // STRING (result of the formula before it)
                            if (pendingRow > 0) {
                                String s = biff8 ? unicode(b, at, cp) : new String(b, at + 2, Math.min(Cfb.u16(b, at), len - 2), cp);
                                cur.grid.put(pendingRow, pendingCol, s, false);
                            }
                            pendingRow = -1;
                            break;
                        }
                        case 0x0205: {   // BOOLERR
                            int v = b[at + 6] & 0xff;
                            cur.grid.put(row, col, b[at + 7] != 0 ? error(v) : v != 0 ? "TRUE" : "FALSE", false);
                            break;
                        }
                        default:
                    }
            }
            p = next;
        }

        List<Sheet> shown = new ArrayList<>();
        for (Sheet s : sheets) if (s.show) shown.add(s);
        if (shown.isEmpty() && !sheets.isEmpty()) shown.add(sheets.get(0));
        d.subtitle = (biff8 ? "" : "Excel 95 \u00b7 ") + shown.size() + (shown.size() == 1 ? " sheet" : " sheets");
        d.findable = true;
        StringBuilder sb = new StringBuilder();
        if (shown.size() > 1) {
            sb.append("<nav class=\"tabs\">");
            for (int i = 0; i < shown.size(); i++)
                sb.append("<a href=\"#s").append(i).append("\">").append(Html.esc(shown.get(i).name)).append("</a>");
            sb.append("</nav>");
        }
        for (int i = 0; i < shown.size(); i++) {
            sb.append("<h3 id=\"s").append(i).append("\">").append(Html.esc(shown.get(i).name)).append("</h3>");
            shown.get(i).grid.toHtml(sb, false);
        }
        if (shown.isEmpty()) sb.append("<div class=\"card\">This workbook has no sheets.</div>");
        return sb.toString();
    }

    private static int[] kinds(List<Integer> xf, Map<Integer, String> formats) {
        int[] k = new int[xf.size()];
        for (int i = 0; i < k.length; i++) k[i] = Office.classify(xf.get(i), formats.get(xf.get(i)));
        return k;
    }

    private static void num(Grid g, int row, int col, double v, int xf, int[] kinds, boolean date1904) {
        int kind = xf >= 0 && xf < kinds.length ? kinds[xf] : Office.K_NONE;
        if (date1904 && (kind == Office.K_DATE || kind == Office.K_DATETIME)) v += 1462;
        g.put(row, col, Office.number(Double.toString(v), kind), true);
    }

    private static double rk(int rk) {
        double v = (rk & 2) != 0 ? (double) (rk >> 2) : Double.longBitsToDouble(((long) (rk & 0xFFFFFFFC)) << 32);
        return (rk & 1) != 0 ? v / 100 : v;
    }

    private static String error(int code) {
        switch (code) {
            case 0x00: return "#NULL!";
            case 0x07: return "#DIV/0!";
            case 0x0F: return "#VALUE!";
            case 0x17: return "#REF!";
            case 0x1D: return "#NAME?";
            case 0x24: return "#NUM!";
            case 0x2A: return "#N/A";
            default: return "#ERR";
        }
    }

    /** ShortXLUnicodeString: 1-byte length, flags, characters. */
    private static String shortString(byte[] b, int at) {
        int cch = b[at] & 0xff;
        boolean wide = (b[at + 1] & 1) != 0;
        return chars(b, at + 2, cch, wide);
    }

    /** XLUnicodeString: 2-byte length, flags, characters. */
    private static String unicode(byte[] b, int at, Charset cp) {
        int cch = Cfb.u16(b, at);
        boolean wide = (b[at + 2] & 1) != 0;
        return chars(b, at + 3, cch, wide);
    }

    private static String chars(byte[] b, int at, int cch, boolean wide) {
        if (wide) return new String(b, at, Math.max(0, Math.min(cch * 2, b.length - at)), StandardCharsets.UTF_16LE);
        return new String(b, at, Math.max(0, Math.min(cch, b.length - at)), StandardCharsets.ISO_8859_1);
    }

    /** The shared string table; strings may be split across CONTINUE records. */
    private static void readSst(byte[] b, List<int[]> segs, List<String> out) {
        int[] pos = {0, segs.get(0)[0]};   // segment index, offset
        int unique = Cfb.le32(b, pos[1] + 4);
        pos[1] += 8;
        for (int i = 0; i < unique; i++) {
            if (!ensure(segs, pos, 3)) return;
            int cch = Cfb.u16(b, pos[1]);
            int flags = b[pos[1] + 2] & 0xff;
            pos[1] += 3;
            int runs = 0, ext = 0;
            if ((flags & 0x08) != 0) { if (!ensure(segs, pos, 2)) return; runs = Cfb.u16(b, pos[1]); pos[1] += 2; }
            if ((flags & 0x04) != 0) { if (!ensure(segs, pos, 4)) return; ext = Cfb.le32(b, pos[1]); pos[1] += 4; }
            boolean wide = (flags & 1) != 0;
            StringBuilder s = new StringBuilder(cch);
            while (s.length() < cch) {
                int end = segs.get(pos[0])[1];
                if (pos[1] >= end) {
                    if (pos[0] + 1 >= segs.size()) { out.add(s.toString()); return; }
                    pos[0]++;
                    pos[1] = segs.get(pos[0])[0];
                    wide = (b[pos[1]] & 1) != 0;   // a continued string restates its width
                    pos[1]++;
                    continue;
                }
                if (wide) { s.append((char) Cfb.u16(b, pos[1])); pos[1] += 2; }
                else { s.append((char) (b[pos[1]] & 0xff)); pos[1]++; }
            }
            out.add(s.toString());
            skip(segs, pos, runs * 4L + (ext & 0xffffffffL));
        }
    }

    private static boolean ensure(List<int[]> segs, int[] pos, int n) {
        while (pos[1] + n > segs.get(pos[0])[1] && pos[1] >= segs.get(pos[0])[1]) {
            if (pos[0] + 1 >= segs.size()) return false;
            pos[0]++;
            pos[1] = segs.get(pos[0])[0];
        }
        return pos[1] + n <= segs.get(pos[0])[1];
    }

    private static void skip(List<int[]> segs, int[] pos, long n) {
        while (n > 0) {
            int left = segs.get(pos[0])[1] - pos[1];
            if (n <= left) { pos[1] += (int) n; return; }
            n -= left;
            if (pos[0] + 1 >= segs.size()) { pos[1] = segs.get(pos[0])[1]; return; }
            pos[0]++;
            pos[1] = segs.get(pos[0])[0];
        }
    }
}
