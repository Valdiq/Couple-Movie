package vladyslav.stasyshyn.couple_movie.history;

import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.exception.ApiException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** F-04: parsing the Letterboxd and IMDb exports (fixtures in src/test/resources/history are made up). */
class HistoryFileParserTest {

    private final HistoryFileParser parser = new HistoryFileParser(5_000_000, 15_000_000, 10_000);

    static byte[] fixture(String name) throws IOException {
        try (InputStream in = HistoryFileParserTest.class.getResourceAsStream("/history/" + name)) {
            return in.readAllBytes();
        }
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (var e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    @Test
    void letterboxdRatingsWithBomQuotesAndHalfStars() throws IOException {
        var parsed = parser.parse(fixture("letterboxd-ratings.csv"), "ratings.csv");

        assertThat(parsed.sources()).containsExactly(HistoryFileParser.LETTERBOXD);
        assertThat(parsed.invalidRows()).isEqualTo(1); // the row without a name
        assertThat(parsed.rows()).containsExactly(
                new HistoryRow(null, "Paper Lanterns Over Kyiv", 2024, true, 4.5, LocalDate.of(2024, 1, 3)),
                new HistoryRow(null, "Salt, Smoke and Silver", 2019, true, 0.5, LocalDate.of(2024, 1, 4)),
                new HistoryRow(null, "The \"Quiet\" Harbour", 2011, true, 3.0, LocalDate.of(2024, 1, 5)),
                new HistoryRow(null, "A Title\r\nOn Two Lines", 2001, true, 5.0, LocalDate.of(2024, 1, 7)));
    }

    @Test
    void letterboxdWatchedAndWatchlistAreToldApartByFileName() throws IOException {
        assertThat(parser.parse(fixture("letterboxd-watched.csv"), "watched.csv").rows())
                .allMatch(HistoryRow::watched).allMatch(r -> r.rating() == null).hasSize(2);
        assertThat(parser.parse(fixture("letterboxd-watchlist.csv"), "C:\\Users\\x\\watchlist.csv").rows())
                .noneMatch(HistoryRow::watched).hasSize(2);
    }

    @Test
    void imdbRatingsAreHalvedAndBadValuesHandled() throws IOException {
        var parsed = parser.parse(fixture("imdb-ratings.csv"), "ratings.csv");

        assertThat(parsed.sources()).containsExactly(HistoryFileParser.IMDB);
        assertThat(parsed.rows()).containsExactly(
                new HistoryRow("tt9900001", "Paper Lanterns Over Kyiv", 2024, true, 4.5, LocalDate.of(2024, 1, 2)),
                new HistoryRow("tt9900002", "Salt, Smoke and Silver", 2019, true, 0.5, LocalDate.of(2024, 1, 3)),
                new HistoryRow("tt9900003", "Bad Rating Film", 2010, true, null, LocalDate.of(2024, 1, 4)));
        assertThat(parsed.invalidRows()).isEqualTo(1); // bad id and no title
    }

    @Test
    void imdbWatchlistIsNotWatched() throws IOException {
        var rows = parser.parse(fixture("imdb-watchlist.csv"), "WATCHLIST.csv").rows();
        assertThat(rows).containsExactly(new HistoryRow("tt9900004", "Glass Meadow", 2023, false, null, null));
    }

    @Test
    void theDayAFilmWasWatchedIsReadWhenItIsAProperPastDay() throws IOException {
        String csv = """
                Date,Name,Year,Letterboxd URI,Rating,Rewatch,Tags,Watched Date
                2024-03-02,Logged Later,2020,https://boxd.it/a,4,,,2024-02-28
                2024-03-02,No Day,2020,https://boxd.it/b,4,,,
                2024-03-02,Not A Day,2020,https://boxd.it/c,4,,,28/02/2024
                2024-03-02,From The Future,2020,https://boxd.it/d,4,,,2999-01-01
                """;
        assertThat(parser.parse(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8), "diary.csv").rows())
                .extracting(HistoryRow::seenOn).containsExactly(LocalDate.of(2024, 2, 28), null, null, null);
    }

    @Test
    void ratingScales() {
        assertThat(HistoryFileParser.letterboxdRating("0.5")).isEqualTo(0.5);
        assertThat(HistoryFileParser.letterboxdRating("3.7")).isEqualTo(3.5);
        assertThat(HistoryFileParser.letterboxdRating("4,5")).isEqualTo(4.5);
        assertThat(HistoryFileParser.letterboxdRating("6")).isNull();
        assertThat(HistoryFileParser.letterboxdRating("NaN")).isNull();
        assertThat(HistoryFileParser.imdbRating("1")).isEqualTo(0.5);
        assertThat(HistoryFileParser.imdbRating("10")).isEqualTo(5.0);
        assertThat(HistoryFileParser.imdbRating("7")).isEqualTo(3.5);
        assertThat(HistoryFileParser.imdbRating("0")).isNull();
        assertThat(HistoryFileParser.imdbRating("11")).isNull();
    }

    @Test
    void letterboxdZipReadsOnlyTheUsersOwnFiles() throws IOException {
        byte[] zip = zip(Map.of(
                "letterboxd-someone-2024/ratings.csv", fixture("letterboxd-ratings.csv"),
                "watched.csv", fixture("letterboxd-watched.csv"),
                "watchlist.csv", fixture("letterboxd-watchlist.csv"),
                "deleted/ratings.csv", fixture("letterboxd-ratings.csv"),
                "likes/films.csv", fixture("letterboxd-watched.csv"),
                "profile.csv", "Date Joined,Username\n2020-01-01,x\n".getBytes(StandardCharsets.UTF_8)));

        var parsed = parser.parse(zip, "letterboxd-export.zip");

        assertThat(parsed.files()).containsExactlyInAnyOrder("ratings.csv", "watched.csv", "watchlist.csv");
        assertThat(parsed.rows()).hasSize(4 + 2 + 2);
    }

    @Test
    void zipWithoutExportFilesIsRejected() throws IOException {
        byte[] zip = zip(Map.of("notes.txt", "hi".getBytes(StandardCharsets.UTF_8)));
        assertThatThrownBy(() -> parser.parse(zip, "x.zip"))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("IMPORT_UNSUPPORTED_FILE");
    }

    @Test
    void zipBombIsStoppedAtTheUnzippedLimit() throws IOException {
        HistoryFileParser small = new HistoryFileParser(5_000_000, 100_000, 10_000_000);
        StringBuilder csv = new StringBuilder("Date,Name,Year,Letterboxd URI\n");
        while (csv.length() < 200_000) {
            csv.append("2024-01-01,Same Film,2000,https://boxd.it/x\n");
        }
        byte[] zip = zip(Map.of("watched.csv", csv.toString().getBytes(StandardCharsets.UTF_8)));
        assertThat(zip.length).isLessThan(100_000);
        assertThatThrownBy(() -> small.parse(zip, "x.zip"))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("IMPORT_FILE_TOO_LARGE");
    }

    @Test
    void limits() throws IOException {
        HistoryFileParser tiny = new HistoryFileParser(1000, 1000, 3);
        assertThatThrownBy(() -> tiny.parse(fixture("letterboxd-ratings.csv"), "ratings.csv"))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("IMPORT_TOO_MANY_ROWS");
        assertThatThrownBy(() -> tiny.parse(new byte[1001], "ratings.csv"))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("IMPORT_FILE_TOO_LARGE");
        assertThatThrownBy(() -> parser.parse(new byte[0], "ratings.csv"))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("IMPORT_EMPTY");
        assertThatThrownBy(() -> parser.parse("Date,Name,Year,Letterboxd URI\n".getBytes(StandardCharsets.UTF_8), "watched.csv"))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("IMPORT_EMPTY");
        assertThatThrownBy(() -> parser.parse(fixture("not-an-export.csv"), "x.csv"))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("IMPORT_UNSUPPORTED_FILE");
    }

    @Test
    void windows1252FallbackKeepsTheRow() {
        byte[] latin = "Date,Name,Year,Letterboxd URI\n2024-01-01,Am\u00e9lie,2001,x\n".getBytes(StandardCharsets.ISO_8859_1);
        assertThat(parser.parse(latin, "watched.csv").rows().get(0).title()).isEqualTo("Am\u00e9lie");
    }
}
