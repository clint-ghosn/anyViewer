package io.github.clintghosn.viewany;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Saved emails (.eml): headers, the message body, inline pictures and attachments you can open. */
final class Mail {
    private Mail() { }

    /** Looks like an email: starts with typical header lines. */
    static boolean looksLikeEmail(byte[] head) {
        String s = new String(head, StandardCharsets.ISO_8859_1);
        int n = 0;
        for (String h : new String[]{"\nFrom:", "\nTo:", "\nSubject:", "\nDate:", "\nMessage-ID:", "\nMIME-Version:", "\nReceived:"})
            if (("\n" + s).contains(h) || ("\n" + s).toLowerCase(Locale.ROOT).contains(h.toLowerCase(Locale.ROOT))) n++;
        return n >= 3;
    }

    static final class Part {
        Map<String, String> headers = new LinkedHashMap<>();   // lower-case names
        byte[] body;
        List<Part> children = new ArrayList<>();
        String type() { return value(headers.get("content-type"), "text/plain").toLowerCase(Locale.ROOT); }
        String param(String header, String name) { return Mail.param(headers.get(header), name); }
    }

    static Part parse(byte[] raw) {
        Part p = new Part();
        int bodyStart = headerEnd(raw);
        String head = new String(raw, 0, Math.max(0, bodyStart), StandardCharsets.ISO_8859_1);
        String current = null;
        for (String line : head.split("\r?\n")) {
            if (line.isEmpty()) continue;
            if ((line.startsWith(" ") || line.startsWith("\t")) && current != null) {
                p.headers.put(current, p.headers.get(current) + " " + line.trim());
                continue;
            }
            int c = line.indexOf(':');
            if (c <= 0) continue;
            current = line.substring(0, c).trim().toLowerCase(Locale.ROOT);
            if (!p.headers.containsKey(current)) p.headers.put(current, line.substring(c + 1).trim());
        }
        int start = Math.min(raw.length, bodyStart + (bodyStart + 1 < raw.length && raw[bodyStart] == '\r' ? 4 : 2));
        if (bodyStart >= raw.length) start = raw.length;
        byte[] body = new byte[raw.length - start];
        System.arraycopy(raw, start, body, 0, body.length);
        String type = p.type();
        String boundary = p.param("content-type", "boundary");
        if (type.startsWith("multipart/") && boundary != null) {
            for (byte[] piece : split(body, ("--" + boundary).getBytes(StandardCharsets.ISO_8859_1))) p.children.add(parse(piece));
        } else if (type.equals("message/rfc822")) {
            p.body = decodeTransfer(body, p.headers.get("content-transfer-encoding"));
            p.children.add(parse(p.body));
        } else {
            p.body = decodeTransfer(body, p.headers.get("content-transfer-encoding"));
        }
        return p;
    }

    private static int headerEnd(byte[] b) {
        for (int i = 0; i + 1 < b.length; i++) {
            if (b[i] == '\n' && b[i + 1] == '\n') return i;
            if (i + 3 < b.length && b[i] == '\r' && b[i + 1] == '\n' && b[i + 2] == '\r' && b[i + 3] == '\n') return i;
        }
        return b.length;
    }

    private static List<byte[]> split(byte[] body, byte[] delim) {
        List<byte[]> parts = new ArrayList<>();
        List<Integer> marks = new ArrayList<>();
        for (int i = 0; i + delim.length <= body.length; i++) {
            if ((i == 0 || body[i - 1] == '\n') && match(body, i, delim)) marks.add(i);
        }
        for (int k = 0; k + 1 < marks.size(); k++) {
            int s = marks.get(k) + delim.length;
            while (s < body.length && body[s] != '\n') s++;    // rest of the boundary line
            s++;
            int e = marks.get(k + 1);
            if (e > 0 && body[e - 1] == '\n') e--;
            if (e > 0 && body[e - 1] == '\r') e--;
            if (s < e) {
                byte[] piece = new byte[e - s];
                System.arraycopy(body, s, piece, 0, piece.length);
                parts.add(piece);
            }
        }
        return parts;
    }

    private static boolean match(byte[] b, int at, byte[] d) {
        for (int i = 0; i < d.length; i++) if (b[at + i] != d[i]) return false;
        return true;
    }

    static byte[] decodeTransfer(byte[] body, String enc) {
        String e = enc == null ? "" : enc.trim().toLowerCase(Locale.ROOT);
        if (e.equals("base64")) {
            try { return Base64.getMimeDecoder().decode(body); } catch (IllegalArgumentException ex) { return body; }
        }
        if (e.equals("quoted-printable")) return quotedPrintable(body, false);
        return body;
    }

    static byte[] quotedPrintable(byte[] in, boolean underscoreIsSpace) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length);
        for (int i = 0; i < in.length; i++) {
            byte b = in[i];
            if (b == '=' && i + 1 < in.length) {
                if (in[i + 1] == '\n') { i++; continue; }
                if (in[i + 1] == '\r' && i + 2 < in.length && in[i + 2] == '\n') { i += 2; continue; }
                if (i + 2 < in.length) {
                    int h = Character.digit(in[i + 1], 16), l = Character.digit(in[i + 2], 16);
                    if (h >= 0 && l >= 0) { out.write(h * 16 + l); i += 2; continue; }
                }
            }
            out.write(underscoreIsSpace && b == '_' ? ' ' : b);
        }
        return out.toByteArray();
    }

    private static Charset charset(String name) {
        try { return name == null ? StandardCharsets.UTF_8 : Charset.forName(name.trim().replace("\"", "")); }
        catch (Exception e) { return StandardCharsets.UTF_8; }
    }

    private static final Pattern ENCODED_WORD = Pattern.compile("=\\?([^?]+)\\?([bBqQ])\\?([^?]*)\\?=");

    /** Decodes header text such as =?UTF-8?B?...?= and =?ISO-2022-JP?B?...?=. */
    static String header(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("\\?=\\s+=\\?", "?==?");    // adjacent encoded words join without the space
        Matcher m = ENCODED_WORD.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            byte[] bytes;
            try {
                bytes = m.group(2).equalsIgnoreCase("B") ? Base64.getMimeDecoder().decode(m.group(3))
                        : quotedPrintable(m.group(3).getBytes(StandardCharsets.ISO_8859_1), true);
            } catch (Exception e) { bytes = m.group(3).getBytes(StandardCharsets.ISO_8859_1); }
            m.appendReplacement(sb, Matcher.quoteReplacement(new String(bytes, charset(m.group(1)))));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String value(String header, String def) {
        if (header == null) return def;
        int semi = header.indexOf(';');
        return (semi >= 0 ? header.substring(0, semi) : header).trim();
    }

    static String param(String header, String name) {
        if (header == null) return null;
        // RFC 2231 extended form: name*=charset''value or split name*0*=...
        Matcher ext = Pattern.compile("(?i)" + name + "\\*(?:0\\*)?=\\s*([^';]*)'[^']*'([^;]+)").matcher(header);
        if (ext.find()) {
            StringBuilder all = new StringBuilder(ext.group(2).trim());
            Matcher more = Pattern.compile("(?i)" + name + "\\*([1-9]\\d*)\\*?=\\s*\"?([^\";]+)\"?").matcher(header);
            while (more.find()) all.append(more.group(2).trim());
            try {
                return java.net.URLDecoder.decode(all.toString().replace("+", "%2B"), charset(ext.group(1)).name());
            } catch (Exception e) { return all.toString(); }
        }
        Matcher m = Pattern.compile("(?i)(?:^|;)\\s*" + name + "\\s*=\\s*(\"([^\"]*)\"|[^;\\s]+)").matcher(header);
        if (!m.find()) return null;
        return header(m.group(2) != null ? m.group(2) : m.group(1));
    }

    private static String text(Part p) {
        return new String(p.body == null ? new byte[0] : p.body, charset(p.param("content-type", "charset")));
    }

    // ---------- Rendering ----------

    static String render(byte[] raw, Doc d) {
        Part root = parse(raw);
        String subject = header(root.headers.get("subject"));
        d.title = subject.isEmpty() ? "(no subject)" : subject;
        d.subtitle = header(root.headers.get("from"));

        List<Part> leaves = new ArrayList<>();
        flatten(root, leaves);
        Part html = null, plain = null;
        List<Part> attachments = new ArrayList<>();
        Map<String, String> cids = new LinkedHashMap<>();
        int n = 0;
        for (Part p : leaves) {
            String type = p.type();
            String disp = value(p.headers.get("content-disposition"), "").toLowerCase(Locale.ROOT);
            String fileName = p.param("content-disposition", "filename");
            if (fileName == null) fileName = p.param("content-type", "name");
            boolean isAttachment = disp.equals("attachment") || (fileName != null && !type.startsWith("text/"));
            if (!isAttachment && type.equals("text/html") && html == null) { html = p; continue; }
            if (!isAttachment && type.equals("text/plain") && plain == null) { plain = p; continue; }
            if (p.body == null) continue;
            String key = "att/" + (n++) + "/" + (fileName != null ? fileName.replace("/", "_") : "attachment" + extFor(type));
            d.res.put(key, p.body);
            String cid = p.headers.get("content-id");
            if (cid != null) cids.put(cid.replaceAll("[<>\\s]", ""), key);
            if (cid == null || disp.equals("attachment") || !type.startsWith("image/")) attachments.add(p);
            p.headers.put("x-key", key);
        }

        StringBuilder sb = new StringBuilder("<div class=\"card mailhead\">");
        sb.append("<h2>").append(Html.esc(d.title)).append("</h2>");
        for (String h : new String[]{"from", "to", "cc", "date"}) {
            String v = root.headers.get(h);
            if (v == null) continue;
            sb.append("<div><span class=\"muted\">").append(Character.toUpperCase(h.charAt(0))).append(h.substring(1))
              .append(":</span> ").append(Html.esc(header(v))).append("</div>");
        }
        sb.append("</div>");
        if (!attachments.isEmpty()) {
            sb.append("<div class=\"card list\"><b>").append(attachments.size())
              .append(attachments.size() == 1 ? " attachment" : " attachments").append("</b>");
            for (Part a : attachments) {
                String key = a.headers.get("x-key");
                sb.append("<a class=\"row\" href=\"").append(Html.openUrl(key)).append("\"><span class=\"name\">")
                  .append(Html.esc(key.substring(key.indexOf('/', 4) + 1))).append("</span><span class=\"muted size\">")
                  .append(Html.size(a.body.length)).append("</span></a>");
            }
            sb.append("</div>");
        }
        sb.append("<div class=\"doc mailbody\">");
        if (html != null) {
            String h = text(html);
            Matcher body = Pattern.compile("(?is)<body[^>]*>(.*)</body>").matcher(h);
            if (body.find()) h = body.group(1);
            h = h.replaceAll("(?is)<script.*?</script>", "");
            for (Map.Entry<String, String> e : cids.entrySet())
                h = h.replace("cid:" + e.getKey(), Html.resUrl(e.getValue()));
            sb.append(h);
        } else if (plain != null) {
            sb.append("<pre class=\"mail\">").append(Html.esc(text(plain))).append("</pre>");
        } else {
            sb.append("<p class=\"muted\">(This message has no text.)</p>");
        }
        sb.append("</div>");
        return sb.toString();
    }

    private static void flatten(Part p, List<Part> out) {
        if (p.children.isEmpty() || p.type().equals("message/rfc822")) out.add(p);   // an attached e-mail stays one attachment
        else for (Part c : p.children) flatten(c, out);
    }

    private static String extFor(String type) {
        switch (type) {
            case "image/png": return ".png";
            case "image/jpeg": return ".jpg";
            case "image/gif": return ".gif";
            case "application/pdf": return ".pdf";
            case "text/calendar": return ".ics";
            case "text/vcard": case "text/x-vcard": return ".vcf";
            case "message/rfc822": return ".eml";
            default: return "";
        }
    }
}
