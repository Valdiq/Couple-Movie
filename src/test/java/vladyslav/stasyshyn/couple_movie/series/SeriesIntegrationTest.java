package vladyslav.stasyshyn.couple_movie.series;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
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
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-10: TV series end to end against a fake TMDB server (JDK HttpServer) with OMDb mocked out: the popular series
 * import (new, already stored, no IMDb id, too few votes, repeated without duplicates), series data filled in when a
 * series is opened (once), the content-type filter in search, series in favourites, and the key never leaking.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class SeriesIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"));

    static final String KEY = "fake-series-key";
    static final HttpServer TMDB;
    static final Map<String, AtomicInteger> HITS = new ConcurrentHashMap<>();

    static {
        try {
            TMDB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        TMDB.createContext("/", SeriesIntegrationTest::tmdb);
        TMDB.start();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("app.translation.tmdb-base-url", () -> "http://127.0.0.1:" + TMDB.getAddress().getPort() + "/3");
        registry.add("app.tmdb.api-key", () -> KEY);
    }

    @AfterAll
    static void stopServer() {
        TMDB.stop(0);
    }

    @MockBean
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtService jwt;
    @Autowired private UserRepository users;

    private static void tmdb(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String query = ex.getRequestURI().getQuery() == null ? "" : ex.getRequestURI().getQuery();
        HITS.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
        if (!query.contains("api_key=" + KEY)) {
            send(ex, 401, "{\"status_code\":7}");
            return;
        }
        switch (path) {
            case "/3/tv/popular" -> send(ex, 200, query.contains("page=1")
                    ? "{\"page\":1,\"results\":[{\"id\":301},{\"id\":302},{\"id\":303},{\"id\":304}]}"
                    : "{\"page\":2,\"results\":[]}");
            case "/3/tv/301" -> send(ex, 200, series(301, "tt8000001", "Night Harbour", "Ended", 120));
            case "/3/tv/302" -> send(ex, 200, series(302, "tt8000002", "Stored Show", "Returning Series", 900));
            case "/3/tv/303" -> send(ex, 200, series(303, null, "No Imdb", "Ended", 500));
            case "/3/tv/304" -> send(ex, 200, series(304, "tt8000004", "Too Quiet", "Ended", 10));
            case "/3/tv/305" -> send(ex, 200, series(305, "tt8000005", "Opened Later", "Canceled", 300));
            case "/3/find/tt8000005" -> send(ex, 200, "{\"movie_results\":[],\"tv_results\":[{\"id\":305}]}");
            default -> send(ex, 200, "{\"movie_results\":[],\"tv_results\":[]}");
        }
    }

    private static String series(int id, String imdbId, String name, String status, int votes) {
        return """
                {"id":%d,"name":"%s","overview":"%s is a series.","first_air_date":"2015-03-01",
                 "last_air_date":"2019-05-20","status":"%s","number_of_seasons":4,"number_of_episodes":40,
                 "episode_run_time":[52],"genres":[{"name":"Drama"},{"name":"Sci-Fi & Fantasy"}],
                 "networks":[{"name":"HBO"},{"name":"Sky"}],"created_by":[{"name":"Ann Maker"}],
                 "origin_country":["GB"],"original_language":"en","poster_path":"/p%d.jpg",
                 "vote_average":8.1,"vote_count":%d,"external_ids":{"imdb_id":%s}}
                """.formatted(id, name, name, status, id, votes, imdbId == null ? "null" : "\"" + imdbId + "\"");
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Test
    void importAddsAndRefreshesPopularSeriesWithoutDuplicates() throws Exception {
        jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, plot, poster, imdb_votes, imdb_rating)"
                + " VALUES ('tt8000002', 'Stored Show', '2015–', 'series', 'OMDb plot.', 'http://omdb/p.jpg', '90,000', 8.4)");
        String admin = token(Role.ADMIN);

        mvc.perform(post("/api/admin/series/import").param("pages", "2").header("Authorization", admin))
                .andExpect(status().isAccepted());
        JsonNode run = awaitFinished(admin);
        assertThat(run.at("/lastRun/result/added").asInt()).isEqualTo(1);
        assertThat(run.at("/lastRun/result/updated").asInt()).isEqualTo(1);
        assertThat(run.at("/lastRun/result/skipped").asInt()).isEqualTo(2);
        assertThat(run.at("/lastRun/result/stopReason").isNull()).isTrue();
        assertThat(run.toString()).doesNotContain(KEY);

        Map<String, Object> added = jdbc.queryForMap("SELECT * FROM movies WHERE imdb_id = 'tt8000001'");
        assertThat(added).containsEntry("type", "series").containsEntry("title", "Night Harbour")
                .containsEntry("year_val", "2015–2019").containsEntry("genre", "Drama, Sci-Fi, Fantasy")
                .containsEntry("seasons", 4).containsEntry("episodes", 40).containsEntry("series_status", "Ended")
                .containsEntry("networks", "HBO, Sky").containsEntry("runtime", "52 min")
                .containsEntry("writer", "Ann Maker").containsEntry("country", "United Kingdom")
                .containsEntry("language", "English").containsEntry("tmdb_id", 301)
                .containsEntry("poster", "https://image.tmdb.org/t/p/w500/p301.jpg");
        // OMDb data of a stored series is kept; only the series fields are added.
        Map<String, Object> stored = jdbc.queryForMap("SELECT * FROM movies WHERE imdb_id = 'tt8000002'");
        assertThat(stored).containsEntry("plot", "OMDb plot.").containsEntry("poster", "http://omdb/p.jpg")
                .containsEntry("imdb_rating", 8.4).containsEntry("series_status", "Returning Series");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movies WHERE imdb_id IN ('tt8000004')", Integer.class))
                .isZero();

        // Again: everything stored is refreshed, nothing is duplicated.
        mvc.perform(post("/api/admin/series/import").param("pages", "1").header("Authorization", admin))
                .andExpect(status().isAccepted());
        JsonNode again = awaitFinished(admin);
        assertThat(again.at("/lastRun/result/added").asInt()).isZero();
        assertThat(again.at("/lastRun/result/updated").asInt()).isEqualTo(2);
        assertThat(again.path("withSeriesData").asLong()).isGreaterThanOrEqualTo(2);

        // A new series is a catalogue title like any other: details, search by type, favourites.
        JsonNode details = json.readTree(mvc.perform(get("/api/v1/movies/tt8000001"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(details.path("type").asText()).isEqualTo("series");
        assertThat(details.path("seasons").asInt()).isEqualTo(4);
        assertThat(details.path("networks").asText()).isEqualTo("HBO, Sky");
        assertThat(details.has("tmdbId")).isFalse();

        String user = token(Role.USER);
        mvc.perform(post("/api/v1/favorites").header("Authorization", user).contentType("application/json")
                .content("{\"imdb_id\":\"tt8000001\"}")).andExpect(status().is2xxSuccessful());
        JsonNode favourites = json.readTree(mvc.perform(get("/api/v1/favorites").header("Authorization", user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(favourites.path(0).path("type").asText()).isEqualTo("series");

        mvc.perform(post("/api/admin/series/import").param("pages", "51").header("Authorization", admin))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/series/import").param("pages", "1").header("Authorization", user))
                .andExpect(status().isForbidden());
    }

    @Test
    void anOpenedSeriesGetsItsSeriesDataOnce() throws Exception {
        jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre, director, writer, plot, imdb_votes)"
                + " VALUES ('tt8000005', 'Opened Later', '2015–2019', 'series', 'Drama', 'N/A', 'Ann', 'A plot.', '5,000')");
        jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre, director, writer, plot, imdb_votes)"
                + " VALUES ('tt8000006', 'Unknown To Tmdb', '2015', 'series', 'Drama', 'N/A', 'Ann', 'A plot.', '5,000')");

        JsonNode first = json.readTree(mvc.perform(get("/api/v1/movies/tt8000005"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(first.path("seasons").asInt()).isEqualTo(4);
        assertThat(first.path("seriesStatus").asText()).isEqualTo("Canceled");
        assertThat(first.path("networks").asText()).isEqualTo("HBO, Sky");
        mvc.perform(get("/api/v1/movies/tt8000005")).andExpect(status().isOk());
        assertThat(HITS.get("/3/find/tt8000005").get()).isEqualTo(1);
        assertThat(HITS.get("/3/tv/305").get()).isEqualTo(1);

        // TMDB does not know it: asked once, the page still works.
        JsonNode unknown = json.readTree(mvc.perform(get("/api/v1/movies/tt8000006"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(unknown.has("seasons")).isFalse();
        mvc.perform(get("/api/v1/movies/tt8000006")).andExpect(status().isOk());
        assertThat(HITS.get("/3/find/tt8000006").get()).isEqualTo(1);
    }

    @Test
    void searchAndFiltersCanBeLimitedToFilmsOrSeries() throws Exception {
        jdbc.batchUpdate("INSERT INTO movies (imdb_id, title, year_val, type, genre, plot, imdb_votes) VALUES (?, ?, ?, ?, ?, ?, ?)",
                List.of(new Object[]{"tt8100001", "Lighthouse Keepers", "2001", "movie", "Mystery", "A film.", "3,000"},
                        new Object[]{"tt8100002", "Lighthouse Keepers: The Series", "2020–", "series", "Mystery", "A show.", "2,000"}));

        assertThat(ids("/api/v1/movies/advanced-search?query=lighthouse+keepers")).contains("tt8100001", "tt8100002");
        assertThat(ids("/api/v1/movies/advanced-search?query=lighthouse+keepers&type=series"))
                .contains("tt8100002").doesNotContain("tt8100001");
        assertThat(ids("/api/v1/movies/advanced-search?query=lighthouse+keepers&type=MOVIE"))
                .contains("tt8100001").doesNotContain("tt8100002");
        assertThat(ids("/api/v1/movies/filter?genres=Mystery&type=series"))
                .contains("tt8100002").doesNotContain("tt8100001");
        // A type alone is a filter too.
        assertThat(ids("/api/v1/movies/filter?type=series")).contains("tt8100002").doesNotContain("tt8100001");
        assertThat(ids("/api/v1/movies/by-genres?genres=Mystery&type=movie")).contains("tt8100001")
                .doesNotContain("tt8100002");
        mvc.perform(get("/api/v1/movies/advanced-search").param("query", "x").param("type", "episodes"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/movies/filter").param("type", "' OR 1=1 --"))
                .andExpect(status().isBadRequest());
    }

    private List<String> ids(String url) throws Exception {
        JsonNode body = json.readTree(mvc.perform(get(url)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        return body.path("movies").findValuesAsText("imdbId");
    }

    private JsonNode awaitFinished(String admin) throws Exception {
        for (int i = 0; i < 200; i++) {
            JsonNode status = json.readTree(mvc.perform(get("/api/admin/series/status").header("Authorization", admin))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            if (!status.path("running").asBoolean() && !status.at("/lastRun/finishedAt").isMissingNode()
                    && !status.at("/lastRun/finishedAt").isNull()) {
                return status;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The series import did not finish");
    }

    private String token(Role role) {
        String n = UUID.randomUUID().toString().substring(0, 8);
        User u = users.save(User.builder().email("se_" + n + "@example.com").displayUsername("se_" + n)
                .password("x").firstName("S").lastName("E").role(role).isVerified(true).build());
        return "Bearer " + jwt.generateToken(u);
    }
}
