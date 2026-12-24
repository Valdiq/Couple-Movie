package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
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
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-06: compatibility score and taste insights. The score and its reasons are free, the insights need Duo (couple) or
 * the host's Group plan (group), too little data gives a cold start, a new rating changes the result (no stale cache),
 * and only the couple or the group's members can read it.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class TasteIntegrationTest {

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
    @Autowired private WatchGroupRepository groups;
    @Autowired private WatchGroupMemberRepository members;

    @Value("${app.ai.embedding.model-id}")
    private String embeddingModel;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @BeforeEach
    void moods() {
        // The mood map is read once and kept for hours, so it is in place before any request.
        jdbc.update("INSERT INTO emotion_genre_maps (id, emotion) VALUES (?, 'thrilling') ON CONFLICT DO NOTHING",
                "taste-thrilling");
        jdbc.update("INSERT INTO emotion_genres (emotion_genre_map_id, genre) SELECT 'taste-thrilling', 'Thriller' "
                + "WHERE NOT EXISTS (SELECT 1 FROM emotion_genres WHERE emotion_genre_map_id = 'taste-thrilling')");
    }

    @Test
    void anonymousCallersGet401AndAnUnlinkedUserGets404() throws Exception {
        mvc.perform(get("/api/v1/taste/couple")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/taste/groups/1")).andExpect(status().isUnauthorized());

        User alone = user(SubscriptionPlan.DUO);
        couple(alone).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NO_PARTNER"));

        // A one-sided link (the other person never linked back) is no couple.
        User a = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.FREE);
        jdbc.update("update users set partner_id = ? where id = ?", b.getId(), a.getId());
        couple(a).andExpect(status().isNotFound());
    }

    @Test
    void tooFewFilmsIsAColdStartWithCountsAndNoScore() throws Exception {
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        List<String> films = films(6, "Thriller", "1995");
        films.forEach(f -> favourite(a, f, 4.5));
        favourite(b, films.get(0), 4.0);

        JsonNode r = body(couple(a).andExpect(status().isOk()));
        assertThat(r.get("status").asText()).isEqualTo("COLD_START");
        assertThat(r.get("score").isNull()).isTrue();
        assertThat(r.get("minFilms").asInt()).isEqualTo(5);
        assertThat(r.at("/members/0/you").asBoolean()).isTrue();
        assertThat(r.at("/members/0/films").asInt()).isEqualTo(6);
        assertThat(r.at("/members/0/ready").asBoolean()).isTrue();
        assertThat(r.at("/members/1/films").asInt()).isEqualTo(1);
        assertThat(r.at("/members/1/ready").asBoolean()).isFalse();
        assertThat(r.get("insights").isNull()).isTrue();
    }

    @Test
    void theOwnProfileIsFullWithSoloAndAPreviewOnTheFreePlan() throws Exception {
        mvc.perform(get("/api/v1/taste/me")).andExpect(status().isUnauthorized());
        User free = user(SubscriptionPlan.FREE);
        User solo = user(SubscriptionPlan.SOLO);
        List<String> early = films(5, "Comedy", "1995");
        List<String> late = films(5, "Thriller", "2015");
        for (String f : concat(early, late)) {
            jdbc.update("UPDATE movies SET director = 'Ada Reel', actors = 'Bo Frame, Cy ' || imdb_id WHERE imdb_id = ?", f);
        }
        for (User u : List.of(free, solo)) {
            early.forEach(f -> favourite(u, f, 5.0));
            late.forEach(f -> favourite(u, f, 5.0));
            for (String f : early) {
                jdbc.update("UPDATE user_favorites SET created_at = now() - interval '90 days' WHERE user_id = ? AND imdb_id = ?",
                        u.getId(), f);
            }
        }

        JsonNode full = profile(solo);
        assertThat(full.get("unlocked").asBoolean()).isTrue();
        assertThat(full.at("/profile/genres/0/percent").asInt()).isEqualTo(50);
        assertThat(full.at("/profile/decades").findValuesAsText("key")).containsExactlyInAnyOrder("1990s", "2010s");
        assertThat(full.at("/profile/directors/0/name").asText()).isEqualTo("Ada Reel");
        assertThat(full.at("/profile/directors/0/films").asInt()).isEqualTo(10);
        // An actor seen in one film only is not a favourite.
        assertThat(full.at("/profile/actors").findValuesAsText("name")).containsExactly("Bo Frame");
        assertThat(full.at("/profile/changes").findValuesAsText("genre")).containsExactlyInAnyOrder("Comedy", "Thriller");

        JsonNode preview = profile(free);
        assertThat(preview.get("unlocked").asBoolean()).isFalse();
        assertThat(preview.get("profile").isNull()).isTrue();
        assertThat(preview.at("/preview/topDecade").asText()).isIn("1990s", "2010s");
        assertThat(preview.at("/preview/directors").asInt()).isEqualTo(1);
        assertThat(preview.toString()).doesNotContain("Ada Reel").doesNotContain("Bo Frame");

        assertThat(profile(user(SubscriptionPlan.SOLO)).get("status").asText()).isEqualTo("COLD_START");
    }

    private JsonNode profile(User u) throws Exception {
        return body(mvc.perform(get("/api/v1/taste/me").header("Authorization", "Bearer " + jwt.generateToken(u)))
                .andExpect(status().isOk()));
    }

    @Test
    void aFreeCoupleGetsTheScoreAndALockedTeaserOnly() throws Exception {
        User a = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        tasteOfThrillers(a, b);

        JsonNode r = body(couple(b).andExpect(status().isOk()));
        assertThat(r.get("status").asText()).isEqualTo("READY");
        assertThat(r.get("score").asInt()).isBetween(60, 100);
        assertThat(r.at("/reasons/0/type").asText()).isEqualTo("SHARED_GENRE");
        assertThat(r.at("/reasons/0/genre").asText()).isEqualTo("Thriller");
        assertThat(r.get("insightsUnlocked").asBoolean()).isFalse();
        assertThat(r.get("unlockPlan").asText()).isEqualTo("DUO");
        assertThat(r.get("insights").isNull()).isTrue();
        // The teaser has counts, never titles.
        assertThat(r.at("/teaser/bridges").asInt()).isEqualTo(2);
        assertThat(r.at("/teaser/sharedGenres").asInt()).isPositive();
        assertThat(r.toString()).doesNotContain("Only A loved");
        // The viewer comes first.
        assertThat(r.at("/members/0/id").asLong()).isEqualTo(b.getId());
    }

    @Test
    void duoUnlocksInsightsForBothPartnersWithHistoryAndAMatchOfTheWeek() throws Exception {
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        List<String> shared = tasteOfThrillers(a, b);
        List<String> unseen = films(3, "Thriller", "2001");
        // Vectors: everything the couple likes and the unseen films point the same way.
        for (String f : concat(shared, unseen)) {
            jdbc.update("INSERT INTO vector_store (id, content, metadata, embedding) VALUES (?, 'x', ?::jsonb, ?::vector)",
                    UUID.randomUUID(), "{\"imdb_id\":\"" + f + "\",\"embedding_model\":\"" + embeddingModel + "\"}",
                    vector(5));
        }
        // A stored score from ten days ago gives the change over time.
        String key = "c:" + Math.min(a.getId(), b.getId()) + ":" + Math.max(a.getId(), b.getId());
        jdbc.update("INSERT INTO taste_score_history (subject_key, day, score, user_low, user_high) VALUES (?, ?, 50, ?, ?)",
                key, LocalDate.now(ZoneOffset.UTC).minusDays(10), Math.min(a.getId(), b.getId()),
                Math.max(a.getId(), b.getId()));

        try {
            // b has no plan of her own; a's Duo covers the couple.
            JsonNode r = body(couple(b).andExpect(status().isOk()));
            int score = r.get("score").asInt();
            assertThat(r.get("insightsUnlocked").asBoolean()).isTrue();
            assertThat(r.get("teaser").isNull()).isTrue();
            assertThat(r.at("/insights/genres/0/key").asText()).isEqualTo("Thriller");
            assertThat(r.at("/insights/genres/0/percents")).hasSize(2);
            assertThat(r.at("/insights/moods/0/key").asText()).isEqualTo("thrilling");
            assertThat(r.at("/insights/decades/0/key").asText()).isEqualTo("1990s");
            assertThat(r.at("/insights/bridges")).hasSize(2);
            // The viewer (b) is member 0, so her bridge comes first and a's is "loved by member 1".
            assertThat(r.at("/insights/bridges/1/title").asText()).isEqualTo("Only A loved");
            assertThat(r.at("/insights/bridges/1/lovedBy").asInt()).isEqualTo(1);
            assertThat(r.at("/insights/people/0/name").asText()).isEqualTo("Jo Director");
            assertThat(unseen).contains(r.at("/insights/matchOfTheWeek/imdbId").asText());
            assertThat(r.at("/history")).hasSize(2);
            assertThat(r.at("/history/1/score").asInt()).isEqualTo(score);
            assertThat(r.get("change").asInt()).isEqualTo(score - 50);

            // The same week gives the same pick, for both partners' order of members.
            JsonNode again = body(couple(a).andExpect(status().isOk()));
            assertThat(again.at("/insights/matchOfTheWeek/imdbId")).isEqualTo(r.at("/insights/matchOfTheWeek/imdbId"));
            assertThat(again.get("score").asInt()).isEqualTo(score);
        } finally {
            jdbc.update("DELETE FROM vector_store WHERE metadata ->> 'imdb_id' = ANY(?)",
                    (Object) concat(shared, unseen).toArray(String[]::new));
        }
    }

    @Test
    void aNewRatingChangesTheScoreAtOnce() throws Exception {
        User a = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        List<String> shared = tasteOfThrillers(a, b);
        int before = body(couple(a)).get("score").asInt();
        assertThat(body(couple(a)).get("score").asInt()).isEqualTo(before);

        // b now hates every thriller they both rated.
        jdbc.update("UPDATE user_favorites SET user_rating = 0.5 WHERE user_id = ? AND imdb_id = ANY(?)",
                b.getId(), shared.toArray(String[]::new));
        int after = body(couple(a)).get("score").asInt();
        assertThat(after).isLessThan(before);
    }

    @Test
    void groupMembersSeeTheGroupScoreAndOnlyTheHostsGroupPlanUnlocksInsights() throws Exception {
        User host = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.DUO);
        User c = user(SubscriptionPlan.FREE);
        User outsider = user(SubscriptionPlan.DUO);
        WatchGroup group = groups.save(WatchGroup.builder().name("Friday").ownerId(host.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        for (User u : List.of(host, b, c)) {
            members.save(WatchGroupMember.builder().groupId(group.getId()).userId(u.getId()).build());
        }
        List<String> films = films(6, "Comedy", "2005");
        for (User u : List.of(host, b, c)) {
            films.forEach(f -> favourite(u, f, 4.5));
        }
        String path = "/api/v1/taste/groups/" + group.getId();

        mvc.perform(get(path).header("Authorization", token(outsider))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/taste/groups/999999999").header("Authorization", token(c)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/taste/groups/abc").header("Authorization", token(c)))
                .andExpect(status().isBadRequest());

        JsonNode locked = body(mvc.perform(get(path).header("Authorization", token(b))).andExpect(status().isOk()));
        assertThat(locked.get("score").asInt()).isEqualTo(100);
        assertThat(locked.get("members")).hasSize(3);
        assertThat(locked.get("unlockPlan").asText()).isEqualTo("GROUP");
        // b's own Duo is not a Group plan.
        assertThat(locked.get("insightsUnlocked").asBoolean()).isFalse();
        assertThat(locked.get("insights").isNull()).isTrue();

        host.setGroupPlanSlots(6);
        users.save(host);
        JsonNode open = body(mvc.perform(get(path).header("Authorization", token(c))).andExpect(status().isOk()));
        assertThat(open.get("insightsUnlocked").asBoolean()).isTrue();
        assertThat(open.at("/insights/genres/0/percents")).hasSize(3);
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Five thrillers from the 1990s by one director both partners loved, and one film each only one of them loved.
     * Returns the shared films.
     */
    private List<String> tasteOfThrillers(User a, User b) {
        List<String> shared = films(5, "Thriller", "1995");
        shared.forEach(f -> jdbc.update("UPDATE movies SET director = 'Jo Director' WHERE imdb_id = ?", f));
        shared.forEach(f -> {
            favourite(a, f, 4.5);
            favourite(b, f, 5.0);
        });
        String onlyA = films(1, "Drama", "1999").get(0);
        jdbc.update("UPDATE movies SET title = 'Only A loved' WHERE imdb_id = ?", onlyA);
        favourite(a, onlyA, 5.0);
        String onlyB = films(1, "Thriller", "1993").get(0);
        favourite(b, onlyB, 4.5);
        return shared;
    }

    private List<String> films(int n, String genre, String year) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String id = "tt6" + String.format("%06d", SEQ.incrementAndGet());
            jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre, imdb_votes) "
                    + "VALUES (?, ?, ?, 'movie', ?, '100')", id, "Film " + id, year, genre);
            ids.add(id);
        }
        return ids;
    }

    private void favourite(User u, String imdb, Double rating) {
        jdbc.update("INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, user_rating, created_at) "
                + "VALUES (?, ?, 'x', 'WATCHED', ?, now())", u.getId(), imdb, rating);
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private static String vector(int axis) {
        StringBuilder sb = new StringBuilder("[");
        for (int d = 0; d < 384; d++) {
            sb.append(d > 0 ? "," : "").append(d == axis ? 0.9 : 0.01);
        }
        return sb.append(']').toString();
    }

    private ResultActions couple(User u) throws Exception {
        return mvc.perform(get("/api/v1/taste/couple").header("Authorization", token(u)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private User user(SubscriptionPlan plan) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("taste_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("taste_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Taster").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(plan).build());
    }

    private void link(User a, User b) {
        jdbc.update("update users set partner_id = ? where id = ?", b.getId(), a.getId());
        jdbc.update("update users set partner_id = ? where id = ?", a.getId(), b.getId());
    }

    private String token(User u) {
        return "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow());
    }
}
