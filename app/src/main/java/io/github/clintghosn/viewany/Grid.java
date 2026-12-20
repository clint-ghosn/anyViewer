package io.github.clintghosn.viewany;

import java.util.Map;
import java.util.TreeMap;

/** A spreadsheet-like table (used for Excel sheets and CSV files). Rows/cols are 1-based. */
final class Grid {
    private static final int MAX_ROWS = 5000, MAX_COLS = 200, MAX_CELLS = 250_000;

    private static final class Cell {
        final String text; final boolean num;
        Cell(String t, boolean n) { text = t; num = n; }
    }

    private final TreeMap<Integer, TreeMap<Integer, Cell>> rows = new TreeMap<>();
    private int maxCol;

    void put(int row, int col, String text, boolean numeric) {
        if (row < 1 || col < 1 || text == null || text.isEmpty()) return;
        rows.computeIfAbsent(row, k -> new TreeMap<>()).put(col, new Cell(text, numeric));
        if (col > maxCol) maxCol = col;
    }

    boolean isEmpty() { return rows.isEmpty(); }

    void toHtml(StringBuilder sb, boolean firstRowIsHeader) {
        if (rows.isEmpty()) {
            sb.append("<p class=\"muted\">(empty)</p>");
            return;
        }
        int cols = Math.min(maxCol, MAX_COLS);
        int lastRow = rows.lastKey();
        int rowLimit = Math.min(MAX_ROWS, Math.max(50, MAX_CELLS / Math.max(1, cols)));
        int shownRows = Math.min(lastRow, rowLimit);

        sb.append("<div class=\"scroll\"><table class=\"sheet\"><tr><th></th>");
        for (int c = 1; c <= cols; c++) sb.append("<th>").append(colName(c)).append("</th>");
        sb.append("</tr>");
        for (int r = 1; r <= shownRows; r++) {
            Map<Integer, Cell> row = rows.get(r);
            boolean head = firstRowIsHeader && r == 1;
            sb.append(head ? "<tr class=\"head\">" : "<tr>").append("<th>").append(r).append("</th>");
            for (int c = 1; c <= cols; c++) {
                Cell cell = row == null ? null : row.get(c);
                if (cell == null) { sb.append("<td></td>"); continue; }
                sb.append(cell.num ? "<td class=\"num\">" : "<td>").append(Html.esc(cell.text)).append("</td>");
            }
            sb.append("</tr>");
        }
        sb.append("</table></div>");
        if (lastRow > shownRows || maxCol > cols) {
            sb.append("<p class=\"muted\">Showing the first ").append(shownRows).append(" rows and ")
              .append(cols).append(" columns.</p>");
        }
    }

    static String colName(int c) {
        StringBuilder s = new StringBuilder();
        while (c > 0) { c--; s.insert(0, (char) ('A' + c % 26)); c /= 26; }
        return s.toString();
    }

    /** "AB12" -> 28 */
    static int colIndex(String ref) {
        int n = 0;
        for (int i = 0; i < ref.length(); i++) {
            char ch = Character.toUpperCase(ref.charAt(i));
            if (ch < 'A' || ch > 'Z') break;
            n = n * 26 + (ch - 'A' + 1);
        }
        return n;
    }
}
