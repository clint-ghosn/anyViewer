package io.github.clintghosn.viewany;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Outlook messages (.msg). The message is rewritten as a standard e-mail (MIME) and shown with the
 * e-mail view, so headers, HTML bodies, inline pictures and attachments all work the same way.
 * Attached Outlook messages become attached e-mails that open the same way.
 */
final class OutlookMsg {
    private OutlookMsg() { }

    static boolean looksLikeMsg(Cfb cfb) {
        for (String k : cfb.streams.keySet()) if (k.startsWith("__substg1.0_")) return true;
        return false;
    }

    static byte[] toEml(Cfb cfb) throws IOException {
        return build(cfb, "", 32);
    }

    private static final class Props {
        final Map<Integer, Long> fixed = new HashMap<>();
        Charset cs = Charset.forName("windows-1252");
    }

    private static Props props(Cfb cfb, String prefix, int headerLen) {
        Props p = new Props();
        byte[] b = cfb.get(prefix + "__properties_version1.0");
        if (b != null) {
            for (int o = headerLen; o + 16 <= b.length; o += 16) {
                int tag = Cfb.le32(b, o);
                p.fixed.put(tag, Cfb.le64(b, o + 8));
            }
        }
        Long cp = p.fixed.get(0x3FFD0003);
        if (cp == null) cp = p.fixed.get(0x3FDE0003);
        if (cp == null) {   // no code page stored: go by the message's language
            Long lcid = p.fixed.get(0x3FF10003);
            if (lcid != null) cp = codePageFor((int) (long) lcid);
        }
        if (cp != null) {
            try { p.cs = cp == 65001 ? StandardCharsets.UTF_8 : cp == 932 ? Charset.forName("windows-31j") : cp == 936 ? Charset.forName("GBK") : cp == 950 ? Charset.forName("Big5") : cp == 949 ? Charset.forName("x-windows-949") : Charset.forName("windows-" + cp); }
            catch (Exception ignored) {
                try { p.cs = Charset.forName("cp" + cp); } catch (Exception ignored2) { }
            }
        }
        return p;
    }

    private static Long codePageFor(int lcid) {
        switch (lcid & 0x3FF) {
            case 0x19: case 0x22: case 0x23: case 0x02: case 0x2F: return 1251L;   // Russian, Ukrainian, Belarusian, Bulgarian, Macedonian
            case 0x11: return 932L;    // Japanese
            case 0x04: return lcid == 0x0404 || lcid == 0x0C04 ? 950L : 936L;
            case 0x12: return 949L;    // Korean
            case 0x08: return 1253L;   // Greek
            case 0x1F: return 1254L;   // Turkish
            case 0x0D: return 1255L;   // Hebrew
            case 0x01: return 1256L;   // Arabic
            case 0x05: case 0x0E: case 0x15: case 0x1A: case 0x1B: case 0x24: return 1250L;   // Central Europe
            default: return null;
        }
    }

    private static String str(Cfb cfb, String prefix, int id, Props p) {
        String hex = String.format(Locale.ROOT, "%04X", id);
        byte[] w = cfb.get(prefix + "__substg1.0_" + hex + "001F");
        if (w != null) return trim(new String(w, StandardCharsets.UTF_16LE));
        byte[] a = cfb.get(prefix + "__substg1.0_" + hex + "001E");
        if (a != null) return trim(new String(a, p.cs));
        return null;
    }

    private static byte[] bin(Cfb cfb, String prefix, int id) {
        return cfb.get(prefix + "__substg1.0_" + String.format(Locale.ROOT, "%04X", id) + "0102");
    }

    private static String trim(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == 0) e--;
        return s.substring(0, e);
    }

    private static byte[] build(Cfb cfb, String prefix, int headerLen) throws IOException {
        Props p = props(cfb, prefix, headerLen);
        String subject = str(cfb, prefix, 0x0037, p);
        String fromName = str(cfb, prefix, 0x0C1A, p);
        String fromAddr = first(str(cfb, prefix, 0x5D01, p), str(cfb, prefix, 0x0C1F, p), str(cfb, prefix, 0x0065, p));
        String plain = str(cfb, prefix, 0x1000, p);
        byte[] htmlBytes = bin(cfb, prefix, 0x1013);
        String html = htmlBytes != null ? decodeHtml(htmlBytes, p) : str(cfb, prefix, 0x1013, p);
        if (html == null) {
            byte[] rtf = bin(cfb, prefix, 0x1009);
            if (rtf != null) {
                try {
                    byte[] raw = decompressRtf(rtf);
                    String s = new String(raw, StandardCharsets.ISO_8859_1);
                    if (s.contains("\\fromhtml")) html = deEncapsulate(raw);
                    else if (plain == null || plain.trim().isEmpty()) html = Formats.rtf(raw);
                } catch (Exception ignored) { }
            }
        }

        // Recipients.
        List<String> to = new ArrayList<>(), cc = new ArrayList<>();
        for (String st : cfb.storages) {
            if (!st.startsWith(prefix + "__recip_version1.0_#") || st.substring(prefix.length()).contains("/")) continue;
            String rp = st + "/";
            Props r = props(cfb, rp, 8);
            String name = str(cfb, rp, 0x3001, r);
            String addr = first(str(cfb, rp, 0x39FE, r), str(cfb, rp, 0x3003, r));
            Long type = r.fixed.get(0x0C150003);
            String who = address(name, addr);
            if (who.isEmpty()) continue;
            if (type != null && type == 2) cc.add(who); else if (type == null || type == 1) to.add(who);
        }
        String toLine = to.isEmpty() ? str(cfb, prefix, 0x0E04, p) : String.join(", ", to);
        String ccLine = cc.isEmpty() ? str(cfb, prefix, 0x0E03, p) : String.join(", ", cc);
        Long when = p.fixed.get(0x00390040);
        if (when == null) when = p.fixed.get(0x0E060040);

        String boundary = "=_anyviewer_" + Integer.toHexString(prefix.hashCode()) + "_" + System.nanoTime();
        StringBuilder h = new StringBuilder();
        h.append("MIME-Version: 1.0\r\n");
        if (subject != null) h.append("Subject: ").append(word(subject)).append("\r\n");
        String from = address(fromName, fromAddr);
        if (!from.isEmpty()) h.append("From: ").append(word(from)).append("\r\n");
        if (toLine != null && !toLine.isEmpty()) h.append("To: ").append(word(toLine)).append("\r\n");
        if (ccLine != null && !ccLine.isEmpty()) h.append("Cc: ").append(word(ccLine)).append("\r\n");
        if (when != null && when > 0) {
            long ms = when / 10000 - 11644473600000L;
            SimpleDateFormat f = new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.US);
            f.setTimeZone(TimeZone.getDefault());
            h.append("Date: ").append(f.format(new Date(ms))).append("\r\n");
        }
        h.append("Content-Type: multipart/mixed; boundary=\"").append(boundary).append("\"\r\n\r\n");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(h.toString().getBytes(StandardCharsets.UTF_8));
        if (plain != null) part(out, boundary, "text/plain; charset=utf-8", null, null, plain.getBytes(StandardCharsets.UTF_8));
        if (html != null) part(out, boundary, "text/html; charset=utf-8", null, null, html.getBytes(StandardCharsets.UTF_8));

        // Attachments.
        for (String st : cfb.storages) {
            if (!st.startsWith(prefix + "__attach_version1.0_#") || st.substring(prefix.length()).contains("/")) continue;
            String ap = st + "/";
            Props a = props(cfb, ap, 8);
            String name = first(str(cfb, ap, 0x3707, a), str(cfb, ap, 0x3704, a), str(cfb, ap, 0x3001, a));
            String mime = str(cfb, ap, 0x370E, a);
            String cid = str(cfb, ap, 0x3712, a);
            byte[] data = bin(cfb, ap, 0x3701);
            if (data == null && cfb.storages.contains(ap + "__substg1.0_3701000D")) {
                data = build(cfb, ap + "__substg1.0_3701000D/", 24);
                mime = "message/rfc822";
                String inner = str(cfb, ap + "__substg1.0_3701000D/", 0x0037, a);
                if (name == null) name = (inner == null || inner.isEmpty() ? "message" : inner.replaceAll("[\\\\/:*?\"<>|]", "_")) + ".eml";
                else if (!name.toLowerCase(Locale.ROOT).endsWith(".eml")) name = name.replaceAll("(?i)\\.msg$", "") + ".eml";
            }
            if (data == null) continue;
            if (name == null || name.isEmpty()) name = "attachment";
            if (mime == null || mime.isEmpty()) mime = Html.mimeFor(name);
            part(out, boundary, mime, name, cid, data);
        }
        out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    private static String decodeHtml(byte[] b, Props p) {
        String head = new String(b, 0, Math.min(b.length, 2048), StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("charset=[\"']?([a-z0-9_\\-]+)").matcher(head);
        if (m.find()) {
            try { return new String(b, Charset.forName(m.group(1))); } catch (Exception ignored) { }
        }
        return new String(b, p.cs);
    }

    private static void part(ByteArrayOutputStream out, String boundary, String type, String name, String cid, byte[] data) throws IOException {
        StringBuilder h = new StringBuilder("--").append(boundary).append("\r\nContent-Type: ").append(type);
        if (name != null) h.append("; name=\"").append(word(name)).append('"');
        h.append("\r\nContent-Transfer-Encoding: base64\r\n");
        if (name != null) h.append("Content-Disposition: ").append(cid != null && !cid.isEmpty() && type.startsWith("image/") ? "inline" : "attachment")
            .append("; filename=\"").append(word(name)).append("\"\r\n");
        if (cid != null && !cid.isEmpty()) h.append("Content-ID: <").append(cid).append(">\r\n");
        h.append("\r\n");
        out.write(h.toString().getBytes(StandardCharsets.UTF_8));
        out.write(Base64.getMimeEncoder().encode(data));
        out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
    }

    private static String word(String s) {
        boolean ascii = true;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 126 || s.charAt(i) < 32) { ascii = false; break; }
        if (ascii) return s;
        return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8)) + "?=";
    }

    private static String address(String name, String addr) {
        if (addr != null && !addr.contains("@")) addr = null;   // Exchange-internal addresses aren't useful here
        if (name != null && addr != null && !name.equals(addr)) return name.replace("\"", "") + " <" + addr + ">";
        if (addr != null) return addr;
        return name == null ? "" : name;
    }

    private static String first(String... v) {
        for (String s : v) if (s != null && !s.trim().isEmpty()) return s;
        return null;
    }

    // ---------- Compressed RTF (MS-OXRTFCP) ----------

    private static final String PREBUF = "{\\rtf1\\ansi\\mac\\deff0\\deftab720{\\fonttbl;}{\\f0\\fnil \\froman \\fswiss \\fmodern \\fscript "
        + "\\fdecor MS Sans SerifSymbolArialTimes New RomanCourier{\\colortbl\\red0\\green0\\blue0\r\n\\par \\pard\\plain\\f0\\fs20\\b\\i\\u\\tab\\tx";

    static byte[] decompressRtf(byte[] in) throws IOException {
        if (in.length < 16) throw new IOException("short");
        int compSize = Cfb.le32(in, 0), rawSize = Cfb.le32(in, 4), type = Cfb.le32(in, 8);
        if (type == 0x414C454D) return OldWord.slice(in, 16, Math.min(rawSize, in.length - 16));   // "MELA": stored
        if (type != 0x75465A4C) throw new IOException("unknown");                                    // "LZFu"
        byte[] dict = new byte[4096];
        byte[] pre = PREBUF.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(pre, 0, dict, 0, pre.length);
        int wp = pre.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(16, rawSize));
        int p = 16, end = Math.min(in.length, compSize + 4);
        while (p < end) {
            int ctrl = in[p++] & 0xff;
            for (int bit = 0; bit < 8 && p < end; bit++) {
                if ((ctrl & (1 << bit)) == 0) {
                    byte c = in[p++];
                    out.write(c);
                    dict[wp] = c;
                    wp = (wp + 1) & 4095;
                } else {
                    if (p + 1 >= end) return out.toByteArray();
                    int word = ((in[p] & 0xff) << 8) | (in[p + 1] & 0xff);
                    p += 2;
                    int off = word >> 4, len = (word & 0xF) + 2;
                    if (off == wp) return out.toByteArray();
                    for (int i = 0; i < len; i++) {
                        byte c = dict[(off + i) & 4095];
                        out.write(c);
                        dict[wp] = c;
                        wp = (wp + 1) & 4095;
                    }
                }
            }
        }
        return out.toByteArray();
    }

    // ---------- HTML wrapped in RTF (MS-OXRTFEX) ----------

    static String deEncapsulate(byte[] rtf) {
        Charset cs = Charset.forName("windows-1252");
        StringBuilder out = new StringBuilder();
        ByteArrayOutputStream pending = new ByteArrayOutputStream();
        java.util.ArrayDeque<int[]> stack = new java.util.ArrayDeque<>();   // {skip, suppress, tag}
        int skip = 0, suppress = 0, tag = 0, uc = 1;
        int i = 0, n = rtf.length;
        while (i < n) {
            int c = rtf[i] & 0xff;
            if (c == '{') {
                stack.push(new int[]{skip, suppress, tag});
                i++;
                if (i + 1 < n && rtf[i] == '\\' && rtf[i + 1] == '*') {
                    // A destination: keep only \htmltag ones.
                    int j = i + 2;
                    while (j < n && (rtf[j] == ' ' || rtf[j] == '\r' || rtf[j] == '\n')) j++;
                    if (j < n && rtf[j] == '\\' && startsWithAt(rtf, j + 1, "htmltag")) { tag = 1; i = j; }
                    else { skip = 1; i += 2; }
                }
                continue;
            }
            if (c == '}') {
                flush(pending, out, cs);
                if (!stack.isEmpty()) { int[] s = stack.pop(); skip = s[0]; suppress = s[1]; tag = s[2]; }
                i++;
                continue;
            }
            if (c == '\\') {
                if (i + 1 >= n) break;
                int d = rtf[i + 1] & 0xff;
                if (d == '\\' || d == '{' || d == '}') { emitChar(out, pending, cs, (char) d, skip, suppress, tag); i += 2; continue; }
                if (d == '\'') {
                    if (i + 3 < n) {
                        int v = Integer.parseInt(new String(rtf, i + 2, 2, StandardCharsets.US_ASCII), 16);
                        if (skip == 0 && (suppress == 0 || tag == 1)) pending.write(v);
                    }
                    i += 4;
                    continue;
                }
                int j = i + 1;
                while (j < n && Character.isLetter(rtf[j])) j++;
                String word = new String(rtf, i + 1, j - i - 1, StandardCharsets.US_ASCII);
                int k = j;
                if (k < n && (rtf[k] == '-' || Character.isDigit(rtf[k]))) { k++; while (k < n && Character.isDigit(rtf[k])) k++; }
                String param = new String(rtf, j, k - j, StandardCharsets.US_ASCII);
                if (k < n && rtf[k] == ' ') k++;
                i = k;
                if (word.isEmpty()) { i = j + 1; continue; }   // control symbol like \~ or \-
                switch (word) {
                    case "htmlrtf": suppress = "0".equals(param) ? 0 : 1; break;
                    case "htmltag": tag = 1; break;
                    case "ansicpg":
                        try { cs = Charset.forName(param.equals("932") ? "windows-31j" : "windows-" + param); } catch (Exception ignored) { }
                        break;
                    case "fonttbl": case "colortbl": case "stylesheet": case "info": case "pict": skip = 1; break;
                    case "par": case "line": emitChar(out, pending, cs, '\n', skip, suppress, tag); break;
                    case "tab": emitChar(out, pending, cs, '\t', skip, suppress, tag); break;
                    case "uc": try { uc = Integer.parseInt(param); } catch (Exception ignored) { } break;
                    case "u": {
                        try {
                            int v = Integer.parseInt(param);
                            emitChar(out, pending, cs, (char) (v < 0 ? v + 65536 : v), skip, suppress, tag);
                        } catch (Exception ignored) { }
                        for (int s = 0; s < uc && i < n; s++) {   // skip the fallback character(s)
                            if (rtf[i] == '\\' && i + 1 < n && rtf[i + 1] == '\'') i += 4; else i++;
                        }
                        break;
                    }
                    default:
                }
                continue;
            }
            if (c == '\r' || c == '\n') { i++; continue; }
            if (skip == 0 && (suppress == 0 || tag == 1)) pending.write(c);
            i++;
        }
        flush(pending, out, cs);
        return out.toString();
    }

    private static void emitChar(StringBuilder out, ByteArrayOutputStream pending, Charset cs, char ch, int skip, int suppress, int tag) {
        if (skip != 0 || (suppress != 0 && tag == 0)) return;
        flush(pending, out, cs);
        out.append(ch);
    }

    private static void flush(ByteArrayOutputStream pending, StringBuilder out, Charset cs) {
        if (pending.size() == 0) return;
        out.append(new String(pending.toByteArray(), cs));
        pending.reset();
    }

    private static boolean startsWithAt(byte[] b, int at, String s) {
        if (at + s.length() > b.length) return false;
        for (int i = 0; i < s.length(); i++) if (b[at + i] != s.charAt(i)) return false;
        return true;
    }
}
