package vladyslav.stasyshyn.couple_movie;

import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.dto.omdb.OmdbMovieSummary;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.series.ContentType;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.service.TmdbService;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Staging bug: "Inception" on the "search all" grid ranked "The Shawshank Redemption" first. Shawshank's title
 * trigram-matches "inception" at the 0.4 threshold ("redemption" shares "-ption"), and the merge with OMDb sorted
 * everything by IMDb rating. Ranking must be: exact title, title prefix, strong title match, the rest; then
 * relevance; popularity only breaks ties. OMDb is unreachable here, so search-all runs on local results only.
 */
@SpringBootTest(properties = "app.omdb.url=http://127.0.0.1:9")
@ActiveProfiles("test")
@Testcontainers
class SearchRankingIntegrationTest {

    private static final DockerImageName PGVECTOR =
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres");

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PGVECTOR);

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    private static boolean seeded;

    @MockBean
    private TmdbService tmdbService;
    @MockBean
    private EmailService emailService;

    @Autowired
    private OmdbService omdbService;
    @Autowired
    private MovieSearchService search;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        if (seeded) {
            return;
        }
        List<Object[]> rows = new ArrayList<>(List.of(
                row("tt0111161", "The Shawshank Redemption", "1994", "Drama", "Frank Darabont",
                        "Tim Robbins, Morgan Freeman", "Two imprisoned men bond over a number of years.",
                        "3,000,000", 9.3),
                row("tt0068646", "The Godfather", "1972", "Crime, Drama", "Francis Ford Coppola",
                        "Marlon Brando, Al Pacino", "The aging patriarch of an organized crime dynasty.",
                        "2,100,000", 9.2),
                row("tt0468569", "The Dark Knight", "2008", "Action, Crime, Drama", "Christopher Nolan",
                        "Christian Bale, Heath Ledger", "Batman faces the Joker, a criminal mastermind.",
                        "2,900,000", 9.0),
                row("tt1345836", "The Dark Knight Rises", "2012", "Action, Drama", "Christopher Nolan",
                        "Christian Bale, Tom Hardy", "Bane forces Batman out of exile.", "1,800,000", 8.4),
                row("tt2313197", "Batman: The Dark Knight Returns, Part 1", "2012", "Animation, Action",
                        "Jay Oliva", "Peter Weller", "An older Bruce Wayne returns as Batman.", "130,000", 9.5),
                row("tt0110912", "Pulp Fiction", "1994", "Crime, Drama", "Quentin Tarantino",
                        "John Travolta, Uma Thurman", "The lives of two mob hitmen intertwine.", "2,200,000", 8.9),
                row("tt1375666", "Inception", "2010", "Action, Adventure, Sci-Fi", "Christopher Nolan",
                        "Leonardo DiCaprio, Joseph Gordon-Levitt",
                        "A thief who steals corporate secrets through the use of dream-sharing technology.",
                        "2,600,000", 8.8),
                row("tt5295894", "Inception: The Cobol Job", "2010", "Animation, Short", "Joe Brumm",
                        "Leonardo DiCaprio", "A prequel told as a motion comic.", "9,000", 7.2),
                row("tt0816692", "Interstellar", "2014", "Adventure, Drama, Sci-Fi", "Christopher Nolan",
                        "Matthew McConaughey, Anne Hathaway", "Explorers travel through a wormhole in space.",
                        "2,300,000", 8.7),
                row("tt0109830", "Forrest Gump", "1994", "Drama, Romance", "Robert Zemeckis", "Tom Hanks",
                        "History unfolds through the eyes of an Alabama man.", "2,300,000", 8.8),
                row("tt1033575", "Deception", "2008", "Crime, Thriller", "Marcel Langenegger",
                        "Hugh Jackman, Ewan McGregor", "An auditor is drawn into a sex club.", "60,000", 6.1),
                row("tt0457430", "Reception", "2006", "Drama", "Some Director", "Some Actor",
                        "A wedding reception goes wrong.", "5,000", 9.6),
                row("tt6543652", "Zimna wojna", "2018", "Drama, Music, Romance", "Pawel Pawlikowski",
                        "Joanna Kulig, Tomasz Kot", "A passionate love story in Cold War Poland.", "60,000", 7.5),
                row("tt0330311", "Dzień świra", "2002", "Comedy, Drama", "Marek Koterski", "Marek Kondrat",
                        "A day in the life of a neurotic Warsaw teacher.", "15,000", 7.6)));
        // Popular, highly rated decoys whose titles end in "-tion": they trigram-match "inception" weakly.
        for (int i = 0; i < 30; i++) {
            rows.add(row(String.format("tx%07d", i), "The Redemption " + i, "2000", "Drama", "D " + i, "A " + i,
                    "Decoy plot " + i + ".", "3,500,000", 9.9));
        }
        jdbc.batchUpdate("INSERT INTO movies (imdb_id, title, year_val, genre, director, actors, plot, "
                + "imdb_votes, imdb_rating) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", rows);
        jdbc.execute("ANALYZE movies");
        seeded = true;
    }

    private static Object[] row(String id, String title, String year, String genre, String director, String actors,
                                String plot, String votes, double rating) {
        return new Object[]{id, title, year, genre, director, actors, plot, votes, rating};
    }

    private List<String> searchAll(String query) {
        return omdbService.searchAllMovies(query).search().stream().map(OmdbMovieSummary::title).toList();
    }

    private List<String> advanced(String query) {
        return search.searchMovies(query, 0, 20).movies().stream().map(Movie::getTitle).toList();
    }

    @Test
    void exactTitleBeatsPopularWeakMatchesOnSearchAll() {
        List<String> titles = searchAll("Inception");
        assertThat(titles).startsWith("Inception", "Inception: The Cobol Job");
        if (titles.contains("The Shawshank Redemption")) {
            assertThat(titles.indexOf("The Shawshank Redemption")).isGreaterThan(titles.indexOf("Deception"));
        }
        assertThat(searchAll("inception")).first().isEqualTo("Inception");
        assertThat(searchAll("Interstellar")).first().isEqualTo("Interstellar");
    }

    @Test
    void typosStillPutTheIntendedTitleFirst() {
        assertThat(searchAll("incepton")).first().isEqualTo("Inception");
        assertThat(searchAll("intersteller")).first().isEqualTo("Interstellar");
        assertThat(advanced("incepton")).first().isEqualTo("Inception");
    }

    @Test
    void exactThenPrefixThenContainingTitles() {
        assertThat(searchAll("the dark knight"))
                .startsWith("The Dark Knight", "The Dark Knight Rises", "Batman: The Dark Knight Returns, Part 1");
        assertThat(advanced("the dark knight"))
                .startsWith("The Dark Knight", "The Dark Knight Rises", "Batman: The Dark Knight Returns, Part 1");
    }

    @Test
    void polishTitlesWithAndWithoutDiacritics() {
        assertThat(searchAll("zimna wojna")).first().isEqualTo("Zimna wojna");
        assertThat(searchAll("Dzień świra")).first().isEqualTo("Dzień świra");
        assertThat(searchAll("dzien swira")).first().isEqualTo("Dzień świra");
        assertThat(advanced("dzien swira")).first().isEqualTo("Dzień świra");
    }

    @Test
    void advancedSearchAndAutocompleteRankTheSameWay() {
        assertThat(advanced("Inception")).startsWith("Inception", "Inception: The Cobol Job");
        assertThat(advanced("Interstellar")).first().isEqualTo("Interstellar");
        assertThat(search.autocomplete("incep", 5).stream().map(Movie::getTitle).toList())
                .startsWith("Inception", "Inception: The Cobol Job");
        // Descriptive queries still work through full text.
        assertThat(advanced("dream sharing thief")).first().isEqualTo("Inception");
    }

    @Test
    void aTitleIsRecognisedHoweverItsWordsAreSplitButNotFromOneSharedWord() {
        jdbc.batchUpdate("INSERT INTO movies (imdb_id, title, genre, plot, imdb_votes, imdb_rating) VALUES (?, ?, ?, ?, ?, ?)"
                + " ON CONFLICT DO NOTHING", List.of(
                new Object[]{"tt3783958", "La La Land", "Comedy, Drama, Music", "A pianist and an actress.", "700,000", 8.0},
                new Object[]{"tt9900010", "Lal Aur Lala", "Drama", "Two brothers in Lahore.", "2,000", 6.0},
                new Object[]{"tt9900011", "Landlady", "Drama", "A house.", "900,000", 6.0}));

        assertThat(search.idsByTitle("Lalaland", ContentType.ALL, 20)).startsWith("tt3783958").doesNotContain("tt9900011");
        assertThat(search.idsByTitle("la la land!", ContentType.ALL, 20)).startsWith("tt3783958");
        assertThat(search.idsByTitle("Lalaland", ContentType.SERIES, 20)).isEmpty();
        assertThat(search.idsByTitle("the dark", ContentType.ALL, 20)).startsWith("tt0468569", "tt1345836");
        assertThat(search.idsByTitle("dark", ContentType.ALL, 20)).isEmpty();
        assertThat(search.idsByTitle("a sad film about prison friendship", ContentType.ALL, 20)).isEmpty();
        jdbc.update("DELETE FROM movies WHERE imdb_id IN ('tt3783958', 'tt9900010', 'tt9900011')");
    }

    /**
     * Vlad's searches: "lalaland" and later "lalalan" gave Indian films and Lan Yu instead of La La Land. Each typo is
     * checked in the plain search, the paged search, and the title step of the AI search, against the films that were
     * shown instead.
     */
    @Test
    void typosInARunTogetherOrUnfinishedTitleStillFindTheFilm() {
        String[][] films = {{"tt3783958", "La La Land", "700,000"}, {"tt0292066", "Lan Yu", "4,000"},
                {"tt0338097", "Jiminy Glick in Lalawood", "5,000"}, {"tt9900020", "Canaan Land", "1,200"},
                {"tt1179933", "10 Cloverfield Lane", "370,000"}, {"tt1133985", "Green Lantern", "300,000"},
                {"tt9900021", "Lal Aur Lala", "2,000"}, {"tt9900022", "Malamaal Weekly", "20,000"},
                {"tt0137523", "Fight Club", "2,500,000"}, {"tt0100802", "Total Recall", "350,000"},
                {"tt0076759", "Star Wars", "1,500,000"}, {"tt0099685", "Goodfellas", "1,300,000"},
                {"tt0910970", "WALL·E", "1,200,000"}, {"tt0448157", "Hancock", "500,000"},
                {"tt0145487", "Spider-Man", "900,000"}};
        jdbc.batchUpdate("INSERT INTO movies (imdb_id, title, genre, plot, imdb_votes, imdb_rating) VALUES (?, ?, 'Drama', 'x', ?, 7)"
                + " ON CONFLICT DO NOTHING", java.util.Arrays.stream(films).map(f -> (Object[]) f).toList());
        SoftAssertions softly = new SoftAssertions();
        try {
            for (String[] c : new String[][]{{"lalalan", "La La Land"}, {"lalaland", "La La Land"},
                    {"lala land", "La La Land"}, {"lalalnd", "La La Land"}, {"la la lan", "La La Land"},
                    {"lalalend", "La La Land"}, {"lallaland", "La La Land"}, {"laland", "La La Land"},
                    {"fightclub", "Fight Club"}, {"figth club", "Fight Club"}, {"fightclab", "Fight Club"},
                    {"starwars", "Star Wars"}, {"star wras", "Star Wars"}, {"good fellas", "Goodfellas"},
                    {"goodfelas", "Goodfellas"}, {"walle", "WALL·E"}, {"spiderman", "Spider-Man"},
                    {"spidermn", "Spider-Man"}, {"forestgump", "Forrest Gump"}, {"pulpfiction", "Pulp Fiction"},
                    {"incepton", "Inception"}, {"interstelar", "Interstellar"}, {"godfather", "The Godfather"}}) {
                softly.assertThat(searchAll(c[0])).as("search " + c[0]).startsWith(c[1]);
                softly.assertThat(advanced(c[0])).as("paged search " + c[0]).startsWith(c[1]);
                softly.assertThat(search.idsByTitle(c[0], ContentType.ALL, 20).stream().map(id -> jdbc.queryForObject(
                        "SELECT title FROM movies WHERE imdb_id = ?", String.class, id))).as("AI search " + c[0]).startsWith(c[1]);
            }
            softly.assertAll();
        } finally {
            jdbc.batchUpdate("DELETE FROM movies WHERE imdb_id = ?",
                    java.util.Arrays.stream(films).map(f -> new Object[]{f[0]}).toList());
        }
    }
}
