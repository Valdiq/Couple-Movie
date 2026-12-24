package vladyslav.stasyshyn.couple_movie.history;

import org.springframework.http.HttpStatus;
import vladyslav.stasyshyn.couple_movie.exception.ApiException;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * F-04: reads a Letterboxd export (ratings.csv, watched.csv, watchlist.csv, diary.csv, or the export zip) or an IMDb
 * ratings or watchlist CSV into {@link HistoryRow}s. The format is recognised from the header row, not the file name.
 * Letterboxd ratings (0.5 to 5 in half stars) keep their value; IMDb ratings (1 to 10) are halved. A rating that
 * cannot be read leaves the film as watched without a rating. Rows without a title and an IMDb id are counted as
 * invalid. Nothing here touches the database or the network.
 */
public final class HistoryFileParser {

    public static final String LETTERBOXD = "LETTERBOXD";
    public static final String IMDB = "IMDB";

    /** Files read out of a Letterboxd zip. diary.csv repeats watched.csv and ratings.csv, so it is not needed. */
    private static final Set<String> ZIP_FILES = Set.of("ratings.csv", "watched.csv", "watchlist.csv");
    /** Letterboxd zip folders that hold deleted, liked or list entries, not the user's own history. */
    private static final Set<String> SKIPPED_FOLDERS = Set.of("deleted", "orphaned", "lists", "likes");
    private static final int MAX_ZIP_ENTRIES = 2000;
    private static final int MAX_TITLE = 300;
    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,10}");

    private final long maxFileBytes;
    private final long maxUnzippedBytes;
    private final int maxRows;

    public HistoryFileParser(HistoryImportProperties properties) {
        this(properties.maxFileSize().toBytes(), properties.maxUnzippedSize().toBytes(), properties.maxRows());
    }

    HistoryFileParser(long maxFileBytes, long maxUnzippedBytes, int maxRows) {
        this.maxFileBytes = maxFileBytes;
        this.maxUnzippedBytes = maxUnzippedBytes;
        this.maxRows = maxRows;
    }

    /** What one upload held. */
    public record Parsed(List<HistoryRow> rows, int invalidRows, Set<String> sources, List<String> files) {
    }

    public Parsed parse(byte[] content, String fileName) {
        if (content == null || content.length == 0) {
            throw new BadRequestException("IMPORT_EMPTY", "The file is empty.");
        }
        if (content.length > maxFileBytes) {
            throw tooLarge();
        }
        Acc acc = new Acc();
        if (isZip(content)) {
            readZip(content, acc);
            if (acc.files.isEmpty()) {
                throw new BadRequestException("IMPORT_UNSUPPORTED_FILE",
                        "The zip holds no ratings.csv, watched.csv or watchlist.csv from Letterboxd.");
            }
        } else {
            readCsv(decode(content), baseName(fileName), acc);
        }
        if (acc.rows.isEmpty() && acc.invalid == 0) {
            throw new BadRequestException("IMPORT_EMPTY", "The file has no films in it.");
        }
        return new Parsed(List.copyOf(acc.rows), acc.invalid, acc.sources, acc.files);
    }

    // ------------------------------------------------------------------ files

    private static boolean isZip(byte[] content) {
        return content.length >= 4 && content[0] == 'P' && content[1] == 'K' && content[2] == 3 && content[3] == 4;
    }

    private void readZip(byte[] content, Acc acc) {
        long budget = maxUnzippedBytes;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ZIP_ENTRIES) {
                    throw tooLarge();
                }
                String name = wanted(entry);
                if (name == null) {
                    continue;
                }
                byte[] data = readCapped(zip, budget);
                budget -= data.length;
                readCsv(decode(data), name, acc);
            }
        } catch (IOException | IllegalArgumentException e) {
            throw new BadRequestException("IMPORT_UNSUPPORTED_FILE", "The zip file could not be read.");
        }
    }

    /** The file name to read for a wanted entry (at the root or in one top folder), else null. */
    private static String wanted(ZipEntry entry) {
        if (entry.isDirectory()) {
            return null;
        }
        String[] parts = entry.getName().replace('\\', '/').split("/");
        String name = parts[parts.length - 1].toLowerCase(Locale.ROOT);
        if (!ZIP_FILES.contains(name) || parts.length > 2) {
            return null;
        }
        if (parts.length == 2 && SKIPPED_FOLDERS.contains(parts[0].toLowerCase(Locale.ROOT))) {
            return null;
        }
        return name;
    }

    private static byte[] readCapped(InputStream in, long budget) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + (long) n > budget) {
                throw tooLarge();
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            // Exports are UTF-8; a file saved again by a spreadsheet may be Windows-1252.
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }
    }

    private static String baseName(String fileName) {
        if (fileName == null) {
            return "";
        }
        String[] parts = fileName.replace('\\', '/').split("/");
        return parts[parts.length - 1].toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ CSV

    private void readCsv(String text, String fileName, Acc acc) {
        int room = maxRows - acc.rows.size() - acc.invalid;
        List<List<String>> records = CsvReader.read(text, room + 1);
        if (records.isEmpty()) {
            return;
        }
        if (records.size() - 1 > room) {
            throw new BadRequestException("IMPORT_TOO_MANY_ROWS",
                    "The import has more than " + maxRows + " films. Split it into smaller files.");
        }
        Map<String, Integer> header = header(records.get(0));
        Format format = Format.detect(header, fileName);
        if (format == null) {
            throw new BadRequestException("IMPORT_UNSUPPORTED_FILE",
                    "This is not a Letterboxd or IMDb export. Use ratings.csv, watched.csv, watchlist.csv or the "
                            + "Letterboxd zip, or an IMDb ratings or watchlist CSV.");
        }
        acc.sources.add(format.source);
        acc.files.add(fileName.isEmpty() ? format.source.toLowerCase(Locale.ROOT) + ".csv" : fileName);
        for (List<String> record : records.subList(1, records.size())) {
            HistoryRow row = format.row(record, header);
            if (row == null) {
                acc.invalid++;
            } else {
                acc.rows.add(row);
            }
        }
    }

    private static Map<String, Integer> header(List<String> cells) {
        Map<String, Integer> header = new HashMap<>();
        for (int i = 0; i < cells.size(); i++) {
            header.putIfAbsent(cells.get(i).trim().toLowerCase(Locale.ROOT), i);
        }
        return header;
    }

    private enum Format {
        LETTERBOXD_HISTORY(LETTERBOXD), LETTERBOXD_WATCHLIST(LETTERBOXD), IMDB_RATINGS(IMDB), IMDB_WATCHLIST(IMDB);

        final String source;

        Format(String source) {
            this.source = source;
        }

        static Format detect(Map<String, Integer> header, String fileName) {
            if (header.containsKey("const") && header.containsKey("title")) {
                // The IMDb watchlist and list exports have a Position column; the ratings export does not.
                return header.containsKey("position") ? IMDB_WATCHLIST : IMDB_RATINGS;
            }
            if (header.containsKey("name") && (header.containsKey("letterboxd uri") || header.containsKey("year"))) {
                // watched.csv and watchlist.csv share one layout, so the file name tells them apart.
                return fileName.contains("watchlist") && !header.containsKey("rating")
                        ? LETTERBOXD_WATCHLIST : LETTERBOXD_HISTORY;
            }
            return null;
        }

        HistoryRow row(List<String> record, Map<String, Integer> header) {
            boolean imdb = source.equals(IMDB);
            String id = imdb ? cell(record, header, "const") : null;
            if (id != null && !IMDB_ID.matcher(id).matches()) {
                id = null;
            }
            String title = cell(record, header, imdb ? "title" : "name");
            if (title != null && title.length() > MAX_TITLE) {
                title = title.substring(0, MAX_TITLE);
            }
            if (id == null && title == null) {
                return null;
            }
            Integer year = year(cell(record, header, "year"));
            Double rating = switch (this) {
                case LETTERBOXD_HISTORY -> letterboxdRating(cell(record, header, "rating"));
                case IMDB_RATINGS -> imdbRating(cell(record, header, "your rating"));
                default -> null;
            };
            boolean watched = this == LETTERBOXD_HISTORY || this == IMDB_RATINGS;
            LocalDate seenOn = watched ? date(cell(record, header, header.containsKey("watched date") ? "watched date"
                    : imdb ? "date rated" : "date")) : null;
            return new HistoryRow(id, title, year, watched, rating, seenOn);
        }
    }

    private static String cell(List<String> record, Map<String, Integer> header, String column) {
        Integer i = header.get(column);
        if (i == null || i >= record.size()) {
            return null;
        }
        String value = record.get(i).trim();
        return value.isEmpty() ? null : value;
    }

    private static Integer year(String text) {
        if (text == null || !text.matches("\\d{4}")) {
            return null;
        }
        int y = Integer.parseInt(text);
        return y >= 1870 && y <= 2100 ? y : null;
    }

    /** An ISO date that is not in the future; anything else is no date. */
    private static LocalDate date(String text) {
        try {
            LocalDate day = text == null ? null : LocalDate.parse(text);
            return day == null || day.getYear() < 1900 || day.isAfter(LocalDate.now(ZoneOffset.UTC)) ? null : day;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** Letterboxd: 0.5 to 5 in half stars; other values are rounded to the nearest half star. */
    static Double letterboxdRating(String text) {
        Double value = number(text);
        if (value == null || value < 0.25 || value > 5) {
            return null;
        }
        return Math.round(value * 2) / 2.0;
    }

    /** IMDb: 1 to 10; halved to the app's 0.5 to 5 scale (7 becomes 3.5). */
    static Double imdbRating(String text) {
        Double value = number(text);
        if (value == null || value < 1 || value > 10) {
            return null;
        }
        return Math.round(value) / 2.0;
    }

    private static Double number(String text) {
        if (text == null) {
            return null;
        }
        try {
            double value = Double.parseDouble(text.replace(',', '.'));
            return Double.isFinite(value) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMPORT_FILE_TOO_LARGE",
                "The file is too large. Upload at most 5 MB.");
    }

    private static final class Acc {
        final List<HistoryRow> rows = new ArrayList<>();
        final Set<String> sources = new LinkedHashSet<>();
        final List<String> files = new ArrayList<>();
        int invalid;
    }
}
