package vladyslav.stasyshyn.couple_movie.watch;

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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-03: where to watch against a fake TMDB server (JDK HttpServer). Films with an even IMDb number stream on Netflix
 * (8) in US and PL; odd ones can only be rented or bought on Apple TV (2) in US. tt89990001 is unknown to TMDB and
 * tt89990003 makes TMDB fail.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class WhereToWatchIntegrationTest {

    private static final String FAKE_KEY = "fake-watch-key-123";

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"));

    static final HttpServer TMDB;
    static final Map<String, AtomicInteger> HITS = new ConcurrentHashMap<>();

    static {
        try {
            TMDB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        TMDB.createContext("/", WhereToWatchIntegrationTest::tmdb);
        TMDB.start();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("app.translation.tmdb-base-url", () -> "http://127.0.0.1:" + TMDB.getAddress().getPort() + "/3");
        registry.add("app.tmdb.api-key", () -> FAKE_KEY);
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

    private static final AtomicInteger SEQ = new AtomicInteger(100);

    private static final String NETFLIX = "{\"provider_id\":8,\"provider_name\":\"Netflix\",\"logo_path\":\"/netflix.jpg\",\"display_priority\":1}";
    private static final String APPLE = "{\"provider_id\":2,\"provider_name\":\"Apple TV\",\"logo_path\":\"/apple.jpg\",\"display_priority\":3}";
    private static final String EVIL = "{\"provider_id\":66,\"provider_name\":\"Evil\",\"logo_path\":\"javascript:alert(1)\",\"display_priority\":9}";

    private static void tmdb(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        HITS.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
        if (path.startsWith("/3/find/tt")) {
            String imdb = path.substring("/3/find/".length());
            send(ex, 200, "tt89990001".equals(imdb) ? "{\"movie_results\":[],\"tv_results\":[]}"
                    : "{\"movie_results\":[{\"id\":" + imdb.substring(2) + "}],\"tv_results\":[]}");
        } else if (path.matches("/3/movie/\\d+/watch/providers")) {
            long id = Long.parseLong(path.split("/")[3]);
            if (id == 89990003L) {
                send(ex, 500, "{}");
            } else if (id % 2 == 0) {
                String link = "https://www.themoviedb.org/movie/" + id + "/watch?locale=";
                send(ex, 200, "{\"id\":" + id + ",\"results\":{"
                        + "\"US\":{\"link\":\"" + link + "US\",\"flatrate\":[" + NETFLIX + "," + EVIL + "]},"
                        + "\"PL\":{\"link\":\"" + link + "PL\",\"flatrate\":[" + NETFLIX + "],\"rent\":[" + APPLE + "]},"
                        + "\"FR\":{\"link\":\"https://evil.example/x\",\"buy\":[" + APPLE + "]}}}");
            } else {
                send(ex, 200, "{\"id\":" + id + ",\"results\":{\"US\":{\"link\":"
                        + "\"https://www.themoviedb.org/movie/" + id + "/watch?locale=US\",\"rent\":[" + APPLE
                        + "],\"buy\":[" + APPLE + "]}}}");
            }
        } else if (path.equals("/3/watch/providers/regions")) {
            send(ex, 200, "{\"results\":[{\"iso_3166_1\":\"US\"},{\"iso_3166_1\":\"PL\"},{\"iso_3166_1\":\"bad\"}]}");
        } else if (path.equals("/3/watch/providers/movie")) {
            send(ex, 200, "{\"results\":[" + APPLE + "," + NETFLIX + "]}");
        } else {
            send(ex, 404, "{}");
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
    void providersAreFetchedOnceCachedPerFilmAndShownForTheRightCountry() throws Exception {
        String film = film(true);

        JsonNode pl = ok(mvc.perform(get(url(film) + "?country=pl")));
        assertThat(pl.path("available").asBoolean()).isTrue();
        assertThat(pl.path("country").asText()).isEqualTo("PL");
        assertThat(pl.path("link").asText()).isEqualTo("https://www.themoviedb.org/movie/" + film.substring(2) + "/watch?locale=PL");
        assertThat(pl.path("stream").get(0).path("name").asText()).isEqualTo("Netflix");
        assertThat(pl.path("stream").get(0).path("logoUrl").asText()).isEqualTo("https://image.tmdb.org/t/p/w92/netflix.jpg");
        assertThat(pl.path("rent").get(0).path("name").asText()).isEqualTo("Apple TV");
        assertThat(pl.path("attribution").asText()).isEqualTo("Streaming data provided by JustWatch");
        assertThat(pl.path("onMyServices").asBoolean()).isFalse();

        // Every country came with the first answer: no second TMDB call.
        JsonNode us = ok(mvc.perform(get(url(film))));
        assertThat(us.path("country").asText()).isEqualTo("US");
        assertThat(hits("/3/movie/" + film.substring(2) + "/watch/providers")).isEqualTo(1);
        // A provider with an unsafe logo keeps no logo; a country whose link is not TMDB's gets no link.
        assertThat(us.path("stream").get(1).path("logoUrl").isNull()).isTrue();
        assertThat(ok(mvc.perform(get(url(film) + "?country=FR"))).path("link").isNull()).isTrue();
        // Invalid countries fall back to US; a country without offers is available but empty.
        assertThat(ok(mvc.perform(get(url(film) + "?country=x1"))).path("country").asText()).isEqualTo("US");
        JsonNode de = ok(mvc.perform(get(url(film) + "?country=DE")));
        assertThat(de.path("available").asBoolean()).isTrue();
        assertThat(de.path("stream").size() + de.path("rent").size() + de.path("buy").size()).isZero();

        // The API key never reaches the answer or the cache.
        String row = jdbc.queryForObject("SELECT regions::text FROM movie_watch_providers WHERE imdb_id = ?", String.class, film);
        assertThat(row).doesNotContain(FAKE_KEY).doesNotContain("evil.example");
        assertThat(mvc.perform(get(url(film))).andReturn().getResponse().getContentAsString()).doesNotContain(FAKE_KEY);

        // Past the TTL it asks TMDB again.
        jdbc.update("UPDATE movie_watch_providers SET fetched_at = now() - interval '2 days' WHERE imdb_id = ?", film);
        ok(mvc.perform(get(url(film))));
        assertThat(hits("/3/movie/" + film.substring(2) + "/watch/providers")).isEqualTo(2);
    }

    @Test
    void badIdsUnknownFilmsAndTmdbFailuresNeverGive5xx() throws Exception {
        mvc.perform(get(url("nope"))).andExpect(status().isBadRequest());
        mvc.perform(get(url("tt0000001"))).andExpect(status().isNotFound());

        insertFilm("tt89990001");
        JsonNode unknown = ok(mvc.perform(get(url("tt89990001"))));
        assertThat(unknown.path("available").asBoolean()).isTrue();
        assertThat(unknown.path("stream").size()).isZero();

        insertFilm("tt89990003");
        JsonNode down = ok(mvc.perform(get(url("tt89990003"))));
        assertThat(down.path("available").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM movie_watch_providers WHERE imdb_id = 'tt89990003'", Integer.class)).isZero();

        // An older cached answer is shown when TMDB fails.
        jdbc.update("INSERT INTO movie_watch_providers (imdb_id, tmdb_id, tmdb_type, regions, fetched_at) VALUES "
                + "('tt89990003', 89990003, 'movie', '{\"US\":{\"stream\":[{\"id\":8,\"name\":\"Netflix\"}]}}'::jsonb,"
                + " now() - interval '3 days')");
        JsonNode stale = ok(mvc.perform(get(url("tt89990003"))));
        assertThat(stale.path("available").asBoolean()).isTrue();
        assertThat(stale.path("stream").get(0).path("name").asText()).isEqualTo("Netflix");
    }

    @Test
    void settingsAreTheCallersOwnValidatedAndDriveCountryAndMyServices() throws Exception {
        mvc.perform(get("/api/v1/watch/settings")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/watch/settings").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/watch/providers")).andExpect(status().isUnauthorized());

        User a = user();
        User b = user();
        List<String> bad = new ArrayList<>(List.of("{\"country\":\"Poland\"}", "{\"services\":[{\"id\":0,\"name\":\"x\"}]}",
                "{\"services\":[{\"id\":8}]}", "{\"services\":[{\"id\":8,\"name\":\"" + "n".repeat(101) + "\"}]}",
                "{\"services\":\"netflix\"}"));
        StringBuilder many = new StringBuilder("{\"services\":[");
        for (int i = 1; i <= 31; i++) {
            many.append(i > 1 ? "," : "").append("{\"id\":").append(i).append(",\"name\":\"s").append(i).append("\"}");
        }
        bad.add(many.append("]}").toString());
        for (String body : bad) {
            save(a, body).andExpect(status().isBadRequest());
        }
        mvc.perform(put("/api/v1/watch/settings").header("Authorization", token(a))).andExpect(status().isBadRequest());

        JsonNode saved = ok(save(a, "{\"country\":\"pl\",\"services\":[{\"id\":8,\"name\":\"Netflix\","
                + "\"logoUrl\":\"https://image.tmdb.org/t/p/w92/netflix.jpg\"},{\"id\":2,\"name\":\"Apple TV\","
                + "\"logoUrl\":\"https://evil.example/a.jpg\"},{\"id\":8,\"name\":\"Netflix again\"}]}"));
        assertThat(saved.path("country").asText()).isEqualTo("PL");
        assertThat(saved.path("services").size()).isEqualTo(2);
        // Ordered by name: an unsafe logo URL is dropped, the TMDB one kept.
        assertThat(saved.at("/services/0/name").asText()).isEqualTo("Apple TV");
        assertThat(saved.at("/services/0/logoUrl").isNull()).isTrue();
        assertThat(saved.at("/services/1/logoUrl").asText()).isEqualTo("https://image.tmdb.org/t/p/w92/netflix.jpg");
        assertThat(saved.path("available").asBoolean()).isTrue();

        // B sees only their own (empty) settings.
        JsonNode other = ok(mvc.perform(get("/api/v1/watch/settings").header("Authorization", token(b))));
        assertThat(other.path("services").size()).isZero();
        assertThat(other.path("country").isNull()).isTrue();

        // The saved country wins over the browser's, and A's services are marked.
        String film = film(true);
        JsonNode forA = ok(mvc.perform(get(url(film) + "?country=US").header("Authorization", token(a))));
        assertThat(forA.path("country").asText()).isEqualTo("PL");
        assertThat(forA.path("stream").get(0).path("mine").asBoolean()).isTrue();
        assertThat(forA.path("onMyServices").asBoolean()).isTrue();
        JsonNode forB = ok(mvc.perform(get(url(film) + "?country=US").header("Authorization", token(b))));
        assertThat(forB.path("country").asText()).isEqualTo("US");
        assertThat(forB.path("onMyServices").asBoolean()).isFalse();

        // Clearing the country goes back to the browser's; leaving out services keeps them.
        JsonNode cleared = ok(save(a, "{\"country\":null}"));
        assertThat(cleared.path("country").isNull()).isTrue();
        assertThat(cleared.path("services").size()).isEqualTo(2);

        JsonNode catalog = ok(mvc.perform(get("/api/v1/watch/providers?country=PL").header("Authorization", token(b))));
        assertThat(catalog.path("available").asBoolean()).isTrue();
        assertThat(json.convertValue(catalog.path("countries"), List.class)).containsExactly("PL", "US");
        assertThat(catalog.path("providers").get(0).path("name").asText()).isEqualTo("Netflix");
    }

    @Test
    void surpriseOnlyOnMyServicesPicksFilmsThatStreamOnThem() throws Exception {
        String mood = "watch" + SEQ.incrementAndGet();
        jdbc.update("INSERT INTO emotion_genre_maps (id, emotion) VALUES (?, ?)", "map-" + mood, mood);
        jdbc.update("INSERT INTO emotion_genres (emotion_genre_map_id, genre) VALUES (?, ?)", "map-" + mood, "Gen" + mood);
        List<String> streaming = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String id = film(i % 2 == 0);
            jdbc.update("UPDATE movies SET genre = ?, imdb_votes = '100' WHERE imdb_id = ?", "Gen" + mood, id);
            if (i % 2 == 0) {
                streaming.add(id);
            }
        }
        User a = user();
        save(a, "{\"services\":[{\"id\":8,\"name\":\"Netflix\"}]}").andExpect(status().isOk());

        String first = roll(a, "{\"mood\":\"" + mood + "\",\"myServices\":true,\"country\":\"US\"}");
        String second = roll(a, "{\"mood\":\"" + mood + "\",\"myServices\":true,\"country\":\"US\",\"exclude\":[\""
                + first + "\"]}");
        assertThat(List.of(first, second)).containsExactlyInAnyOrderElementsOf(streaming);
        mvc.perform(post("/api/v1/surprise").header("Authorization", token(a)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mood\":\"" + mood + "\",\"myServices\":true,\"exclude\":[\"" + first + "\",\""
                                + second + "\"]}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SURPRISE_NO_FILMS"));
        // Without the filter every film can come up again.
        assertThat(roll(a, "{\"mood\":\"" + mood + "\",\"exclude\":[\"" + first + "\",\"" + second + "\"]}"))
                .isNotIn(streaming);
    }

    private String roll(User u, String body) throws Exception {
        return ok(mvc.perform(post("/api/v1/surprise").header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body))).at("/movie/imdbId").asText();
    }

    private ResultActions save(User u, String body) throws Exception {
        return mvc.perform(put("/api/v1/watch/settings").header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode ok(ResultActions result) throws Exception {
        return json.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static String url(String imdbId) {
        return "/api/v1/movies/" + imdbId + "/watch-providers";
    }

    private static int hits(String path) {
        return HITS.getOrDefault(path, new AtomicInteger()).get();
    }

    /** A new film whose IMDb number is even (streams on Netflix) or odd (rent and buy only). */
    private String film(boolean streams) {
        int n = SEQ.incrementAndGet() * 2 + (streams ? 0 : 1);
        String id = "tt8" + String.format("%07d", n);
        insertFilm(id);
        return id;
    }

    private void insertFilm(String id) {
        jdbc.update("INSERT INTO movies (imdb_id, title, type) VALUES (?, ?, 'movie')", id, "Film " + id);
    }

    private User user() {
        String n = UUID.randomUUID().toString().substring(0, 8);
        return users.save(User.builder().email("watch_" + n + "@example.com").displayUsername("watch_" + n)
                .password("x").firstName("Wat").lastName("Cher").role(Role.USER).isVerified(true)
                .subscriptionPlan(SubscriptionPlan.SOLO).build());
    }

    private String token(User u) {
        return "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow());
    }
}
