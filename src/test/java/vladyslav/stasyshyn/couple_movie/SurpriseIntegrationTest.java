package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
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
import vladyslav.stasyshyn.couple_movie.surprise.SurpriseRepository;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-14: Surprise Me. Each test works in its own genre, reached through its own mood, so tests never see each other's
 * films. Covers: access (401, 404 for strangers and missing partners), input bounds (400), what is left out (saved,
 * rated, on a list, swiped left, shown earlier), blending per plan (Duo, Group plan) with the reasons, the free daily
 * allowance (a roll that finds nothing is free), the least-misery ranking of the vector path, and "start a live swipe
 * with this".
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class SurpriseIntegrationTest {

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
    @Autowired private SurpriseRepository surpriseRepository;
    @Autowired private TransactionTemplate tx;

    @Value("${app.ai.embedding.model-id}")
    private String embeddingModel;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Test
    void anonymousCallersGet401StrangersAndMissingPartnersGet404AndBadInputGets400() throws Exception {
        mvc.perform(post("/api/v1/surprise")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/surprise/groups/1")).andExpect(status().isUnauthorized());

        User alone = user(SubscriptionPlan.DUO);
        roll(alone, "{\"who\":\"COUPLE\"}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NO_PARTNER"));
        // A one-sided link is no couple.
        User other = user(SubscriptionPlan.FREE);
        jdbc.update("update users set partner_id = ? where id = ?", other.getId(), alone.getId());
        roll(alone, "{\"who\":\"COUPLE\"}").andExpect(status().isNotFound());

        WatchGroup group = group(other, 6);
        mvc.perform(post("/api/v1/surprise/groups/" + group.getId()).header("Authorization", token(alone)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/surprise/groups/abc").header("Authorization", token(alone)))
                .andExpect(status().isBadRequest());

        for (String bad : List.of("{\"who\":\"EVERYONE\"}", "{\"era\":\"FUTURE\"}", "{\"maxRuntime\":10}",
                "{\"maxRuntime\":601}", "{\"mood\":\"no-such-mood\"}", "{\"exclude\":[\"x' or 1=1\"]}",
                "{\"exclude\":" + json.writeValueAsString(manyIds(51)) + "}", "{\"maxRuntime\":\"long\"}")) {
            roll(alone, bad).andExpect(status().isBadRequest());
        }
    }

    @Test
    void leavesOutEverythingAnyoneSavedRatedListedSkippedOrWasAlreadyShown() throws Exception {
        String mood = mood();
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        List<String> f = films(mood, 7, "2015", null);
        jdbc.update("INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, created_at) VALUES (?, ?, 'x', 'WATCHLIST', now())",
                b.getId(), f.get(0));
        jdbc.update("INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, user_rating, created_at) VALUES (?, ?, 'x', 'WATCHED', 2.0, now())",
                a.getId(), f.get(1));
        jdbc.update("INSERT INTO couple_movies (couple_key, imdb_id, title, watch_status, user1_id, user2_id, created_at) "
                + "VALUES (?, ?, 'x', 'WATCHLIST', ?, ?, now())", CoupleMovie.buildCoupleKey(a.getId(), b.getId()),
                f.get(2), a.getId(), b.getId());
        skip(b, f.get(3));
        WatchGroup group = group(a, null);
        long groupMovie = jdbc.queryForObject("INSERT INTO watch_group_movies (group_id, imdb_id, title, added_by_user_id, created_at) "
                + "VALUES (?, ?, 'x', ?, now()) RETURNING id", Long.class, group.getId(), f.get(4), a.getId());
        jdbc.update("INSERT INTO watch_group_movie_ratings (group_movie_id, user_id, rating) VALUES (?, ?, 4.0)",
                groupMovie, b.getId());

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2; i++) {
            JsonNode r = body(roll(a, "{\"who\":\"COUPLE\",\"mood\":\"" + mood + "\",\"exclude\":"
                    + json.writeValueAsString(new ArrayList<>(seen)) + "}").andExpect(status().isOk()));
            seen.add(r.at("/movie/imdbId").asText());
        }
        assertThat(seen).containsExactlyInAnyOrder(f.get(5), f.get(6));
        roll(a, "{\"who\":\"COUPLE\",\"mood\":\"" + mood + "\",\"exclude\":" + json.writeValueAsString(new ArrayList<>(seen)) + "}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SURPRISE_NO_FILMS"));
        // "Just me" leaves out only the caller's own films: the partner's favourite, the shared list, the partner's
        // skip and the group rating come back; the caller's own rated favourite does not.
        Set<String> mine = new HashSet<>();
        for (int i = 0; i < 4; i++) {
            List<String> exclude = new ArrayList<>(seen);
            exclude.addAll(mine);
            mine.add(body(roll(a, "{\"mood\":\"" + mood + "\",\"exclude\":" + json.writeValueAsString(exclude) + "}")
                    .andExpect(status().isOk())).at("/movie/imdbId").asText());
        }
        assertThat(mine).containsExactlyInAnyOrder(f.get(0), f.get(2), f.get(3), f.get(4));
    }

    @Test
    void quickConstraintsFilterRuntimeAndEra() throws Exception {
        String mood = mood();
        User a = user(SubscriptionPlan.SOLO);
        String year = String.valueOf(java.time.LocalDate.now().getYear());
        String longNew = films(mood, 1, year, "150 min").get(0);
        String shortNew = films(mood, 1, year, "88 min").get(0);
        String classic = films(mood, 1, "1960", "95 min").get(0);

        assertThat(pickOf(a, "{\"mood\":\"" + mood + "\",\"maxRuntime\":100,\"era\":\"NEW\"}")).isEqualTo(shortNew);
        assertThat(pickOf(a, "{\"mood\":\"" + mood + "\",\"era\":\"CLASSIC\"}")).isEqualTo(classic);
        assertThat(pickOf(a, "{\"mood\":\"" + mood + "\",\"maxRuntime\":120,\"era\":\"classic\"}")).isEqualTo(classic);
        assertThat(longNew).isNotNull();
    }

    @Test
    void duoBlendsBothTastesWithReasonsAndAFreeCoupleGetsTheCallersTasteWithAnUnlockHint() throws Exception {
        String mood = mood();
        String genre = "Gen" + mood;
        User a = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        // Both loved two films of the test genre (by the same director); the candidate shares genre and director.
        List<String> loved = films(mood, 2, "2001", null);
        loved.forEach(f -> jdbc.update("UPDATE movies SET director = 'Ann Auteur', title = 'Loved " + f + "' WHERE imdb_id = ?", f));
        loved.forEach(f -> {
            favourite(a, f, 5.0);
            favourite(b, f, 4.5);
        });
        String pick = films(mood, 1, "2019", null).get(0);
        jdbc.update("UPDATE movies SET director = 'Ann Auteur' WHERE imdb_id = ?", pick);

        JsonNode free = body(roll(a, "{\"who\":\"COUPLE\",\"mood\":\"" + mood + "\"}").andExpect(status().isOk()));
        assertThat(free.get("mode").asText()).isEqualTo("COUPLE");
        assertThat(free.get("together").asBoolean()).isFalse();
        assertThat(free.get("unlockPlan").asText()).isEqualTo("DUO");
        assertThat(free.at("/movie/imdbId").asText()).isEqualTo(pick);

        jdbc.update("UPDATE users SET subscription_plan = 'DUO' WHERE id = ?", b.getId());
        JsonNode duo = body(roll(a, "{\"who\":\"COUPLE\",\"mood\":\"" + mood + "\"}").andExpect(status().isOk()));
        assertThat(duo.get("together").asBoolean()).isTrue();
        assertThat(duo.get("unlockPlan").isNull()).isTrue();
        assertThat(duo.get("people")).hasSize(2);
        assertThat(duo.at("/people/0/you").asBoolean()).isTrue();
        assertThat(duo.at("/people/0").has("email")).isFalse();
        assertThat(duo.at("/reasons/0/type").asText()).isEqualTo("GENRE");
        assertThat(duo.at("/reasons/0/genre").asText()).isEqualTo(genre);
        assertThat(duo.at("/reasons/0/people")).hasSize(2);
        assertThat(duo.at("/reasons/1/type").asText()).isEqualTo("SIMILAR");
        assertThat(duo.at("/reasons/1/title").asText()).startsWith("Loved ");
    }

    @Test
    void freeRollsStopAtTheDailyAllowanceAndARollThatFindsNothingIsFree() throws Exception {
        String mood = mood();
        String empty = mood();
        User a = user(SubscriptionPlan.FREE);
        films(mood, 5, "2010", null);
        for (int i = 0; i < 2; i++) {
            roll(a, "{\"mood\":\"" + empty + "\"}").andExpect(status().isNotFound());
        }
        for (int i = 0; i < 3; i++) {
            roll(a, "{\"mood\":\"" + mood + "\"}").andExpect(status().isOk());
        }
        roll(a, "{\"mood\":\"" + mood + "\"}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));
        // The old endpoint shares the same allowance.
        mvc.perform(get("/api/v1/movies/random").header("Authorization", token(a))).andExpect(status().isForbidden());

        // A Solo user is never counted.
        User solo = user(SubscriptionPlan.SOLO);
        for (int i = 0; i < 5; i++) {
            roll(solo, "{\"mood\":\"" + mood + "\"}").andExpect(status().isOk());
        }
    }

    @Test
    void aGroupOnTheGroupPlanBlendsEveryoneAndIsUnlimitedOtherwiseTheCallersTasteAndAllowanceCount() throws Exception {
        String mood = mood();
        User host = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.FREE);
        User c = user(SubscriptionPlan.FREE);
        WatchGroup group = group(host, null);
        members.save(WatchGroupMember.builder().groupId(group.getId()).userId(b.getId()).build());
        members.save(WatchGroupMember.builder().groupId(group.getId()).userId(c.getId()).build());
        List<String> f = films(mood, 3, "2012", null);
        favourite(c, f.get(0), 4.0);
        String path = "/api/v1/surprise/groups/" + group.getId();

        JsonNode locked = body(mvc.perform(post(path).header("Authorization", token(b)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mood\":\"" + mood + "\"}")).andExpect(status().isOk()));
        assertThat(locked.get("mode").asText()).isEqualTo("GROUP");
        assertThat(locked.get("together").asBoolean()).isFalse();
        assertThat(locked.get("unlockPlan").asText()).isEqualTo("GROUP");
        // c saved f0, so the group never gets it.
        assertThat(locked.at("/movie/imdbId").asText()).isNotEqualTo(f.get(0));

        jdbc.update("UPDATE users SET group_plan_slots = 6 WHERE id = ?", host.getId());
        for (int i = 0; i < 4; i++) {
            JsonNode open = body(mvc.perform(post(path).header("Authorization", token(b)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"mood\":\"" + mood + "\"}")).andExpect(status().isOk()));
            assertThat(open.get("together").asBoolean()).isTrue();
            assertThat(open.get("people")).hasSize(3);
        }
        assertThat(jdbc.queryForObject("SELECT coalesce(surprise_me_rolls_today, 0) FROM users WHERE id = ?",
                Integer.class, b.getId())).isEqualTo(1);
    }

    @Test
    void theVectorPathRanksTheFilmBothCanEnjoyAboveTheOneOnlyOneWouldLove() {
        String mood = mood();
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        List<String> f = films(mood, 2, "2000", null);
        insertVector(f.get(0), vector(5, 7));
        insertVector(f.get(1), vector(5));
        List<String> ranked = tx.execute(s -> surpriseRepository.nearest(
                new SurpriseRepository.Scope(List.of(a.getId(), b.getId()), null, null),
                new SurpriseRepository.Constraints(List.of(("gen" + mood).toLowerCase()), null, null, null, List.of()),
                List.of(vector(5), vector(7)), vector(5), 10));
        assertThat(ranked).containsExactly(f.get(0), f.get(1));
    }

    @Test
    void aSurpriseCanStartALiveSwipeWithItOnTheFirstCard() throws Exception {
        String mood = mood();
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        String seed = films(mood, 1, "2018", null).get(0);
        films(mood(), 3, "2011", null);

        JsonNode view = body(mvc.perform(post("/api/v1/live-swipe/sessions").header("Authorization", token(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"COUPLE\",\"seedImdbId\":\"" + seed + "\"}"))
                .andExpect(status().isCreated()));
        assertThat(view.at("/cards/0/imdbId").asText()).isEqualTo(seed);

        mvc.perform(post("/api/v1/live-swipe/sessions").header("Authorization", token(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"COUPLE\",\"seedImdbId\":\"nope\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/live-swipe/sessions").header("Authorization", token(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"COUPLE\",\"seedImdbId\":\"tt0000000\"}"))
                .andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- helpers

    /** A new mood mapped to its own genre "Gen&lt;mood&gt;". */
    private String mood() {
        String mood = "surprise" + SEQ.incrementAndGet();
        jdbc.update("INSERT INTO emotion_genre_maps (id, emotion) VALUES (?, ?)", "map-" + mood, mood);
        jdbc.update("INSERT INTO emotion_genres (emotion_genre_map_id, genre) VALUES (?, ?)", "map-" + mood, "Gen" + mood);
        return mood;
    }

    private List<String> films(String mood, int n, String year, String runtime) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String id = "tt7" + String.format("%06d", SEQ.incrementAndGet());
            jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre, imdb_votes, runtime) "
                    + "VALUES (?, ?, ?, 'movie', ?, '100', ?)", id, "Film " + id, year, "Gen" + mood, runtime);
            ids.add(id);
        }
        return ids;
    }

    private String pickOf(User u, String body) throws Exception {
        return body(roll(u, body).andExpect(status().isOk())).at("/movie/imdbId").asText();
    }

    private void favourite(User u, String imdb, Double rating) {
        jdbc.update("INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, user_rating, created_at) "
                + "VALUES (?, ?, 'x', 'WATCHED', ?, now())", u.getId(), imdb, rating);
    }

    private void skip(User u, String imdb) {
        UUID session = UUID.randomUUID();
        jdbc.update("INSERT INTO live_swipe_sessions (id, kind, created_by, partner_id, status, card_count, created_at, expires_at) "
                + "VALUES (?, 'COUPLE', ?, ?, 'ENDED', 1, now(), now())", session, u.getId(), u.getPartnerId() == null
                ? users.findById(u.getId()).orElseThrow().getPartnerId() : u.getPartnerId());
        long participant = jdbc.queryForObject("INSERT INTO live_swipe_participants (session_id, user_id, joined_at) "
                + "VALUES (?, ?, now()) RETURNING id", Long.class, session, u.getId());
        jdbc.update("INSERT INTO live_swipe_swipes (participant_id, session_id, imdb_id, liked, swiped_at) "
                + "VALUES (?, ?, ?, false, now())", participant, session, imdb);
    }

    private void insertVector(String imdb, String vector) {
        jdbc.update("INSERT INTO vector_store (id, content, metadata, embedding) VALUES (?, 'x', ?::jsonb, ?::vector)",
                UUID.randomUUID(), "{\"imdb_id\":\"" + imdb + "\",\"embedding_model\":\"" + embeddingModel + "\"}", vector);
    }

    private static String vector(int... axes) {
        StringBuilder sb = new StringBuilder("[");
        for (int d = 0; d < 384; d++) {
            final int dim = d;
            boolean on = java.util.Arrays.stream(axes).anyMatch(x -> x == dim);
            sb.append(d > 0 ? "," : "").append(on ? 0.9 : 0.01);
        }
        return sb.append(']').toString();
    }

    private static List<String> manyIds(int n) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add("tt" + (1000 + i));
        }
        return out;
    }

    private ResultActions roll(User u, String body) throws Exception {
        return mvc.perform(post("/api/v1/surprise").header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private User user(SubscriptionPlan plan) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("surprise_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("surprise_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Sam").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(plan).build());
    }

    private WatchGroup group(User owner, Integer slots) {
        if (slots != null) {
            jdbc.update("UPDATE users SET group_plan_slots = ? WHERE id = ?", slots, owner.getId());
        }
        WatchGroup g = groups.save(WatchGroup.builder().name("G").ownerId(owner.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        members.save(WatchGroupMember.builder().groupId(g.getId()).userId(owner.getId()).build());
        return g;
    }

    private void link(User a, User b) {
        jdbc.update("update users set partner_id = ? where id = ?", b.getId(), a.getId());
        jdbc.update("update users set partner_id = ? where id = ?", a.getId(), b.getId());
    }

    private String token(User u) {
        return "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow());
    }
}
