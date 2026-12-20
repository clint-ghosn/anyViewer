package io.github.clintghosn.viewany;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A compact Markdown-to-HTML converter: headings, paragraphs, bold/italic/strike, inline code,
 * fenced and indented code, quotes, nested lists, task lists, links, images, rules and tables.
 */
final class Markdown {
    private Markdown() { }

    static String toHtml(String md) {
        String[] lines = md.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder out = new StringBuilder();
        block(lines, 0, lines.length, out);
        return out.toString();
    }

    private static final Pattern HEADING = Pattern.compile("^ {0,3}(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern RULE = Pattern.compile("^ {0,3}([-*_])(\\s*\\1){2,}\\s*$");
    private static final Pattern BULLET = Pattern.compile("^(\\s*)([-*+])\\s+(.*)$");
    private static final Pattern ORDERED = Pattern.compile("^(\\s*)(\\d{1,9})[.)]\\s+(.*)$");
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(```+|~~~+)\\s*([\\w+-]*).*$");
    private static final Pattern TABLE_SEP = Pattern.compile("^\\s*\\|?\\s*:?-{1,}:?\\s*(\\|\\s*:?-{1,}:?\\s*)*\\|?\\s*$");

    private static void block(String[] l, int from, int to, StringBuilder out) {
        int i = from;
        while (i < to) {
            String line = l[i];
            if (line.trim().isEmpty()) { i++; continue; }

            Matcher m = FENCE.matcher(line);
            if (m.matches()) {
                String fence = m.group(1);
                int j = i + 1;
                StringBuilder code = new StringBuilder();
                while (j < to && !l[j].trim().startsWith(fence)) code.append(l[j++]).append('\n');
                out.append("<pre class=\"code\"><code>").append(Html.esc(code.toString())).append("</code></pre>");
                i = Math.min(to, j + 1);
                continue;
            }
            if ((m = HEADING.matcher(line)).matches()) {
                int lv = m.group(1).length();
                out.append("<h").append(lv).append('>').append(inline(m.group(2))).append("</h").append(lv).append('>');
                i++;
                continue;
            }
            if (RULE.matcher(line).matches()) { out.append("<hr>"); i++; continue; }

            // Setext headings: "Title" underlined with === or ---
            if (i + 1 < to && !l[i + 1].trim().isEmpty() && l[i + 1].trim().matches("=+|-+")
                    && !BULLET.matcher(line).matches()) {
                int lv = l[i + 1].trim().charAt(0) == '=' ? 1 : 2;
                out.append("<h").append(lv).append('>').append(inline(line.trim())).append("</h").append(lv).append('>');
                i += 2;
                continue;
            }
            if (line.startsWith("    ") || line.startsWith("\t")) {
                StringBuilder code = new StringBuilder();
                while (i < to && (l[i].startsWith("    ") || l[i].startsWith("\t") || l[i].trim().isEmpty())) {
                    code.append(l[i].startsWith("\t") ? l[i].substring(1) : l[i].length() >= 4 ? l[i].substring(4) : "").append('\n');
                    i++;
                }
                out.append("<pre class=\"code\"><code>").append(Html.esc(code.toString().replaceAll("\\n+$", "\n"))).append("</code></pre>");
                continue;
            }
            if (line.trim().startsWith(">")) {
                List<String> q = new ArrayList<>();
                while (i < to && !l[i].trim().isEmpty() && (l[i].trim().startsWith(">") || !q.isEmpty())) {
                    String t = l[i].trim();
                    if (t.startsWith(">")) t = t.substring(1).startsWith(" ") ? t.substring(2) : t.substring(1);
                    q.add(t);
                    i++;
                }
                out.append("<blockquote>");
                block(q.toArray(new String[0]), 0, q.size(), out);
                out.append("</blockquote>");
                continue;
            }
            if (BULLET.matcher(line).matches() || ORDERED.matcher(line).matches()) {
                i = list(l, i, to, out);
                continue;
            }
            if (line.contains("|") && i + 1 < to && TABLE_SEP.matcher(l[i + 1]).matches() && l[i + 1].contains("-")) {
                i = table(l, i, to, out);
                continue;
            }
            // Paragraph
            StringBuilder p = new StringBuilder();
            while (i < to && !l[i].trim().isEmpty() && !HEADING.matcher(l[i]).matches()
                    && !FENCE.matcher(l[i]).matches() && !l[i].trim().startsWith(">")
                    && !(p.length() > 0 && (BULLET.matcher(l[i]).matches() || RULE.matcher(l[i]).matches()))) {
                String t = l[i];
                boolean hardBreak = t.endsWith("  ");
                p.append(inline(t.trim())).append(hardBreak ? "<br>" : "\n");
                i++;
            }
            out.append("<p>").append(p.toString().trim()).append("</p>");
        }
    }

    private static int indent(String s) {
        int n = 0;
        for (char c : s.toCharArray()) { if (c == ' ') n++; else if (c == '\t') n += 4; else break; }
        return n;
    }

    private static int list(String[] l, int i, int to, StringBuilder out) {
        boolean ordered = ORDERED.matcher(l[i]).matches();
        int base = indent(l[i]);
        Matcher first = ORDERED.matcher(l[i]);
        String start = ordered && first.matches() && !first.group(2).equals("1") ? " start=\"" + first.group(2) + "\"" : "";
        out.append(ordered ? "<ol" + start + ">" : "<ul>");
        while (i < to) {
            String line = l[i];
            Matcher b = BULLET.matcher(line), o = ORDERED.matcher(line);
            boolean isItem = (ordered ? o.matches() : b.matches()) && indent(line) == base;
            if (!isItem) break;
            String text = b.matches() ? b.group(3) : o.group(3);
            i++;
            // Lines belonging to this item: continuation text and deeper-indented sub-lists.
            List<String> sub = new ArrayList<>();
            while (i < to) {
                String n = l[i];
                if (n.trim().isEmpty()) {
                    if (i + 1 < to && indent(l[i + 1]) > base && !l[i + 1].trim().isEmpty()) { sub.add(""); i++; continue; }
                    break;
                }
                if (indent(n) > base) { sub.add(n.substring(Math.min(n.length(), base + 2))); i++; continue; }
                if (!BULLET.matcher(n).matches() && !ORDERED.matcher(n).matches()) { text += " " + n.trim(); i++; continue; }
                break;
            }
            String li;
            if (text.startsWith("[ ] ") || text.startsWith("[x] ") || text.startsWith("[X] ")) {
                boolean done = text.charAt(1) != ' ';
                li = "<li class=\"task\">" + (done ? "\u2611 " : "\u2610 ") + inline(text.substring(4));
            } else li = "<li>" + inline(text);
            out.append(li);
            if (!sub.isEmpty()) block(sub.toArray(new String[0]), 0, sub.size(), out);
            out.append("</li>");
            while (i < to && l[i].trim().isEmpty() && i + 1 < to && indent(l[i + 1]) == base
                    && (ordered ? ORDERED.matcher(l[i + 1]).matches() : BULLET.matcher(l[i + 1]).matches())) i++;
        }
        out.append(ordered ? "</ol>" : "</ul>");
        return i;
    }

    private static List<String> cells(String row) {
        String r = row.trim();
        if (r.startsWith("|")) r = r.substring(1);
        if (r.endsWith("|") && !r.endsWith("\\|")) r = r.substring(0, r.length() - 1);
        List<String> c = new ArrayList<>();
        for (String s : r.split("(?<!\\\\)\\|", -1)) c.add(s.trim().replace("\\|", "|"));
        return c;
    }

    private static int table(String[] l, int i, int to, StringBuilder out) {
        List<String> head = cells(l[i]);
        List<String> seps = cells(l[i + 1]);
        String[] align = new String[seps.size()];
        for (int k = 0; k < seps.size(); k++) {
            String s = seps.get(k);
            align[k] = s.startsWith(":") && s.endsWith(":") ? "center" : s.endsWith(":") ? "right" : null;
        }
        out.append("<div class=\"scroll\"><table class=\"md\"><tr>");
        for (int k = 0; k < head.size(); k++) out.append(cell("th", head.get(k), k < align.length ? align[k] : null));
        out.append("</tr>");
        i += 2;
        while (i < to && l[i].contains("|") && !l[i].trim().isEmpty()) {
            List<String> c = cells(l[i++]);
            out.append("<tr>");
            for (int k = 0; k < head.size(); k++) out.append(cell("td", k < c.size() ? c.get(k) : "", k < align.length ? align[k] : null));
            out.append("</tr>");
        }
        out.append("</table></div>");
        return i;
    }

    private static String cell(String tag, String text, String align) {
        return "<" + tag + (align != null ? " style=\"text-align:" + align + "\"" : "") + ">" + inline(text) + "</" + tag + ">";
    }

    private static final Pattern CODE = Pattern.compile("(`+)(.+?)\\1");
    private static final Pattern IMAGE = Pattern.compile("!\\[([^\\]]*)\\]\\(\\s*<?([^)\\s>]*)>?(?:\\s+\"[^\"]*\")?\\s*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\(\\s*<?([^)\\s>]*)>?(?:\\s+\"[^\"]*\")?\\s*\\)");
    private static final Pattern AUTOLINK = Pattern.compile("<(https?://[^>\\s]+)>|(?<![\"=(])\\b(https?://[^\\s<]+[^\\s<.,;:!?)\\]'\"])");

    /** Inline formatting. Code spans are protected first so their contents stay literal. */
    static String inline(String s) {
        List<String> saved = new ArrayList<>();
        StringBuffer sb = new StringBuffer();
        Matcher m = CODE.matcher(s);
        while (m.find()) {
            saved.add("<code>" + Html.esc(m.group(2).trim()) + "</code>");
            m.appendReplacement(sb, "\u0000" + (saved.size() - 1) + "\u0000");
        }
        m.appendTail(sb);
        String t = Html.esc(sb.toString());

        sb = new StringBuffer();
        m = IMAGE.matcher(t);
        while (m.find()) {
            String url = m.group(2);
            String alt = m.group(1);
            String rep = url.startsWith("data:image/")
                    ? "<img src=\"" + url + "\" alt=\"" + alt + "\">"
                    : "<span class=\"muted\">[image: " + (alt.isEmpty() ? url : alt) + "]</span>";
            saved.add(rep);
            m.appendReplacement(sb, Matcher.quoteReplacement("\u0000" + (saved.size() - 1) + "\u0000"));
        }
        m.appendTail(sb);
        t = sb.toString();

        sb = new StringBuffer();
        m = LINK.matcher(t);
        while (m.find()) {
            String url = m.group(2);
            String a = Html.webLink(url) ? "<a href=\"" + url + "\">" + m.group(1) + "</a>"
                    : url.startsWith("#") ? "<a href=\"" + url + "\">" + m.group(1) + "</a>" : m.group(1);
            saved.add(a);
            m.appendReplacement(sb, Matcher.quoteReplacement("\u0000" + (saved.size() - 1) + "\u0000"));
        }
        m.appendTail(sb);
        t = sb.toString();

        sb = new StringBuffer();
        m = AUTOLINK.matcher(t);
        while (m.find()) {
            String url = m.group(1) != null ? m.group(1) : m.group(2);
            saved.add("<a href=\"" + url + "\">" + url + "</a>");
            m.appendReplacement(sb, Matcher.quoteReplacement("\u0000" + (saved.size() - 1) + "\u0000"));
        }
        m.appendTail(sb);
        t = sb.toString();

        t = t.replaceAll("(\\*\\*|__)(?=\\S)(.+?)(?<=\\S)\\1", "<strong>$2</strong>");
        t = t.replaceAll("(?<![*\\w])\\*(?=\\S)(.+?)(?<=\\S)\\*(?!\\*)", "<em>$1</em>");
        t = t.replaceAll("(?<![_\\w])_(?=\\S)(.+?)(?<=\\S)_(?![_\\w])", "<em>$1</em>");
        t = t.replaceAll("~~(?=\\S)(.+?)(?<=\\S)~~", "<del>$1</del>");

        for (int k = saved.size() - 1; k >= 0; k--) t = t.replace("\u0000" + k + "\u0000", saved.get(k));
        return t;
    }
}
