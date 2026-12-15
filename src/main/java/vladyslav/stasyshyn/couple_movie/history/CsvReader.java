package vladyslav.stasyshyn.couple_movie.history;

import java.util.ArrayList;
import java.util.List;

/**
 * F-04: a small RFC 4180 reader for the Letterboxd and IMDb exports. Handles a UTF-8 byte order mark, quoted fields
 * with commas, doubled quotes and line breaks, and CRLF or LF line ends. Blank lines are dropped.
 */
final class CsvReader {

    private CsvReader() {
    }

    /**
     * @param text    the whole file as text
     * @param maxRows most records to return (header included); one more means the file is too long
     * @return the records, at most {@code maxRows + 1}, so the caller can tell that the limit was passed
     */
    static List<List<String>> read(String text, int maxRows) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        int i = text.startsWith("﻿") ? 1 : 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < n && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"' && field.isEmpty()) {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < n && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(field.toString());
                field.setLength(0);
                if (addRow(rows, row) > maxRows) {
                    return rows;
                }
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
            i++;
        }
        if (!field.isEmpty() || !row.isEmpty()) {
            row.add(field.toString());
            addRow(rows, row);
        }
        return rows;
    }

    private static int addRow(List<List<String>> rows, List<String> row) {
        boolean blank = row.stream().allMatch(String::isBlank);
        if (!blank) {
            rows.add(row);
        }
        return rows.size();
    }
}
