package vladyslav.stasyshyn.couple_movie.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.dto.omdb.OmdbMovieDetails;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-13: the translation backfill against a fake TMDB server (JDK HttpServer, no extra dependency) and a fake model.
 * Covers: /find then /translations, movies and series, region choice, 429 with Retry-After, a failing film retried,
 * resuming without repeating done films, MANUAL rows untouched, the AI gap fill (source AI), and admin-only access.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class TranslationBackfillIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"));

    static final HttpServer TMDB;
    static final Map<String, AtomicInteger> HITS = new ConcurrentHashMap<>();
    static final List<String> API_KEYS = new CopyOnWriteArrayList<>();
    static final AtomicInteger FLAKY = new AtomicInteger();
    static final AtomicInteger RATE_LIMITED = new AtomicInteger();
    static final AtomicInteger MODEL_CALLS = new AtomicInteger();

    static {
        try {
            TMDB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        TMDB.createContext("/", TranslationBackfillIntegrationTest::tmdb);
        TMDB.start();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("app.translation.tmdb-base-url", () -> "http://127.0.0.1:" + TMDB.getAddress().getPort() + "/3");
        registry.add("app.tmdb.api-key", () -> "fake-test-key");
        registry.add("app.translation.ai-batch-size", () -> "10");
    }

    @AfterAll
    static void stopServer() {
        TMDB.stop(0);
    }

    @TestConfiguration
    static class FakeModel {
        /** Translates every plot it is sent into "[pl] <plot>"; stands in for Flash-Lite. */
        @Bean
        LlmClient fakeLlm(ObjectMapper json) {
            return (request, onText) -> {
                MODEL_CALLS.incrementAndGet();
                try {
                    StringBuilder items = new StringBuilder();
                    for (JsonNode n : json.readTree(((LlmClient.UserText) request.messages().get(0)).text())) {
                        items.append(items.isEmpty() ? "" : ",").append(json.writeValueAsString(Map.of(
                                "id", n.path("id").asText(), "plot", "[pl] " + n.path("plot").asText())));
                    }
                    return new LlmClient.LlmResult("{\"items\":[" + items + "]}", List.of(), 300, 100);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            };
        }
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
        API_KEYS.add(query.replaceAll(".*api_key=([^&]*).*", "$1"));
        switch (path) {
            case "/3/find/tt7000001" -> {
                if (RATE_LIMITED.getAndIncrement() == 0) {
                    ex.getResponseHeaders().add("Retry-After", "0");
                    send(ex, 429, "{\"status_code\":25}");
                } else {
                    send(ex, 200, "{\"movie_results\":[{\"id\":101}],\"tv_results\":[]}");
                }
            }
            case "/3/find/tt7000002" -> send(ex, 200, "{\"movie_results\":[],\"tv_results\":[{\"id\":202}]}");
            case "/3/find/tt7000004" -> send(ex, 200, "{\"movie_results\":[{\"id\":404}],\"tv_results\":[]}");
            case "/3/find/tt7000005" -> send(ex, 200, "{\"movie_results\":[{\"id\":505}],\"tv_results\":[]}");
            case "/3/movie/101/translations" -> send(ex, 200, """
                    {"id":101,"translations":[
                      {"iso_639_1":"pl","iso_3166_1":"PL","data":{"title":"Film Alfa","overview":"","tagline":""}},
                      {"iso_639_1":"fr","iso_3166_1":"FR","data":{"title":"Film Alpha","overview":"Un film.","tagline":"Partez !"}},
                      {"iso_639_1":"es","iso_3166_1":"MX","data":{"title":"Película Alfa MX","overview":"MX","tagline":""}},
                      {"iso_639_1":"es","iso_3166_1":"ES","data":{"title":"Película Alfa","overview":"Una película.","tagline":""}},
                      {"iso_639_1":"ja","iso_3166_1":"JP","data":{"title":"アルファ","overview":"映画","tagline":""}}]}
                    """);
            case "/3/tv/202/translations" -> send(ex, 200, """
                    {"id":202,"translations":[
                      {"iso_639_1":"pl","iso_3166_1":"PL","data":{"name":"Seria Beta","overview":"Polski opis serii.","tagline":""}},
                      {"iso_639_1":"uk","iso_3166_1":"UA","data":{"name":"Серія Бета","overview":"Опис.","tagline":""}}]}
                    """);
            case "/3/find/tt7000011" -> send(ex, 200,
                    "{\"movie_results\":[{\"id\":1011,\"poster_path\":\"/fresh.jpg\"}],\"tv_results\":[]}");
            case "/3/find/tt7000012", "/3/find/tt7000013" -> send(ex, 200, "{\"movie_results\":[],\"tv_results\":[]}");
            case "/3/find/tt7000010" -> send(ex, 200, "{\"movie_results\":[{\"id\":1010}],\"tv_results\":[]}");
            case "/3/movie/1010/translations" -> send(ex, 200, "{\"id\":1010,\"translations\":[{\"iso_639_1\":\"uk\","
                    + "\"iso_3166_1\":\"UA\",\"data\":{\"title\":\"Дзета\",\"overview\":\"\",\"tagline\":\"\"}}]}");
            case "/3/movie/404/translations" -> {
                if (FLAKY.getAndIncrement() == 0) {
                    send(ex, 500, "{}");
                } else {
                    send(ex, 200, "{\"id\":404,\"translations\":[{\"iso_639_1\":\"pl\",\"iso_3166_1\":\"PL\","
                            + "\"data\":{\"title\":\"Delta PL\",\"overview\":\"Opis delty.\",\"tagline\":\"\"}}]}");
                }
            }
            case "/3/movie/505/translations" -> send(ex, 200, "{\"id\":505,\"translations\":[{\"iso_639_1\":\"pl\","
                    + "\"iso_3166_1\":\"PL\",\"data\":{\"title\":\"Z TMDB\",\"overview\":\"Z TMDB.\",\"tagline\":\"\"}}]}");
            default -> send(ex, 200, "{\"movie_results\":[],\"tv_results\":[]}");
        }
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
    void backfillResumesRetriesKeepsManualRowsAndFillsGapsWithAi() throws Exception {
        jdbc.batchUpdate("INSERT INTO movies (imdb_id, title, type, plot, imdb_votes, imdb_rating) VALUES (?, ?, ?, ?, ?, ?)",
                List.of(
                        new Object[]{"tt7000001", "Alpha Film", "movie", "A film about alpha.", "5,000", 7.0},
                        new Object[]{"tt7000002", "Beta Series", "series", "A series about beta.", "4,000", 7.0},
                        new Object[]{"tt7000003", "Gamma Unknown", "movie", "Nobody knows gamma.", "3,000", 7.0},
                        new Object[]{"tt7000004", "Delta Flaky", "movie", "Delta fails once.", "2,000", 7.0},
                        new Object[]{"tt7000005", "Epsilon Manual", "movie", "Edited by hand.", "1,000", 7.0}));
        jdbc.update("INSERT INTO movie_translations (imdb_id, language, title, overview, source)"
                + " VALUES ('tt7000005', 'pl', 'Ręczny tytuł', 'Ręczny opis.', 'MANUAL')");
        String admin = token(Role.ADMIN);

        // Run 1: only the two most voted films.
        start(admin, "maxFilms=2&ai=false");
        JsonNode run1 = awaitFinished(admin).path("lastRun");
        assertThat(run1.path("tmdbFilms").asInt()).isEqualTo(2);
        assertThat(sync("tt7000001")).isEqualTo("DONE");
        assertThat(sync("tt7000002")).isEqualTo("DONE");
        assertThat(sync("tt7000003")).isNull();
        assertThat(HITS.get("/3/find/tt7000001")).hasValue(2); // a 429 (Retry-After 0), then the answer

        // Stored for every supported language TMDB has, with the preferred region; Japanese is ignored.
        assertThat(row("tt7000001", "pl")).containsEntry("title", "Film Alfa").containsEntry("overview", null);
        assertThat(row("tt7000001", "fr")).containsEntry("tagline", "Partez !").containsEntry("source", "TMDB");
        assertThat(row("tt7000001", "es")).containsEntry("title", "Película Alfa");
        assertThat(row("tt7000002", "uk")).containsEntry("title", "Серія Бета");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movie_translations WHERE language NOT IN "
                + "('pl','uk','es','fr')", Long.class)).isZero();

        // Run 2: the rest. Done films are not asked for again; the flaky one fails once and is retried.
        start(admin, "maxFilms=100&ai=false");
        JsonNode status2 = awaitFinished(admin);
        assertThat(HITS.get("/3/find/tt7000002")).hasValue(1);
        assertThat(sync("tt7000003")).isEqualTo("NOT_FOUND");
        assertThat(sync("tt7000004")).isEqualTo("DONE");
        assertThat(jdbc.queryForObject("SELECT attempts FROM movie_tmdb_sync WHERE imdb_id = 'tt7000004'", Integer.class))
                .isEqualTo(1);
        assertThat(HITS.get("/3/find/tt7000004")).hasValue(1); // the TMDB id was kept from the failed attempt
        assertThat(row("tt7000004", "pl")).containsEntry("title", "Delta PL");
        assertThat(row("tt7000005", "pl")).containsEntry("title", "Ręczny tytuł").containsEntry("source", "MANUAL");
        assertThat(status2.path("pendingTmdb").asLong()).isZero();
        assertThat(status2.path("lastRun").path("complete").asBoolean()).isTrue();
        assertThat(API_KEYS).isNotEmpty().allMatch("fake-test-key"::equals);

        // With half of today's AI budget (3M tokens by default) already used, the backfill leaves the rest to the chat.
        jdbc.update("INSERT INTO ai_daily_spend (day, tokens) VALUES ((now() AT TIME ZONE 'utc')::date, 1500000)");
        start(admin, "languages=pl&maxFilms=100&ai=true");
        assertThat(awaitFinished(admin).path("lastRun").path("stopReason").asText()).isEqualTo("daily AI budget reached");
        assertThat(MODEL_CALLS).hasValue(0);
        jdbc.update("DELETE FROM ai_daily_spend");

        // Run 3: AI fills the Polish plots TMDB lacks (Alpha has a title only, Gamma is unknown to TMDB).
        start(admin, "languages=pl&maxFilms=100&ai=true");
        JsonNode run3 = awaitFinished(admin).path("lastRun");
        assertThat(run3.path("aiPlots").asInt()).isEqualTo(2);
        assertThat(run3.path("aiTokens").asLong()).isEqualTo(400);
        assertThat(run3.path("aiEstimatedUsd").asDouble()).isPositive();
        assertThat(run3.path("complete").asBoolean()).isTrue();
        assertThat(MODEL_CALLS).hasValue(1);
        assertThat(row("tt7000001", "pl")).containsEntry("title", "Film Alfa")
                .containsEntry("overview", "[pl] A film about alpha.").containsEntry("source", "AI");
        assertThat(row("tt7000003", "pl")).containsEntry("title", null)
                .containsEntry("overview", "[pl] Nobody knows gamma.").containsEntry("source", "AI");
        assertThat(row("tt7000002", "pl")).containsEntry("overview", "Polski opis serii.").containsEntry("source", "TMDB");
        assertThat(jdbc.queryForObject("SELECT tokens FROM ai_daily_spend", Long.class)).isEqualTo(400);

        // A run with nothing left asks the model nothing.
        start(admin, "languages=pl&ai=true");
        awaitFinished(admin);
        assertThat(MODEL_CALLS).hasValue(1);
    }

    @Test
    void aFilmIsTranslatedTheFirstTimeItIsShownAndOnlyOnce() throws Exception {
        jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre, director, writer, plot, imdb_votes, imdb_rating)"
                + " VALUES ('tt7000010', 'Zeta Shown', '2020', 'movie', 'Western', 'D', 'W', 'A film about zeta.', '50', 7.0)");
        String list = "/api/v1/movies/by-genres?genres=Western";

        // English readers cost no lookup.
        mvc.perform(get(list).header("Accept-Language", "en")).andExpect(status().isOk());
        assertThat(HITS).doesNotContainKey("/3/find/tt7000010");

        // The very first list in Ukrainian already has the title.
        for (int i = 0; i < 2; i++) {
            JsonNode film = json.readTree(mvc.perform(get(list).header("Accept-Language", "uk")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).at("/movies/0");
            assertThat(film.path("title").asText()).isEqualTo("Дзета");
            assertThat(film.path("originalTitle").asText()).isEqualTo("Zeta Shown");
        }
        assertThat(HITS.get("/3/find/tt7000010")).hasValue(1);

        // TMDB has no Ukrainian plot: the details page gets it from the model, once.
        int before = MODEL_CALLS.get();
        for (int i = 0; i < 2; i++) {
            JsonNode film = json.readTree(mvc.perform(get("/api/v1/movies/tt7000010").header("Accept-Language", "uk"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
            assertThat(film.path("title").asText()).isEqualTo("Дзета");
            assertThat(film.path("plot").asText()).isEqualTo("[pl] A film about zeta.");
            assertThat(film.path("translationSource").asText()).isEqualTo("AI");
        }
        assertThat(MODEL_CALLS.get() - before).isEqualTo(1);
        jdbc.update("DELETE FROM movies WHERE imdb_id = 'tt7000010'");
        jdbc.update("DELETE FROM ai_daily_spend");
        MODEL_CALLS.set(before);
    }

    @Test
    void onlyAdminsMayStartStopOrWatchTheBackfill() throws Exception {
        mvc.perform(get("/api/admin/translations/status")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/translations/backfill")).andExpect(status().isUnauthorized());
        String user = token(Role.USER);
        mvc.perform(get("/api/admin/translations/status").header("Authorization", user)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/translations/backfill").header("Authorization", user)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/translations/stop").header("Authorization", user)).andExpect(status().isForbidden());

        String admin = token(Role.ADMIN);
        mvc.perform(post("/api/admin/translations/backfill?languages=xx").header("Authorization", admin))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/translations/backfill?maxFilms=0").header("Authorization", admin))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/translations/backfill?maxFilms=lots").header("Authorization", admin))
                .andExpect(status().isBadRequest());
    }

    private void start(String admin, String query) throws Exception {
        mvc.perform(post("/api/admin/translations/backfill?" + query).header("Authorization", admin))
                .andExpect(status().isAccepted());
    }

    private JsonNode awaitFinished(String admin) throws Exception {
        for (int i = 0; i < 200; i++) {
            JsonNode s = json.readTree(mvc.perform(get("/api/admin/translations/status").header("Authorization", admin))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            if (!s.path("running").asBoolean() && !s.path("lastRun").path("finishedAt").isNull()
                    && !s.path("lastRun").path("finishedAt").isMissingNode()) {
                return s;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("backfill did not finish");
    }

    private String sync(String imdbId) {
        List<String> s = jdbc.queryForList("SELECT status FROM movie_tmdb_sync WHERE imdb_id = ?", String.class, imdbId);
        return s.isEmpty() ? null : s.get(0);
    }

    private Map<String, Object> row(String imdbId, String language) {
        return jdbc.queryForMap("SELECT title, overview, tagline, source FROM movie_translations"
                + " WHERE imdb_id = ? AND language = ?", imdbId, language);
    }

    private String token(Role role) {
        String n = UUID.randomUUID().toString().substring(0, 8);
        User u = users.save(User.builder().email("tr_" + n + "@example.com").displayUsername("tr_" + n)
                .password("x").firstName("T").lastName("R").role(role).isVerified(true).build());
        return "Bearer " + jwt.generateToken(u);
    }
    /** A card whose stored poster is missing or dead asks for one: TMDB, then OMDb; only a missing one is replaced. */
    @Test
    void missingPosterIsFoundOnceAndStored() throws Exception {
        String fresh = "https://image.tmdb.org/t/p/w500/fresh.jpg";
        jdbc.update("INSERT INTO movies (imdb_id, title, poster) VALUES ('tt7000011', 'Eta', 'N/A'),"
                + " ('tt7000012', 'Theta', 'https://posters.invalid/works.jpg'), ('tt7000013', 'Iota', NULL)");
        when(omdbService.getMovieDetails("tt7000012")).thenReturn(json.readValue(
                "{\"imdbID\":\"tt7000012\",\"Poster\":\"https://posters.invalid/omdb.jpg\"}", OmdbMovieDetails.class));

        for (int i = 0; i < 2; i++) {
            assertThat(poster("tt7000011")).isEqualTo(fresh);
            assertThat(poster("tt7000012")).isEqualTo("https://posters.invalid/omdb.jpg");
            assertThat(poster("tt7000013")).isNull();
        }

        assertThat(HITS.get("/3/find/tt7000011")).hasValue(1);
        assertThat(HITS.get("/3/find/tt7000013")).hasValue(1);
        assertThat(jdbc.queryForList("SELECT poster FROM movies WHERE imdb_id IN ('tt7000011','tt7000012','tt7000013')"
                + " ORDER BY imdb_id", String.class)).containsExactly(fresh, "https://posters.invalid/works.jpg", null);
        mvc.perform(get("/api/v1/movies/nope/poster")).andExpect(status().isBadRequest());
        jdbc.update("DELETE FROM movies WHERE imdb_id IN ('tt7000011','tt7000012','tt7000013')");
    }

    private String poster(String imdbId) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/movies/" + imdbId + "/poster")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("poster").textValue();
    }

}
