package vladyslav.stasyshyn.couple_movie;

import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.dto.SearchPageResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.EmotionGenreService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.service.TmdbService;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-11 / F-15: search runs in Postgres (pg_trgm + full text + derived filter columns from V5), not Meilisearch.
 * Seeds a handful of known movies plus about 5,000 synthetic ones and checks typo tolerance, non-Latin titles,
 * autocomplete, descriptive queries, filters, pagination and odd input. Timings are logged with a generous bound.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
@Slf4j
class PostgresSearchIntegrationTest {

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

    private static final int SYNTHETIC = 5_000;
    private static boolean seeded;

    @MockBean
    private OmdbService omdbService;
    @MockBean
    private TmdbService tmdbService;
    @MockBean
    private EmailService emailService;

    @Autowired
    private MovieSearchService search;
    @Autowired
    private EmotionGenreService emotionGenreService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mockMvc;

    /** Seeds once per class; it needs the Spring context, so it cannot be a static @BeforeAll. */
    @BeforeEach
    void seed() {
        if (seeded) {
            return;
        }
        String sql = "INSERT INTO movies (imdb_id, title, year_val, genre, director, actors, plot, awards, "
                + "imdb_votes, imdb_rating) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        List<Object[]> rows = new ArrayList<>(List.of(
                row("tt1375666", "Inception", "2010", "Action, Adventure, Sci-Fi", "Christopher Nolan",
                        "Leonardo DiCaprio, Joseph Gordon-Levitt",
                        "A thief who steals corporate secrets through the use of dream-sharing technology.",
                        "Won 4 Oscars. 159 wins & 220 nominations total", "2,600,000", 8.8),
                row("tt0468569", "The Dark Knight", "2008", "Action, Crime, Drama", "Christopher Nolan",
                        "Christian Bale, Heath Ledger", "Batman faces the Joker, a criminal mastermind.",
                        "Won 2 Oscars.", "2,900,000", 9.0),
                row("tt0120689", "The Green Mile", "1999", "Crime, Drama, Fantasy", "Frank Darabont",
                        "Tom Hanks, Michael Clarke Duncan", "A death row guard meets an inmate with a gift.",
                        "Nominated for 4 Oscars.", "1,400,000", 8.6),
                row("tt0120595", "Брат", "1997", "Action, Crime, Drama", "Aleksey Balabanov",
                        "Sergey Bodrov Jr.", "A young man returns home and joins his brother in Petersburg.",
                        "N/A", "60,000", 7.9),
                row("tt0000501", "Żółta Łódź", "2015", "Drama", "Jan Kowalski", "Anna Nowak",
                        "A quiet story about a yellow boat on the Vistula.", "N/A", "3,000", 6.5),
                row("tt0211915", "Amélie", "2001", "Comedy, Romance", "Jean-Pierre Jeunet", "Audrey Tautou",
                        "Amélie decides to change the lives of those around her.", "Won 1 BAFTA.", "800,000", 8.3)));

        Random random = new Random(42);
        String[] words = {"Silent", "River", "Night", "Garden", "Winter", "Echo", "Harbor", "Velvet", "Copper",
                "Paper", "Lantern", "Orbit", "Meadow", "Signal", "Hollow", "Summer", "Glass", "Stone", "Feather"};
        String[] genres = {"Comedy", "Drama", "Horror", "Romance", "Thriller", "Animation", "Documentary"};
        for (int i = 0; i < SYNTHETIC; i++) {
            String title = words[random.nextInt(words.length)] + " " + words[random.nextInt(words.length)]
                    + " " + i;
            String genre = genres[random.nextInt(genres.length)] + ", " + genres[random.nextInt(genres.length)];
            rows.add(row(String.format("tx%07d", i), title, String.valueOf(1950 + random.nextInt(75)), genre,
                    "Director " + i, "Actor " + i, "Synthetic plot number " + i + " about ordinary people.",
                    random.nextInt(10) == 0 ? "1 win" : "N/A", String.format("%,d", random.nextInt(40_000)),
                    Math.round(random.nextDouble() * 80) / 10.0));
        }
        long start = System.nanoTime();
        jdbc.batchUpdate(sql, rows);
        jdbc.execute("ANALYZE movies");
        log.info("Seeded {} movies in {} ms", rows.size(), (System.nanoTime() - start) / 1_000_000);
        seeded = true;
    }

    private static Object[] row(String id, String title, String year, String genre, String director, String actors,
                                String plot, String awards, String votes, double rating) {
        return new Object[]{id, title, year, genre, director, actors, plot, awards, votes, rating};
    }

    private static List<String> titles(List<Movie> movies) {
        return movies.stream().map(Movie::getTitle).toList();
    }

    @Test
    void typosStillFindTheTitle() {
        assertThat(titles(search.searchMovies("Inceptoin", 0, 10).movies())).first().isEqualTo("Inception");
        assertThat(titles(search.searchMovies("incpetion", 0, 10).movies())).contains("Inception");
        assertThat(titles(search.searchMovies("dark knigth", 0, 10).movies())).first().isEqualTo("The Dark Knight");
    }

    @Test
    void cyrillicAndPolishTitlesMatchWithAndWithoutDiacritics() {
        assertThat(titles(search.searchMovies("брат", 0, 10).movies())).first().isEqualTo("Брат");
        assertThat(titles(search.searchMovies("Zolta lodz", 0, 10).movies())).first().isEqualTo("Żółta Łódź");
        assertThat(titles(search.searchMovies("żółta", 0, 10).movies())).first().isEqualTo("Żółta Łódź");
        assertThat(titles(search.autocomplete("ame", 5))).first().isEqualTo("Amélie");
    }

    @Test
    void autocompleteMatchesPrefixesAndShortInput() {
        assertThat(titles(search.autocomplete("ince", 5))).first().isEqualTo("Inception");
        assertThat(titles(search.autocomplete("In", 5))).contains("Inception");
        assertThat(search.autocomplete("silent", 5)).hasSize(5);
    }

    @Test
    void descriptiveQueriesUseFullTextButTitleOnlyPathsDoNot() {
        assertThat(titles(search.searchMovies("dream sharing thief", 0, 10).movies())).first().isEqualTo("Inception");
        assertThat(titles(search.searchMovies("Heath Ledger", 0, 10).movies())).contains("The Dark Knight");
        assertThat(search.searchTitles("dream sharing thief", 10)).isEmpty();
    }

    @Test
    void emptyLongAndOddQueriesAreSafe() {
        assertThat(search.searchMovies("", 0, 10).movies()).isEmpty();
        assertThat(search.searchMovies("   ", 0, 10).totalHits()).isZero();
        assertThat(search.autocomplete(" \t ", 5)).isEmpty();
        assertThat(search.searchMovies("x".repeat(5_000), 0, 10).movies()).isEmpty();
        assertThat(search.searchMovies("100%_\\' OR 1=1 --", 0, 10).movies()).isNotNull();
        assertThat(search.autocomplete("%", 5)).isEmpty();
        assertThat(search.autocomplete("_", 5)).isEmpty();
    }

    @Test
    void genreFiltersAreCaseInsensitiveAndRejectJunk() {
        SearchPageResponse sciFi = search.searchByGenres(List.of("sci-fi"), 0, 20);
        assertThat(titles(sciFi.movies())).containsExactly("Inception");
        assertThat(sciFi.totalHits()).isEqualTo(1);

        SearchPageResponse crime = search.searchByGenres(List.of("Crime"), 0, 20);
        assertThat(titles(crime.movies())).containsExactly("The Dark Knight", "The Green Mile", "Брат");

        assertThat(search.searchByGenres(List.of("Drama' OR '1'='1"), 0, 20).movies()).isEmpty();
        assertThat(search.filterMoviesAndEmotions(List.of("Drama\""), null, emotionGenreService, 0, 20, false)
                .totalHits()).isZero();
    }

    @Test
    void combinedFiltersAwardsAndNostalgia() {
        SearchPageResponse awardedCrime = search.filterMoviesAndEmotions(
                List.of("Crime"), null, emotionGenreService, 0, 20, true);
        assertThat(titles(awardedCrime.movies())).containsExactly("The Dark Knight");

        List<String> nostalgic = titles(search.searchNostalgic());
        assertThat(nostalgic).containsExactly("The Dark Knight", "Inception", "The Green Mile");

        SearchPageResponse nostalgicDrama = search.filterMoviesAndEmotions(
                List.of("Drama"), List.of("nostalgic"), emotionGenreService, 0, 20, false);
        assertThat(titles(nostalgicDrama.movies())).containsExactly("The Dark Knight", "The Green Mile");
    }

    @Test
    void paginationIsStableAndReportsTotals() {
        SearchPageResponse first = search.searchByGenres(List.of("Horror"), 0, 50);
        SearchPageResponse second = search.searchByGenres(List.of("Horror"), 1, 50);
        assertThat(first.movies()).hasSize(50);
        assertThat(first.totalHits()).isGreaterThan(100).isEqualTo(second.totalHits());
        assertThat(first.movies()).doesNotContainAnyElementsOf(second.movies());

        SearchPageResponse beyond = search.searchByGenres(List.of("Horror"), 1000, 50);
        assertThat(beyond.movies()).isEmpty();
        assertThat(beyond.totalHits()).isEqualTo(first.totalHits());

        SearchPageResponse textBeyond = search.searchMovies("silent", 1000, 50);
        assertThat(textBeyond.movies()).isEmpty();
        assertThat(textBeyond.totalHits()).isGreaterThan(0);
    }

    @Test
    void endpointsServeResultsAndKeepTheirBounds() throws Exception {
        mockMvc.perform(get("/api/v1/movies/advanced-search").param("query", "inceptoin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movies[0].title").value("Inception"));
        mockMvc.perform(get("/api/v1/movies/autocomplete").param("query", "брат"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Брат"));
        mockMvc.perform(get("/api/v1/movies/advanced-search").param("query", "x".repeat(201)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/movies/advanced-search").param("query", "a").param("size", "51"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void searchesStayFastOnFiveThousandMovies() {
        List<Runnable> queries = List.of(
                () -> search.searchMovies("Inceptoin", 0, 20),
                () -> search.searchMovies("silent river", 0, 20),
                () -> search.searchMovies("ordinary people", 0, 20),
                () -> search.searchMovies("x".repeat(200), 0, 20),
                () -> search.autocomplete("ga", 5),
                () -> search.autocomplete("lantern", 5),
                () -> search.searchByGenres(List.of("Drama", "Comedy"), 3, 20),
                () -> search.filterMoviesAndEmotions(List.of("Horror"), List.of("nostalgic"), emotionGenreService,
                        0, 20, true),
                () -> search.searchNostalgic());
        queries.forEach(Runnable::run); // warm-up
        long worstMs = 0;
        for (int i = 0; i < queries.size(); i++) {
            long start = System.nanoTime();
            queries.get(i).run();
            long ms = (System.nanoTime() - start) / 1_000_000;
            log.info("Search timing: query #{} took {} ms", i, ms);
            worstMs = Math.max(worstMs, ms);
        }
        // Generous bound so slow CI runners do not flake; real numbers are in the log (a few ms each locally).
        assertThat(worstMs).isLessThan(2_000);
    }

    /**
     * Load test: by-emotions failed (LazyInitializationException, a 500) for every mood that has a genre mapping,
     * because the genres were read after the service's transaction ended (no open-session-in-view, F-01).
     */
    @Test
    void moodsWithAGenreMappingWorkOverHttp() throws Exception {
        jdbc.update("INSERT INTO emotion_genre_maps (id, emotion) VALUES ('test-happy', 'happy') ON CONFLICT DO NOTHING");
        jdbc.update("DELETE FROM emotion_genres WHERE emotion_genre_map_id = 'test-happy'");
        jdbc.update("INSERT INTO emotion_genres (emotion_genre_map_id, genre) VALUES ('test-happy', 'Comedy')");

        mockMvc.perform(get("/api/v1/movies/by-emotions").param("emotions", "happy").param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movies[0].genre").value(org.hamcrest.Matchers.containsString("Comedy")));
        mockMvc.perform(get("/api/v1/movies/filter").param("emotions", "happy").param("genres", "Romance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movies[0].title").value("Amélie"));
        mockMvc.perform(get("/api/v1/movies/by-emotion").param("emotion", "happy"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/emotions/genres").param("emotion", "happy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.genres[0]").value("Comedy"));
        mockMvc.perform(get("/api/v1/emotions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.emotion == 'happy')].genres[0]").value("Comedy"));
    }
}
