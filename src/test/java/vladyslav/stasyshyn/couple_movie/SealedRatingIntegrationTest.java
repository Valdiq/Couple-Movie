package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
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
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.sealed.SealedRatingService;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-07: sealed post-film ratings. A partner's (or group member's) sealed rating never leaves the server before the
 * reveal, not through the sealed-ratings API and not through the shared list; the last rating reveals all at once and
 * copies them into the open ratings; 7 days without everyone reveals what exists; Duo (couple) or the host's Group
 * plan (group) is needed; pushes go out for "sealed" and "revealed".
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class SealedRatingIntegrationTest {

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
    @MockBean
    private PushNotifier push;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtService jwt;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private CoupleMovieRepository coupleMovies;
    @Autowired private WatchGroupRepository groups;
    @Autowired private WatchGroupMemberRepository members;
    @Autowired private WatchGroupMovieRepository groupMovies;
    @Autowired private SealedRatingService service;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @BeforeEach
    void resetPush() {
        clearInvocations(push);
    }

    @Test
    void anonymousIs401UnlinkedIs404AndFreeCouplesSeeALockedView() throws Exception {
        mvc.perform(get("/api/v1/sealed-ratings/couple")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/sealed-ratings/couple/tt1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":4}")).andExpect(status().isUnauthorized());

        User alone = user(SubscriptionPlan.DUO);
        mvc.perform(get("/api/v1/sealed-ratings/couple").header("Authorization", token(alone)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NO_PARTNER"));

        User a = user(SubscriptionPlan.SOLO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        String film = sharedFilm(a, b);
        mvc.perform(get("/api/v1/sealed-ratings/couple").header("Authorization", token(a)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entitled").value(false))
                .andExpect(jsonPath("$.unlockPlan").value("DUO")).andExpect(jsonPath("$.rounds").isEmpty());
        seal(a, film, "{\"rating\":4}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PLAN_REQUIRED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sealed_ratings WHERE user_id = ?", Integer.class,
                a.getId())).isZero();
    }

    @Test
    void aSealedRatingStaysHiddenFromThePartnerUntilBothRatedThenBothAreRevealed() throws Exception {
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        String film = sharedFilm(a, b);

        JsonNode mine = body(seal(a, film, "{\"rating\":4.5,\"note\":\"  Loved the\\nending  \"}")
                .andExpect(status().isOk()));
        assertThat(mine.get("state").asText()).isEqualTo("SEALED");
        assertThat(mine.at("/people/0/me").asBoolean()).isTrue();
        assertThat(mine.at("/people/0/rating").asDouble()).isEqualTo(4.5);
        assertThat(mine.at("/people/0/note").asText()).isEqualTo("Loved the ending");
        assertThat(mine.at("/people/1/sealed").asBoolean()).isFalse();
        verify(push).notify(eq(b.getId()), eq(PushCategory.SEALED_RATING), anyMap(), anyString(), anyString());

        // The partner (covered by a's Duo) sees that a sealed, never the value or the note.
        String seen = content(mvc.perform(get("/api/v1/sealed-ratings/couple").header("Authorization", token(b)))
                .andExpect(status().isOk()));
        JsonNode view = json.readTree(seen);
        assertThat(view.get("entitled").asBoolean()).isTrue();
        JsonNode other = view.at("/rounds/0/people/1");
        assertThat(other.get("userId").asLong()).isEqualTo(a.getId());
        assertThat(other.get("sealed").asBoolean()).isTrue();
        assertThat(other.get("rating").isNull()).isTrue();
        assertThat(other.get("note").isNull()).isTrue();
        assertThat(seen).doesNotContain("Loved the ending");
        // ... and not through the shared list either: nothing was copied to the open ratings yet.
        String list = content(mvc.perform(get("/api/v1/couple/movies").header("Authorization", token(b)))
                .andExpect(status().isOk()));
        assertThat(json.readTree(list).at("/0/partnerRating").isNull()).isTrue();
        assertThat(json.readTree(list).at("/0/watchStatus").asText()).isEqualTo("WATCHED");

        // Re-sealing before the reveal changes the value and does not notify again.
        clearInvocations(push);
        seal(a, film, "{\"rating\":4}").andExpect(status().isOk());
        verify(push, never()).notify(eq(b.getId()), eq(PushCategory.SEALED_RATING), anyMap(), anyString(), anyString());

        JsonNode revealed = body(seal(b, film, "{\"rating\":\"3\",\"note\":\"Too long\"}").andExpect(status().isOk()));
        assertThat(revealed.get("state").asText()).isEqualTo("REVEALED");
        assertThat(revealed.get("timedOut").asBoolean()).isFalse();
        assertThat(revealed.at("/people/1/rating").asDouble()).isEqualTo(4.0);
        verify(push).notify(eq(a.getId()), eq(PushCategory.RATINGS_REVEALED), anyMap(), anyString(), anyString());
        verify(push, never()).notify(eq(b.getId()), eq(PushCategory.RATINGS_REVEALED), anyMap(), anyString(), anyString());

        JsonNode aView = body(mvc.perform(get("/api/v1/sealed-ratings/couple").header("Authorization", token(a))));
        assertThat(aView.at("/rounds/0/people/1/note").asText()).isEqualTo("Too long");
        assertThat(aView.at("/rounds/0/people/1/rating").asDouble()).isEqualTo(3.0);

        // The reveal feeds the open ratings (taste score, recommendations).
        CoupleMovie row = coupleMovies.findByCoupleKeyAndImdbId(CoupleMovie.buildCoupleKey(a.getId(), b.getId()), film)
                .orElseThrow();
        assertThat(rating(row, a)).isEqualTo(4.0);
        assertThat(rating(row, b)).isEqualTo(3.0);

        seal(a, film, "{\"rating\":5}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REVEALED"));
    }

    @Test
    void badInputIs400AndAFilmOffTheListIs404() throws Exception {
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        String film = sharedFilm(a, b);
        for (String bad : List.of("{}", "{\"rating\":0}", "{\"rating\":5.5}", "{\"rating\":4.3}", "{\"rating\":\"x\"}",
                "{\"rating\":null}", "{\"rating\":4,\"note\":7}", "{\"rating\":4,\"note\":\"" + "n".repeat(141) + "\"}")) {
            seal(a, film, bad).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/sealed-ratings/couple/" + film).header("Authorization", token(a))
                .contentType(MediaType.APPLICATION_JSON).content("not json")).andExpect(status().isBadRequest());
        seal(a, "tt0000000", "{\"rating\":4}").andExpect(status().isNotFound());
        seal(a, film, "{\"rating\":0.5,\"note\":\"" + "n".repeat(140) + "\"}").andExpect(status().isOk());
    }

    @Test
    void afterSevenDaysWhatExistsIsRevealedOnce() throws Exception {
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        String film = sharedFilm(a, b);
        seal(a, film, "{\"rating\":2.5}").andExpect(status().isOk());
        jdbc.update("UPDATE sealed_rating_rounds r SET reveal_due_at = now() - interval '1 minute' FROM couple_movies cm "
                + "WHERE cm.id = r.couple_movie_id AND cm.imdb_id = ?", film);

        assertThat(service.nextDue()).as("the timer wakes for it").hasValueSatisfying(t -> assertThat(t).isBefore(Instant.now()));
        service.revealOverdueRounds();
        service.revealOverdueRounds();
        assertThat(service.nextDue()).as("and rests once it is revealed").matches(t -> t.isEmpty() || t.get().isAfter(Instant.now()));

        verify(push, times(1)).notify(eq(a.getId()), eq(PushCategory.RATINGS_REVEALED), anyMap(), anyString(), anyString());
        verify(push, times(1)).notify(eq(b.getId()), eq(PushCategory.RATINGS_REVEALED), anyMap(), anyString(), anyString());
        JsonNode view = body(mvc.perform(get("/api/v1/sealed-ratings/couple").header("Authorization", token(b))));
        assertThat(view.at("/rounds/0/state").asText()).isEqualTo("REVEALED");
        assertThat(view.at("/rounds/0/timedOut").asBoolean()).isTrue();
        assertThat(view.at("/rounds/0/people/0/sealed").asBoolean()).isFalse();
        assertThat(view.at("/rounds/0/people/1/rating").asDouble()).isEqualTo(2.5);
        CoupleMovie row = coupleMovies.findByCoupleKeyAndImdbId(CoupleMovie.buildCoupleKey(a.getId(), b.getId()), film)
                .orElseThrow();
        assertThat(rating(row, a)).isEqualTo(2.5);
        assertThat(rating(row, b)).isNull();
    }

    @Test
    void anOverdueRoundIsRevealedWhenTheListIsRead() throws Exception {
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        String film = sharedFilm(a, b);
        seal(a, film, "{\"rating\":3}").andExpect(status().isOk());
        jdbc.update("UPDATE sealed_rating_rounds r SET reveal_due_at = now() - interval '1 minute' FROM couple_movies cm "
                + "WHERE cm.id = r.couple_movie_id AND cm.imdb_id = ?", film);
        JsonNode view = body(mvc.perform(get("/api/v1/sealed-ratings/couple").header("Authorization", token(b))));
        assertThat(view.at("/rounds/0/state").asText()).isEqualTo("REVEALED");
        assertThat(view.at("/rounds/0/people/1/rating").asDouble()).isEqualTo(3.0);
    }

    @Test
    void bothSealingAtTheSameTimeRevealExactlyOnce() throws Exception {
        User a = user(SubscriptionPlan.DUO);
        User b = user(SubscriptionPlan.FREE);
        link(a, b);
        String film = sharedFilm(a, b);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Integer>> calls = List.of(
                    () -> seal(a, film, "{\"rating\":4}").andReturn().getResponse().getStatus(),
                    () -> seal(b, film, "{\"rating\":5}").andReturn().getResponse().getStatus());
            for (Future<Integer> f : pool.invokeAll(calls)) {
                assertThat(f.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdown();
        }
        verify(push, times(1)).notify(any(Long.class), eq(PushCategory.RATINGS_REVEALED), anyMap(), anyString(), anyString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sealed_rating_rounds r JOIN couple_movies cm "
                + "ON cm.id = r.couple_movie_id WHERE cm.imdb_id = ? AND r.revealed_at IS NOT NULL", Integer.class, film))
                .isEqualTo(1);
    }

    @Test
    void aGroupNeedsTheHostsGroupPlanAndRevealsWhenEveryMemberRated() throws Exception {
        User host = user(SubscriptionPlan.FREE);
        User b = user(SubscriptionPlan.DUO);
        User c = user(SubscriptionPlan.FREE);
        User outsider = user(SubscriptionPlan.DUO);
        WatchGroup group = groups.save(WatchGroup.builder().name("Friday").ownerId(host.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        for (User u : List.of(host, b, c)) {
            members.save(WatchGroupMember.builder().groupId(group.getId()).userId(u.getId()).build());
        }
        String film = "tt7" + String.format("%06d", SEQ.incrementAndGet());
        WatchGroupMovie gm = groupMovies.save(WatchGroupMovie.builder().groupId(group.getId()).imdbId(film)
                .title("Group Film").addedByUserId(host.getId()).build());
        String base = "/api/v1/sealed-ratings/groups/" + group.getId();

        // Without the host's Group plan: locked (b's own Duo does not count in a group).
        mvc.perform(get(base).header("Authorization", token(b))).andExpect(jsonPath("$.entitled").value(false))
                .andExpect(jsonPath("$.unlockPlan").value("GROUP"));
        groupSeal(b, base, film, "{\"rating\":4}").andExpect(status().isForbidden());

        host.setGroupPlanSlots(6);
        users.save(host);
        mvc.perform(get(base).header("Authorization", token(outsider))).andExpect(status().isNotFound());
        groupSeal(outsider, base, film, "{\"rating\":1}").andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/sealed-ratings/groups/abc").header("Authorization", token(b)))
                .andExpect(status().isBadRequest());

        groupSeal(host, base, film, "{\"rating\":4,\"note\":\"host secret\"}").andExpect(status().isOk());
        groupSeal(b, base, film, "{\"rating\":2}").andExpect(status().isOk());
        String seen = content(mvc.perform(get(base).header("Authorization", token(c))).andExpect(status().isOk()));
        assertThat(seen).doesNotContain("host secret");
        JsonNode round = json.readTree(seen).at("/rounds/0");
        assertThat(round.get("state").asText()).isEqualTo("SEALED");
        round.get("people").forEach(p -> assertThat(p.get("rating").isNull()).isTrue());
        // The group's open ratings do not show sealed values either.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM watch_group_movie_ratings WHERE group_movie_id = ? "
                + "AND rating IS NOT NULL", Integer.class, gm.getId())).isZero();

        JsonNode done = body(groupSeal(c, base, film, "{\"rating\":5}").andExpect(status().isOk()));
        assertThat(done.get("state").asText()).isEqualTo("REVEALED");
        assertThat(done.get("people")).hasSize(3);
        assertThat(jdbc.queryForList("SELECT rating FROM watch_group_movie_ratings WHERE group_movie_id = ? "
                + "ORDER BY rating", Double.class, gm.getId())).containsExactly(2.0, 4.0, 5.0);
        verify(push).notify(eq(host.getId()), eq(PushCategory.RATINGS_REVEALED), anyMap(), anyString(), anyString());
        verify(push, never()).notify(eq(c.getId()), eq(PushCategory.RATINGS_REVEALED), anyMap(), anyString(), anyString());
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions seal(User u, String film, String body) throws Exception {
        return mvc.perform(post("/api/v1/sealed-ratings/couple/" + film).header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions groupSeal(User u, String base, String film, String body) throws Exception {
        return mvc.perform(post(base + "/" + film).header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String sharedFilm(User a, User b) {
        String film = "tt7" + String.format("%06d", SEQ.incrementAndGet());
        coupleMovies.save(CoupleMovie.builder().coupleKey(CoupleMovie.buildCoupleKey(a.getId(), b.getId()))
                .imdbId(film).title("Shared " + film).addedByUserId(a.getId()).userYouAdded(true).partnerAdded(true)
                .build());
        return film;
    }

    private static Double rating(CoupleMovie row, User u) {
        if (u.getId().equals(row.getUser1Id())) {
            return row.getUser1Rating();
        }
        return u.getId().equals(row.getUser2Id()) ? row.getUser2Rating() : null;
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(content(result));
    }

    private static String content(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private User user(SubscriptionPlan plan) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("sealed_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("sealed_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Sealer").lastName("Tester").role(Role.USER).isVerified(true)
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
