package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeHub;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeService;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-02: live swipe sessions. Two partners (and a group) swipe one stored deck, a film everyone who joined liked is a
 * match, free plans get 2 sessions a week with 30 cards, filters need Duo or the Group plan, only participants see a
 * session, sessions expire, and changes reach other instances through Postgres NOTIFY. The poller is slowed down here
 * so the NOTIFY path is what delivers events in {@link #aNotifyFromAnotherInstanceReachesLocalStreams()}.
 */
@SpringBootTest(properties = {"app.live-swipe.poll-interval-ms=600000", "app.live-swipe.deck-size=60"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class LiveSwipeIntegrationTest {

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
    @Autowired private LiveSwipeService service;
    @Autowired private LiveSwipeHub hub;

    @Value("${app.ai.embedding.model-id}")
    private String embeddingModel;

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final int CATALOGUE = 50;

    @BeforeEach
    void catalogue() {
        // 50 films: even ones are comedies from the 1990s, odd ones dramas from the 2010s; one series is never dealt.
        for (int i = 0; i < CATALOGUE; i++) {
            boolean comedy = i % 2 == 0;
            jdbc.update("""
                    INSERT INTO movies (imdb_id, title, year_val, type, genre, runtime, imdb_rating, imdb_votes, plot)
                    VALUES (?, ?, ?, 'movie', ?, ?, 7.0, ?, 'A plot') ON CONFLICT (imdb_id) DO NOTHING
                    """, film(i), "Film " + i, comedy ? "1995" : "2015", comedy ? "Comedy, Romance" : "Drama",
                    comedy ? "95 min" : "150 min", String.valueOf(1000 + i));
        }
        jdbc.update("""
                INSERT INTO movies (imdb_id, title, year_val, type, genre, imdb_votes)
                VALUES ('tt7799999', 'A Series', '2020', 'series', 'Comedy', '999999') ON CONFLICT (imdb_id) DO NOTHING
                """);
    }

    @Test
    void cardsMatchesAndTheEventStreamUseTheLanguageOfTheRequest() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        String id = body(start(alice, "{}")).get("id").asText();
        String card = deck(id).get(0);
        String english = jdbc.queryForObject("SELECT title FROM movies WHERE imdb_id = ?", String.class, card);
        jdbc.update("INSERT INTO movie_translations (imdb_id, language, title, source) VALUES (?, 'uk', 'Живий фільм', 'TMDB')", card);

        JsonNode uk = body(mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + id), alice).header("Accept-Language", "uk")));
        assertThat(uk.at("/cards/0/title").asText()).isEqualTo("Живий фільм");
        assertThat(uk.at("/cards/0/originalTitle").asText()).isEqualTo(english);
        assertThat(cards(uk)).isEqualTo(deck(id));
        assertThat(body(mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + id), alice))).at("/cards/0/title").asText())
                .isEqualTo(english);

        join(bob, id);
        swipe(alice, id, card, true);
        swipe(bob, id, card, true).andExpect(jsonPath("$.match").value(true));
        var response = mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + id + "/events"), alice)
                .header("Accept-Language", "uk")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).contains("Живий фільм");
    }

    @Test
    void twoPartnersSwipeTheSameDeckAndBothSeeTheMatch() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);

        JsonNode started = body(start(alice, "{}").andExpect(status().isCreated()));
        String id = started.get("id").asText();
        List<String> deck = cards(started);
        assertThat(deck).hasSize(30).doesNotHaveDuplicates().doesNotContain("tt7799999");
        assertThat(started.at("/shared/participants")).hasSize(1);

        // Bob finds the session, joins on his phone and gets the same deck in the same order.
        JsonNode open = body(mvc.perform(auth(get("/api/v1/live-swipe/sessions/open"), bob)).andExpect(status().isOk()));
        assertThat(open).hasSize(1);
        assertThat(open.get(0).get("id").asText()).isEqualTo(id);
        assertThat(open.get(0).get("joined").asBoolean()).isFalse();
        JsonNode joined = body(join(bob, id).andExpect(status().isOk()));
        assertThat(cards(joined)).isEqualTo(deck);

        String first = deck.get(0);
        swipe(alice, id, first, true).andExpect(jsonPath("$.match").value(false));
        swipe(bob, id, deck.get(1), false).andExpect(jsonPath("$.match").value(false));
        swipe(bob, id, first, true).andExpect(jsonPath("$.match").value(true))
                .andExpect(jsonPath("$.matched.film.imdbId").value(first));
        // A repeated answer changes nothing.
        swipe(bob, id, first, false).andExpect(jsonPath("$.match").value(true));

        JsonNode view = body(mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + id), alice)).andExpect(status().isOk()));
        assertThat(view.at("/shared/matches/0/film/imdbId").asText()).isEqualTo(first);
        assertThat(view.at("/mySwipes/" + first).asBoolean()).isTrue();
        assertThat(view.at("/shared/participants")).hasSize(2);

        // One tap puts the match on the shared list, chosen by both.
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/matches/" + first + "/list"), alice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.list").value("COUPLE"));
        Boolean both = jdbc.queryForObject("SELECT user_you_added AND partner_added FROM couple_movies "
                + "WHERE couple_key = ? AND imdb_id = ?", Boolean.class, CoupleMovie.buildCoupleKey(alice.getId(), bob.getId()), first);
        assertThat(both).isTrue();
        // A card that is not a match cannot be added this way.
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/matches/" + deck.get(1) + "/list"), alice))
                .andExpect(status().isNotFound());
        // A film outside the deck cannot be swiped.
        swipe(alice, id, "tt0000001", true).andExpect(status().isBadRequest());
    }

    @Test
    void filmsAnyoneWatchedOrRatedAreLeftOut() throws Exception {
        User alice = user(SubscriptionPlan.DUO);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10; i++) {
            seen.add(film(i));
            if (i % 2 == 0) {
                favourite(alice, film(i), "WATCHED", null);
            } else {
                favourite(bob, film(i), "PLAN_TO_WATCH", 4.0);
            }
        }
        jdbc.update("INSERT INTO couple_movies (couple_key, imdb_id, title, added_by_user_id, watch_status, user_you_added) "
                + "VALUES (?, ?, 'x', ?, 'WATCHED', true)", CoupleMovie.buildCoupleKey(alice.getId(), bob.getId()), film(10), bob.getId());
        seen.add(film(10));

        List<String> deck = cards(body(start(alice, "{}").andExpect(status().isCreated())));
        assertThat(deck).hasSize(CATALOGUE - seen.size()).doesNotContainAnyElementsOf(seen);
    }

    @Test
    void freePlansGetTwoSessionsAWeekAndNoFilters() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        start(alice, "{}").andExpect(status().isCreated());
        start(alice, "{}").andExpect(status().isCreated());
        start(alice, "{}").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));
        // The partner has an allowance of their own.
        start(bob, "{}").andExpect(status().isCreated());
        // Filters are a Duo feature; a refused request does not use up the allowance.
        start(bob, "{\"filters\":{\"genres\":[\"Comedy\"]}}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("LIVE_SWIPE_FILTERS_LOCKED"));
        start(bob, "{}").andExpect(status().isCreated());
        // Starting a new session ends the couple's previous one.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_sessions WHERE status = 'ACTIVE' "
                + "AND created_by IN (?, ?)", Integer.class, alice.getId(), bob.getId())).isEqualTo(1);
    }

    @Test
    void duoHasNoWeeklyLimitALongerDeckAndFilters() throws Exception {
        User alice = user(SubscriptionPlan.DUO);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        for (int i = 0; i < 3; i++) {
            start(alice, "{}").andExpect(status().isCreated());
        }
        // Bob is covered by Alice's Duo.
        assertThat(cards(body(start(bob, "{}").andExpect(status().isCreated())))).hasSize(CATALOGUE);

        JsonNode filtered = body(start(alice, "{\"filters\":{\"genres\":[\"Comedy\"],\"yearFrom\":1990,\"yearTo\":1999,"
                + "\"maxRuntime\":100}}").andExpect(status().isCreated()));
        assertThat(cards(filtered)).hasSize(CATALOGUE / 2).allMatch(id -> Integer.parseInt(id.substring(6)) % 2 == 0);
        assertThat(filtered.at("/filters/genres/0").asText()).isEqualTo("Comedy");
        start(alice, "{\"filters\":{\"maxRuntime\":60}}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LIVE_SWIPE_NO_FILMS"));
        start(alice, "{\"filters\":{\"yearFrom\":2020,\"yearTo\":2000}}").andExpect(status().isBadRequest());
        start(alice, "{\"kind\":\"PARTY\"}").andExpect(status().isBadRequest());
    }

    @Test
    void seriesDecksAreOpenToEveryPlanAndHoldOnlySeries() throws Exception {
        // F-10: films stay the default; "series" or "all" is not a paid filter.
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        assertThat(cards(body(start(alice, "{}").andExpect(status().isCreated())))).doesNotContain("tt7799999");
        JsonNode series = body(start(alice, "{\"filters\":{\"content\":\"series\"}}").andExpect(status().isCreated()));
        assertThat(cards(series)).containsExactly("tt7799999");
        assertThat(series.at("/cards/0/type").asText()).isEqualTo("series");
        assertThat(series.at("/filters/content").asText()).isEqualTo("series");
        start(bob, "{\"filters\":{\"content\":\"all\"}}").andExpect(status().isCreated());
        User carol = user(SubscriptionPlan.DUO);
        link(carol, user(SubscriptionPlan.FREE));
        assertThat(cards(body(start(carol, "{\"filters\":{\"content\":\"all\"}}").andExpect(status().isCreated()))))
                .contains("tt7799999").hasSize(CATALOGUE + 1);
        start(bob, "{\"filters\":{\"content\":\"episodes\"}}").andExpect(status().isBadRequest());
        // Genres are still a Duo filter, with or without a content type.
        start(bob, "{\"filters\":{\"content\":\"series\",\"genres\":[\"Comedy\"]}}").andExpect(status().isForbidden());
    }

    @Test
    void onlyParticipantsCanSeeOrUseASession() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        User eve = user(SubscriptionPlan.DUO);
        link(alice, bob);
        String id = body(start(alice, "{}")).get("id").asText();
        String card = deck(id).get(0);

        for (MockHttpServletRequestBuilder req : List.of(
                get("/api/v1/live-swipe/sessions/" + id),
                get("/api/v1/live-swipe/sessions/" + id + "/events"),
                post("/api/v1/live-swipe/sessions/" + id + "/join"),
                post("/api/v1/live-swipe/sessions/" + id + "/end"),
                post("/api/v1/live-swipe/sessions/" + id + "/matches/" + card + "/list"))) {
            mvc.perform(auth(req, eve)).andExpect(status().isNotFound());
        }
        swipe(eve, id, card, true).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/live-swipe/sessions/" + id)).andExpect(status().isUnauthorized());
        assertThat(body(mvc.perform(auth(get("/api/v1/live-swipe/sessions/open"), eve)))).isEmpty();
        // The partner must join before reading; only the starter ends the session.
        mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + id), bob)).andExpect(status().isNotFound());
        join(bob, id).andExpect(status().isOk());
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/end"), bob)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/live-swipe/sessions/not-a-uuid").header("Authorization", token(alice)))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_participants WHERE session_id = ?::uuid",
                Integer.class, id)).isEqualTo(2);
    }

    @Test
    void sessionsExpireAndTheStarterCanEndThem() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        String id = body(start(alice, "{}")).get("id").asText();
        String card = deck(id).get(0);

        jdbc.update("UPDATE live_swipe_sessions SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid", id);
        join(bob, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LIVE_SWIPE_ENDED"));
        swipe(alice, id, card, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LIVE_SWIPE_ENDED"));
        assertThat(body(mvc.perform(auth(get("/api/v1/live-swipe/sessions/open"), bob)))).isEmpty();
        mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + id), alice)).andExpect(jsonPath("$.shared.status").value("ENDED"));

        String second = body(start(alice, "{}")).get("id").asText();
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + second + "/end"), alice)).andExpect(status().isNoContent());
        swipe(alice, second, deck(second).get(0), true).andExpect(status().isConflict());
    }

    @Test
    void inAGroupEveryoneWhoJoinedMustLikeTheFilm() throws Exception {
        User host = user(SubscriptionPlan.FREE);
        host.setGroupPlanSlots(6);
        users.save(host);
        User b = user(SubscriptionPlan.FREE);
        User c = user(SubscriptionPlan.FREE);
        User outsider = user(SubscriptionPlan.FREE);
        WatchGroup group = groups.save(WatchGroup.builder().name("Friday").ownerId(host.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        for (User u : List.of(host, b, c)) {
            members.save(WatchGroupMember.builder().groupId(group.getId()).userId(u.getId()).build());
        }
        // A free member starts it; the host's Group plan lifts the limits and allows filters.
        JsonNode started = body(start(b, "{\"kind\":\"GROUP\",\"groupKey\":\"" + group.getGroupKey()
                + "\",\"filters\":{\"genres\":[\"Drama\"]}}").andExpect(status().isCreated()));
        String id = started.get("id").asText();
        assertThat(cards(started)).hasSize(CATALOGUE / 2);
        start(outsider, "{\"kind\":\"GROUP\",\"groupKey\":\"" + group.getGroupKey() + "\"}").andExpect(status().isNotFound());
        join(outsider, id).andExpect(status().isNotFound());
        join(host, id).andExpect(status().isOk());
        join(c, id).andExpect(status().isOk());

        String card = cards(started).get(0);
        swipe(b, id, card, true).andExpect(jsonPath("$.match").value(false));
        swipe(host, id, card, true).andExpect(jsonPath("$.match").value(false));
        swipe(c, id, card, true).andExpect(jsonPath("$.match").value(true));
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/matches/" + card + "/list"), c))
                .andExpect(status().isOk()).andExpect(jsonPath("$.list").value("GROUP"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM watch_group_movies WHERE group_id = ? AND imdb_id = ?",
                Integer.class, group.getId(), card)).isEqualTo(1);
    }

    @Test
    void twoLastRightSwipesAtTheSameTimeMakeExactlyOneMatch() throws Exception {
        for (int round = 0; round < 5; round++) {
            User alice = user(SubscriptionPlan.DUO);
            User bob = user(SubscriptionPlan.FREE);
            link(alice, bob);
            UUID id = UUID.fromString(body(start(alice, "{}")).get("id").asText());
            join(bob, id.toString()).andExpect(status().isOk());
            String card = deck(id.toString()).get(0);

            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            List<Future<LiveSwipeService.SwipeResult>> results = new ArrayList<>();
            for (User u : List.of(alice, bob)) {
                results.add(pool.submit(() -> {
                    go.await();
                    return service.swipe(users.findById(u.getId()).orElseThrow(), id,
                            new LiveSwipeService.SwipeRequest(card, true));
                }));
            }
            go.countDown();
            int matched = 0;
            for (Future<LiveSwipeService.SwipeResult> f : results) {
                matched += f.get(20, TimeUnit.SECONDS).match() ? 1 : 0;
            }
            pool.shutdown();
            assertThat(matched).as("the later of the two swipes sees the match").isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_matches WHERE session_id = ?",
                    Integer.class, id)).isEqualTo(1);
        }
    }

    @Test
    void everyChangeIsAnnouncedToOtherInstancesThroughNotify() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        String id = body(start(alice, "{}")).get("id").asText();

        // Another instance: its own connection, listening.
        try (Connection other = DriverManager.getConnection(postgres.getJdbcUrl(), "test", "test")) {
            try (Statement st = other.createStatement()) {
                st.execute("LISTEN live_swipe");
            }
            join(bob, id).andExpect(status().isOk());
            swipe(bob, id, deck(id).get(0), true).andExpect(status().isOk());
            List<String> payloads = new ArrayList<>();
            long until = System.currentTimeMillis() + 5000;
            while (payloads.size() < 2 && System.currentTimeMillis() < until) {
                PGNotification[] got = other.unwrap(PGConnection.class).getNotifications(500);
                if (got != null) {
                    for (PGNotification n : got) {
                        payloads.add(n.getParameter());
                    }
                }
            }
            assertThat(payloads).containsExactly(id, id);
        }
    }

    @Test
    void aNotifyFromAnotherInstanceReachesLocalStreams() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        UUID id = UUID.fromString(body(start(alice, "{}")).get("id").asText());
        assertThat(hub.isListening()).as("no connection without open streams, so the database can sleep").isFalse();

        BlockingQueue<LiveSwipeService.Shared> received = new LinkedBlockingQueue<>();
        LiveSwipeHub.Subscriber stream = new LiveSwipeHub.Subscriber() {
            @Override
            public boolean deliver(LiveSwipeService.Shared state) {
                received.add(state);
                return true;
            }

            @Override
            public boolean heartbeat() {
                return true;
            }
        };
        LiveSwipeService.Shared before = service.shared(id).orElseThrow();
        hub.subscribe(id, stream, before.version());
        try {
            awaitListening(true);
            // Another instance records Bob's join and notifies; this instance pushes the new state at once
            // (the poller runs every 10 minutes in this test, so only NOTIFY can deliver it in time).
            try (Connection other = DriverManager.getConnection(postgres.getJdbcUrl(), "test", "test")) {
                other.setAutoCommit(false);
                try (Statement st = other.createStatement()) {
                    st.executeUpdate("INSERT INTO live_swipe_participants (session_id, user_id, joined_at) VALUES ('"
                            + id + "', " + bob.getId() + ", now())");
                    st.executeUpdate("UPDATE live_swipe_sessions SET version = version + 1 WHERE id = '" + id + "'");
                    st.execute("SELECT pg_notify('live_swipe', '" + id + "')");
                }
                other.commit();
            }
            // A late NOTIFY of the start itself may arrive first with the same state; clients keep the newest
            // version, so skip anything not newer than what the stream began with.
            LiveSwipeService.Shared pushed = received.poll(5, TimeUnit.SECONDS);
            while (pushed != null && pushed.version() <= before.version()) {
                pushed = received.poll(5, TimeUnit.SECONDS);
            }
            assertThat(pushed).as("state pushed after the other instance's NOTIFY").isNotNull();
            assertThat(pushed.participants()).hasSize(2);
            assertThat(pushed.version()).isGreaterThan(before.version());

            // Polling fallback: a change whose NOTIFY was lost is still pushed by the next poll.
            jdbc.update("UPDATE live_swipe_sessions SET version = version + 1 WHERE id = ?", id);
            received.clear();
            hub.poll();
            LiveSwipeService.Shared polled = received.poll(5, TimeUnit.SECONDS);
            assertThat(polled).as("state pushed by the poll").isNotNull();
            assertThat(polled.version()).isEqualTo(pushed.version() + 1);
        } finally {
            hub.unsubscribe(id, stream);
        }
        awaitListening(false);
    }

    private void awaitListening(boolean expected) throws InterruptedException {
        long until = System.currentTimeMillis() + 10_000;
        while (hub.isListening() != expected && System.currentTimeMillis() < until) {
            Thread.sleep(100);
        }
        assertThat(hub.isListening()).isEqualTo(expected);
    }

    @Test
    void theDeckLeansOnBothPartnersTastes() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        // Ten little-known films close to what both partners loved, and the two loved (already rated) films.
        List<String> close = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String imdb = "tt78" + UUID.randomUUID().toString().substring(0, 6);
            jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre, imdb_votes) "
                    + "VALUES (?, 'Close', '2001', 'movie', 'Drama', '1')", imdb);
            jdbc.update("INSERT INTO vector_store (id, content, metadata, embedding) VALUES (?, 'x', ?::jsonb, ?::vector)",
                    UUID.randomUUID(), "{\"imdb_id\":\"" + imdb + "\",\"embedding_model\":\"" + embeddingModel + "\"}",
                    vector(i < 2 ? 0 : i % 2 == 0 ? 0 : 1, 0.9 + i * 0.001));
            close.add(imdb);
        }
        favourite(alice, close.get(0), "WATCHED", 5.0);
        favourite(bob, close.get(1), "WATCHED", 5.0);

        try {
            List<String> deck = cards(body(start(alice, "{}").andExpect(status().isCreated())));
            assertThat(deck).hasSize(30).doesNotContain(close.get(0), close.get(1))
                    .containsAll(close.subList(2, close.size()));
        } finally {
            // Other tests count the catalogue.
            jdbc.update("DELETE FROM live_swipe_sessions WHERE created_by = ?", alice.getId());
            jdbc.update("DELETE FROM user_favorites WHERE user_id IN (?, ?)", alice.getId(), bob.getId());
            jdbc.update("DELETE FROM vector_store WHERE metadata ->> 'imdb_id' LIKE 'tt78%'");
            jdbc.update("DELETE FROM movies WHERE imdb_id LIKE 'tt78%'");
        }
    }

    // ---------------------------------------------------------------- helpers

    private static String film(int i) {
        return String.format("tt77%04d", i);
    }

    /** A 384-dimension unit-ish vector pointing mostly along {@code axis}. */
    private static String vector(int axis, double weight) {
        StringBuilder sb = new StringBuilder("[");
        for (int d = 0; d < 384; d++) {
            sb.append(d > 0 ? "," : "").append(d == axis ? weight : d == 2 ? 0.1 : 0.0);
        }
        return sb.append(']').toString();
    }

    private void favourite(User u, String imdb, String status, Double rating) {
        jdbc.update("INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, user_rating, created_at) "
                + "VALUES (?, ?, 'x', ?, ?, now())", u.getId(), imdb, status, rating);
    }

    private ResultActions start(User u, String body) throws Exception {
        return mvc.perform(auth(post("/api/v1/live-swipe/sessions"), u).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions join(User u, String id) throws Exception {
        return mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/join"), u));
    }

    private ResultActions swipe(User u, String id, String imdb, boolean liked) throws Exception {
        return mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/swipes"), u)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"imdbId\":\"" + imdb + "\",\"liked\":" + liked + "}"));
    }

    private List<String> deck(String id) {
        return jdbc.queryForList("SELECT imdb_id FROM live_swipe_cards WHERE session_id = ?::uuid ORDER BY position",
                String.class, id);
    }

    private static List<String> cards(JsonNode view) {
        List<String> out = new ArrayList<>();
        view.get("cards").forEach(c -> out.add(c.get("imdbId").asText()));
        return out;
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private User user(SubscriptionPlan plan) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("swipe_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("swipe_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Swiper").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(plan).build());
    }

    private void link(User a, User b) {
        jdbc.update("update users set partner_id = ? where id = ?", b.getId(), a.getId());
        jdbc.update("update users set partner_id = ? where id = ?", a.getId(), b.getId());
    }

    private String token(User u) {
        return "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User u) {
        return req.header("Authorization", token(u));
    }
}
