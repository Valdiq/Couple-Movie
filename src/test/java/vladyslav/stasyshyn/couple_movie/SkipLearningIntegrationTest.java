package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.beans.factory.annotation.Value;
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
import vladyslav.stasyshyn.couple_movie.skips.SkipService;
import vladyslav.stasyshyn.couple_movie.skips.SkipSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-09: recommendations that learn from skips. Covers: the endpoints (401, 400, 404, not-for-me and undo, the
 * hide-days setting, reset), the ranking effect (films near a skipped one rank lower, a skipped film stays hidden),
 * decay, the signals (live swipe left swipe, Surprise Me "another one", imported low ratings), isolation between
 * partners, and that deleting an account deletes its skips.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class SkipLearningIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("couple_movie_test")
            .withUsername("test")
            .withPassword("test");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @MockBean
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtService jwt;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private SkipService skips;

    @Value("${app.ai.embedding.model-id}")
    private String embeddingModel;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Test
    void endpointsNeedSignInValidateInputAndUndoReverts() throws Exception {
        String film = films("Drama", 1).get(0);
        mvc.perform(get("/api/v1/skips")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/skips/not-for-me/" + film)).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/skips")).andExpect(status().isUnauthorized());

        User a = user();
        mvc.perform(post("/api/v1/skips/not-for-me/nope").header("Authorization", token(a))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/skips/not-for-me/tt0000001").header("Authorization", token(a))).andExpect(status().isNotFound());
        for (String bad : List.of("{\"hideDays\":-1}", "{\"hideDays\":366}", "{\"hideDays\":\"long\"}")) {
            mvc.perform(put("/api/v1/skips/settings").header("Authorization", token(a))
                    .contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
        }

        mvc.perform(post("/api/v1/skips/not-for-me/" + film).header("Authorization", token(a))).andExpect(status().isNoContent());
        // Twice is still one signal.
        mvc.perform(post("/api/v1/skips/not-for-me/" + film).header("Authorization", token(a))).andExpect(status().isNoContent());
        summary(a).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.bySource.NOT_FOR_ME").value(1))
                .andExpect(jsonPath("$.hideDays").value(30));
        assertThat(skips.profile(a.getId()).hidden()).containsExactly(film);

        mvc.perform(delete("/api/v1/skips/not-for-me/" + film).header("Authorization", token(a))).andExpect(status().isNoContent());
        summary(a).andExpect(jsonPath("$.total").value(0));
        assertThat(skips.profile(a.getId()).isEmpty()).isTrue();

        mvc.perform(put("/api/v1/skips/settings").header("Authorization", token(a)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"hideDays\":7}")).andExpect(status().isOk()).andExpect(jsonPath("$.hideDays").value(7));
    }

    @Test
    void filmsNearASkippedFilmRankLowerAndTheSkippedFilmIsHidden() throws Exception {
        User a = user();
        List<String> f = films("Thriller", 4);
        String skipped = f.get(0);
        String near = f.get(1);
        String far1 = f.get(2);
        String far2 = f.get(3);
        vector(skipped, 9);
        vector(near, 9);
        vector(far1, 5);
        vector(far2, 6);
        List<String> ranked = List.of(skipped, near, far1, far2);
        assertThat(skips.apply(a.getId(), ranked)).containsExactlyElementsOf(ranked);

        mvc.perform(post("/api/v1/skips/not-for-me/" + skipped).header("Authorization", token(a))).andExpect(status().isNoContent());
        // Hidden, and its neighbour, first of the rest before, now ranks below the best film unlike it.
        assertThat(skips.apply(a.getId(), ranked)).containsExactly(far1, near, far2);

        // With hiding off the skipped film is offered again, but both it and its neighbour rank below a film unlike
        // them, and the neighbour below both.
        mvc.perform(put("/api/v1/skips/settings").header("Authorization", token(a)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"hideDays\":0}")).andExpect(status().isOk());
        List<String> reranked = skips.apply(a.getId(), ranked);
        assertThat(reranked).hasSize(4).startsWith(far1).endsWith(near);
    }

    /** Production: rows copied with their ids, the id counter not; every new skip then failed with a conflict. */
    @Test
    void theMigrationMovesALaggingIdCounterPastCopiedRowsAndNeverBack() {
        User a = user();
        List<String> f = films("Musical", 2);
        long max = jdbc.queryForObject("SELECT coalesce(max(id), 0) + 5 FROM skip_events", Long.class);
        jdbc.update("INSERT INTO skip_events (id, user_id, imdb_id, source) VALUES (?, ?, ?, 'SURPRISE')", max, a.getId(), f.get(0));
        jdbc.execute("SELECT setval('skip_events_id_seq', " + max + ", false)");
        assertThatThrownBy(() -> skips.record(a.getId(), f.get(1), SkipSource.SURPRISE))
                .isInstanceOf(DataIntegrityViolationException.class);

        jdbc.execute("SELECT setval('skip_events_id_seq', 1, false)");
        jdbc.execute((ConnectionCallback<Void>) c -> {
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/migration/V28__skip_events_sequence.sql"));
            return null;
        });
        skips.record(a.getId(), f.get(1), SkipSource.SURPRISE);
        assertThat(jdbc.queryForObject("SELECT max(id) FROM skip_events", Long.class)).isEqualTo(max + 1);

        jdbc.execute("SELECT setval('skip_events_id_seq', " + (max + 100) + ", false)");
        jdbc.execute((ConnectionCallback<Void>) c -> {
            ScriptUtils.executeSqlScript(c, new ClassPathResource("db/migration/V28__skip_events_sequence.sql"));
            return null;
        });
        assertThat(jdbc.queryForObject("SELECT last_value FROM skip_events_id_seq", Long.class)).isEqualTo(max + 100);
    }

    @Test
    void oldSkipsFadeAndVeryOldOnesNoLongerCount() {
        User a = user();
        List<String> f = films("Western", 3);
        skipAt(a, f.get(0), 0);
        skipAt(a, f.get(1), 60);
        skipAt(a, f.get(2), 400);
        SkipService.Profile p = skips.profile(a.getId());
        assertThat(p.filmWeights().get(f.get(0))).isCloseTo(1.0, within(0.01));
        assertThat(p.filmWeights().get(f.get(1))).isCloseTo(0.25, within(0.01));
        assertThat(p.filmWeights()).doesNotContainKey(f.get(2));
        // Hidden only within the 30-day default.
        assertThat(p.hidden()).containsExactly(f.get(0));
        skips.deleteExpired();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM skip_events WHERE user_id = ?", Integer.class, a.getId())).isEqualTo(2);
    }

    @Test
    void anOftenSkippedGenreSinksWithoutBeingExcluded() {
        User a = user();
        List<String> horror = films("Horror", 8);
        List<String> comedy = films("Comedy", 3);
        horror.subList(0, 6).forEach(id -> skipAt(a, id, 0));
        List<String> ranked = List.of(horror.get(6), comedy.get(0), comedy.get(1), comedy.get(2), horror.get(7));
        List<String> out = skips.apply(a.getId(), ranked);
        assertThat(out).containsExactlyInAnyOrderElementsOf(ranked);
        assertThat(out.indexOf(horror.get(6))).isGreaterThan(out.indexOf(comedy.get(0)));
        assertThat(out.get(out.size() - 1)).isEqualTo(horror.get(7));
    }

    @Test
    void signalsComeFromLiveSwipeSurpriseAndImportsAndResetClearsThem() throws Exception {
        String mood = mood();
        User a = user();
        User b = user();
        link(a, b);
        List<String> f = films("Gen" + mood, 3);

        // Surprise Me: "another one" passes over the film shown before; it then stays out without being excluded.
        String first = pick(a, "{\"mood\":\"" + mood + "\"}");
        String second = pick(a, "{\"mood\":\"" + mood + "\",\"exclude\":[\"" + first + "\"],\"skipped\":\"" + first + "\"}");
        assertThat(second).isNotEqualTo(first);
        for (int i = 0; i < 5; i++) {
            assertThat(pick(a, "{\"mood\":\"" + mood + "\"}")).isNotEqualTo(first);
        }
        roll(a, "{\"skipped\":\"x' or 1=1\"}").andExpect(status().isBadRequest());

        // Live swipe: a left swipe is a skip; the next deck leaves the film out.
        JsonNode session = body(mvc.perform(post("/api/v1/live-swipe/sessions").header("Authorization", token(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"COUPLE\"}")).andExpect(status().isCreated()));
        String card = session.at("/cards/0/imdbId").asText();
        String id = session.get("id").asText();
        mvc.perform(post("/api/v1/live-swipe/sessions/" + id + "/swipes").header("Authorization", token(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"imdbId\":\"" + card + "\",\"liked\":false}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/live-swipe/sessions/" + id + "/end").header("Authorization", token(a)));
        JsonNode next = body(mvc.perform(post("/api/v1/live-swipe/sessions").header("Authorization", token(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"COUPLE\"}")).andExpect(status().isCreated()));
        List<String> nextCards = new ArrayList<>();
        next.get("cards").forEach(c -> nextCards.add(c.get("imdbId").asText()));
        assertThat(nextCards).doesNotContain(card, first);

        // Imports: ratings of 2 or less, once per film however often imported.
        Map<String, Double> ratings = new HashMap<>();
        ratings.put(f.get(2), 1.5);
        ratings.put(f.get(1), 4.0);
        ratings.put(f.get(0), null);
        skips.recordLowRatings(a.getId(), ratings);
        skips.recordLowRatings(a.getId(), ratings);

        summary(a).andExpect(jsonPath("$.bySource.SURPRISE").value(1))
                .andExpect(jsonPath("$.bySource.LIVE_SWIPE").value(1))
                .andExpect(jsonPath("$.bySource.IMPORT").value(1))
                .andExpect(jsonPath("$.total").value(3));

        mvc.perform(delete("/api/v1/skips").header("Authorization", token(a))).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        assertThat(skips.profile(a.getId()).isEmpty()).isTrue();
    }

    @Test
    void partnersNeverSeeOrInheritEachOthersSkipsAndDeletingAnAccountDeletesThem() throws Exception {
        String mood = mood();
        User a = user();
        User b = user();
        link(a, b);
        String only = films("Gen" + mood, 1).get(0);
        mvc.perform(post("/api/v1/skips/not-for-me/" + only).header("Authorization", token(a))).andExpect(status().isNoContent());

        // B's summary and model are untouched, and B's picks (alone or for both) still include A's skip.
        summary(b).andExpect(jsonPath("$.total").value(0));
        assertThat(skips.profile(b.getId()).isEmpty()).isTrue();
        assertThat(pick(b, "{\"mood\":\"" + mood + "\"}")).isEqualTo(only);
        assertThat(pick(b, "{\"who\":\"COUPLE\",\"mood\":\"" + mood + "\"}")).isEqualTo(only);
        roll(a, "{\"mood\":\"" + mood + "\"}").andExpect(status().isNotFound());
        // B cannot undo or reset A's skip: both act on B's own (empty) history.
        mvc.perform(delete("/api/v1/skips/not-for-me/" + only).header("Authorization", token(b))).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/skips").header("Authorization", token(b))).andExpect(status().isOk());
        summary(a).andExpect(jsonPath("$.total").value(1));

        jdbc.update("UPDATE users SET partner_id = NULL WHERE id IN (?, ?)", a.getId(), b.getId());
        jdbc.update("DELETE FROM users WHERE id = ?", a.getId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM skip_events WHERE user_id = ?", Integer.class, a.getId())).isZero();
    }

    // ---------------------------------------------------------------- helpers

    private String mood() {
        String mood = "skips" + SEQ.incrementAndGet();
        jdbc.update("INSERT INTO emotion_genre_maps (id, emotion) VALUES (?, ?)", "map-" + mood, mood);
        jdbc.update("INSERT INTO emotion_genres (emotion_genre_map_id, genre) VALUES (?, ?)", "map-" + mood, "Gen" + mood);
        return mood;
    }

    private List<String> films(String genre, int n) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String id = "tt8" + String.format("%06d", SEQ.incrementAndGet());
            jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre, imdb_votes) VALUES (?, ?, '2015', 'movie', ?, '100')",
                    id, "Film " + id, genre);
            ids.add(id);
        }
        return ids;
    }

    private void vector(String imdb, int axis) {
        StringBuilder sb = new StringBuilder("[");
        for (int d = 0; d < 384; d++) {
            sb.append(d > 0 ? "," : "").append(d == axis ? 0.9 : 0.01);
        }
        jdbc.update("INSERT INTO vector_store (id, content, metadata, embedding) VALUES (?, 'x', ?::jsonb, ?::vector)",
                UUID.randomUUID(), "{\"imdb_id\":\"" + imdb + "\",\"embedding_model\":\"" + embeddingModel + "\"}",
                sb.append(']').toString());
    }

    private void skipAt(User u, String imdb, int daysAgo) {
        jdbc.update("INSERT INTO skip_events (user_id, imdb_id, source, created_at) VALUES (?, ?, 'LIVE_SWIPE', now() - make_interval(days => ?))",
                u.getId(), imdb, daysAgo);
    }

    private String pick(User u, String body) throws Exception {
        return body(roll(u, body).andExpect(status().isOk())).at("/movie/imdbId").asText();
    }

    private ResultActions roll(User u, String body) throws Exception {
        return mvc.perform(post("/api/v1/surprise").header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions summary(User u) throws Exception {
        return mvc.perform(get("/api/v1/skips").header("Authorization", token(u))).andExpect(status().isOk());
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void link(User a, User b) {
        jdbc.update("UPDATE users SET partner_id = ? WHERE id = ?", b.getId(), a.getId());
        jdbc.update("UPDATE users SET partner_id = ? WHERE id = ?", a.getId(), b.getId());
    }

    private User user() {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("skips_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("skips_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Sam").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(SubscriptionPlan.DUO).build());
    }

    private String token(User u) {
        return "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow());
    }
}
