package vladyslav.stasyshyn.couple_movie;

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
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedNotifier;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-08: the personal, Couple and Group Wrapped. The numbers on fixed fixtures (films, hours, genres, matches, the widest sealed
 * rating gap, the score trend, vote winners, nights), only the couple or the group can open it, the free plan gets
 * the short version with locked cards that carry no data, no notes or emails leak, the period rules, the trigger that
 * dates watched films, and the December push going out once across two schedulers.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class WrappedIntegrationTest {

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

    private static final AtomicInteger SEQ = new AtomicInteger();

    @MockBean
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;
    @MockBean
    private PushNotifier push;

    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwt;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private WatchGroupRepository groups;
    @Autowired private WatchGroupMemberRepository members;
    @Autowired private CoupleMovieRepository coupleMovies;
    @Autowired private WrappedNotifier notifier;

    @BeforeEach
    void resetPushAndSeedMoods() {
        clearInvocations(push);
        jdbc.update("INSERT INTO emotion_genre_maps (id, emotion) VALUES ('wrapped-1', 'thoughtful'), ('wrapped-2', 'tense') ON CONFLICT DO NOTHING");
        if (jdbc.queryForObject("SELECT count(*) FROM emotion_genres WHERE emotion_genre_map_id LIKE 'wrapped-%'", Integer.class) == 0) {
            jdbc.update("INSERT INTO emotion_genres (emotion_genre_map_id, genre) VALUES ('wrapped-1', 'Drama'), ('wrapped-2', 'Thriller')");
        }
    }

    // ------------------------------------------------------------------ stats

    /** A couple's 2024 with everything in it, plus noise that must not count. */
    private record Year(Couple c, String sciFi, String drama, String comedy, String night, String matchTwice,
                        String matchOnce) {
    }

    private Year fixtures() {
        Couple c = couple();
        Couple other = couple();
        String sciFi = film("Static Orbit", "1999", "Sci-Fi, Drama", "120 min");
        String drama = film("Quiet Harbour", "2023", "Drama", "90 min");
        String comedy = film("Laugh Lines", "2024", "Comedy", "N/A");
        String night = film("Night Train", "1985", "Thriller", "100 min");
        String old = film("Last Year Film", "2001", "Horror", "95 min");
        String matchTwice = film("Swipe Star", "2010", "Romance", "110 min");
        String matchOnce = film("Swipe Once", "2011", "Romance", "110 min");

        long sciFiRow = listed(c, sciFi, "WATCHED", at(2024, 3, 2), 5.0, 1.5);
        listed(c, drama, "WATCHED", at(2024, 7, 9), 4.0, 3.5);
        listed(c, comedy, "WATCHED", at(2024, 12, 30), null, null);
        listed(c, old, "WATCHED", at(2023, 12, 31), 1.0, 5.0);
        listed(c, matchTwice, "WATCHLIST", null, null, null);
        listed(other, drama, "WATCHED", at(2024, 5, 5), 1.0, 5.0);

        // A watched night with a film not on the list, and one with a film already counted (counted once).
        night(c.key(), null, night, "WATCHED", at(2024, 10, 1));
        night(c.key(), null, drama, "WATCHED", at(2024, 8, 1));
        night(c.key(), null, comedy, "CANCELLED", at(2024, 9, 1));

        // Two sessions both matched "Swipe Star", one matched "Swipe Once"; another couple's session does not count.
        UUID s1 = session(c.a(), c.b(), at(2024, 2, 1));
        UUID s2 = session(c.b(), c.a(), at(2024, 4, 1));
        UUID noise = session(other.a(), other.b(), at(2024, 4, 1));
        match(s1, matchTwice, at(2024, 2, 1));
        match(s2, matchTwice, at(2024, 4, 1));
        match(s2, matchOnce, at(2024, 4, 1));
        match(noise, matchOnce, at(2024, 4, 1));
        match(noise, sciFi, at(2024, 4, 1));

        // Sealed: 5 against 1.5 on "Static Orbit", with private notes that must never come back.
        long round = jdbc.queryForObject("""
                INSERT INTO sealed_rating_rounds (couple_movie_id, opened_at, reveal_due_at, revealed_at)
                VALUES (?, ?, ?, ?) RETURNING id""", Long.class, sciFiRow, ts(at(2024, 3, 2)), ts(at(2024, 3, 9)),
                ts(at(2024, 3, 3)));
        jdbc.update("INSERT INTO sealed_ratings (round_id, user_id, rating, note, sealed_at) VALUES (?, ?, 5.0, 'secret-note-a', ?)",
                round, c.a().getId(), ts(at(2024, 3, 2)));
        jdbc.update("INSERT INTO sealed_ratings (round_id, user_id, rating, note, sealed_at) VALUES (?, ?, 1.5, 'secret-note-b', ?)",
                round, c.b().getId(), ts(at(2024, 3, 3)));

        String subject = "c:" + c.key();
        jdbc.update("INSERT INTO taste_score_history (subject_key, day, score, user_low, user_high) VALUES (?, '2024-02-01', 60, ?, ?), (?, '2024-02-20', 70, ?, ?), (?, '2024-06-02', 82, ?, ?), (?, '2025-01-02', 10, ?, ?)",
                subject, c.low(), c.high(), subject, c.low(), c.high(), subject, c.low(), c.high(), subject, c.low(), c.high());
        return new Year(c, sciFi, drama, comedy, night, matchTwice, matchOnce);
    }

    @Test
    void theFullCoupleWrappedAddsUpTheYearAndNothingElse() throws Exception {
        Year y = fixtures();
        duo(y.c().a());
        String body = wrapped(y.c().a(), "/api/v1/wrapped/couple?year=2024").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.kind").value("COUPLE"))
                .andExpect(jsonPath("$.full").value(true))
                .andExpect(jsonPath("$.period.from").value("2024-01-01"))
                .andExpect(jsonPath("$.period.to").value("2024-12-31"))
                .andExpect(jsonPath("$.members[0].name").value("Ann"))
                .andExpect(jsonPath("$.members[0].you").value(true))
                .andExpect(jsonPath("$.members[1].name").value("Ben"))
                .andExpect(jsonPath("$.cards[*].type").value(org.hamcrest.Matchers.contains("INTRO", "TOP_GENRES",
                        "MOODS", "DECADES", "BEST_MATCH", "DISAGREEMENT", "COMPATIBILITY", "NIGHTS", "LONGEST_NIGHT", "LABELS", "SUMMARY")))
                // Static Orbit, Quiet Harbour, Laugh Lines, Night Train; minutes 120 + 90 + 100 (Laugh Lines has none)
                .andExpect(jsonPath("$.cards[0].data.films").value(4))
                .andExpect(jsonPath("$.cards[0].data.minutes").value(310))
                .andExpect(jsonPath("$.cards[0].data.timedFilms").value(3))
                .andExpect(jsonPath("$.cards[0].data.first.title").value("Static Orbit"))
                .andExpect(jsonPath("$.cards[0].data.last.title").value("Laugh Lines"))
                .andExpect(jsonPath("$.cards[1].data.items[0].key").value("Drama"))
                .andExpect(jsonPath("$.cards[1].data.items[0].count").value(2))
                .andExpect(jsonPath("$.cards[1].data.items[0].percent").value(50))
                .andExpect(jsonPath("$.cards[2].data.items[0].key").value("thoughtful"))
                .andExpect(jsonPath("$.cards[2].data.items[0].count").value(2))
                .andExpect(jsonPath("$.cards[3].data.items[0].key").value("2020s"))
                .andExpect(jsonPath("$.cards[4].data.film.title").value("Swipe Star"))
                .andExpect(jsonPath("$.cards[4].data.times").value(2))
                .andExpect(jsonPath("$.cards[4].data.matches").value(3))
                .andExpect(jsonPath("$.cards[4].data.sessions").value(2))
                .andExpect(jsonPath("$.cards[5].data.film.title").value("Static Orbit"))
                .andExpect(jsonPath("$.cards[5].data.gap").value(3.5))
                .andExpect(jsonPath("$.cards[5].data.sealed").value(true))
                .andExpect(jsonPath("$.cards[5].data.ratings[0].member").value(0))
                .andExpect(jsonPath("$.cards[5].data.ratings[0].rating").value(5.0))
                .andExpect(jsonPath("$.cards[6].data.first").value(60))
                .andExpect(jsonPath("$.cards[6].data.last").value(82))
                .andExpect(jsonPath("$.cards[6].data.months.length()").value(2))
                .andExpect(jsonPath("$.cards[6].data.months[0].score").value(70))
                .andExpect(jsonPath("$.cards[7].data.held").value(2))
                .andExpect(jsonPath("$.cards[8].data.date").value("2024-03-02"))
                .andExpect(jsonPath("$.cards[8].data.minutes").value(120))
                .andExpect(jsonPath("$.cards[8].data.films[0].title").value("Static Orbit"))
                .andExpect(jsonPath("$.cards[9].data.labels[0]").value("TASTE_TWINS"))
                .andExpect(jsonPath("$.cards[9].data.labels[1]").value("OPPOSITES_ATTRACT"))
                .andExpect(jsonPath("$.cards[10].data.bestMatch.title").value("Swipe Star"))
                .andExpect(jsonPath("$.cards[10].data.topGenre").value("Drama"))
                .andExpect(jsonPath("$.cards[10].data.label").value("TASTE_TWINS"))
                .andReturn().getResponse().getContentAsString();
        // Privacy: sealed notes, emails and usernames never come back.
        assertThat(body).doesNotContain("secret-note").doesNotContain("@example.com")
                .doesNotContain(y.c().a().getDisplayUsername()).doesNotContain("Last Year Film");

        // The partner sees the same year from their side (themselves first).
        wrapped(y.c().b(), "/api/v1/wrapped/couple?year=2024").andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0].name").value("Ben"))
                .andExpect(jsonPath("$.cards[5].data.ratings[0].member").value(0))
                .andExpect(jsonPath("$.cards[5].data.ratings[0].rating").value(1.5))
                .andExpect(jsonPath("$.cards[0].data.films").value(4));
        // 2023 only has the film watched on New Year's Eve.
        wrapped(y.c().a(), "/api/v1/wrapped/couple?year=2023").andExpect(status().isOk())
                .andExpect(jsonPath("$.cards[0].data.films").value(1))
                .andExpect(jsonPath("$.cards[0].data.first.title").value("Last Year Film"));
    }

    @Test
    void theFreePlanGetsTheShortVersionWithLockedCardsThatCarryNoData() throws Exception {
        Year y = fixtures();
        String body = wrapped(y.c().a(), "/api/v1/wrapped/couple?year=2024").andExpect(status().isOk())
                .andExpect(jsonPath("$.full").value(false))
                .andExpect(jsonPath("$.unlockPlan").value("DUO"))
                .andExpect(jsonPath("$.cards[0].type").value("INTRO"))
                .andExpect(jsonPath("$.cards[0].locked").value(false))
                .andExpect(jsonPath("$.cards[0].data.films").value(4))
                .andExpect(jsonPath("$.cards[1].type").value("TOP_GENRES"))
                .andExpect(jsonPath("$.cards[1].locked").value(false))
                .andExpect(jsonPath("$.cards[2].locked").value(true))
                .andExpect(jsonPath("$.cards[2].data").doesNotExist())
                .andExpect(jsonPath("$.cards[?(@.locked == true && @.data != null)]").isEmpty())
                .andExpect(jsonPath("$.cards[10].type").value("SUMMARY"))
                .andExpect(jsonPath("$.cards[10].locked").value(false))
                .andExpect(jsonPath("$.cards[10].data.films").value(4))
                .andExpect(jsonPath("$.cards[10].data.bestMatch").doesNotExist())
                .andExpect(jsonPath("$.cards[10].data.label").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Swipe Star").doesNotContain("\"gap\"").doesNotContain("secret-note");

        // Solo opens the person's own Wrapped, never the couple's; one partner's Duo opens it for both.
        User a = users.findById(y.c().a().getId()).orElseThrow();
        a.setSubscriptionPlan(SubscriptionPlan.SOLO);
        users.save(a);
        wrapped(y.c().a(), "/api/v1/wrapped/couple?year=2024").andExpect(jsonPath("$.full").value(false));
        a.setSubscriptionPlan(SubscriptionPlan.DUO);
        users.save(a);
        wrapped(y.c().a(), "/api/v1/wrapped/couple?year=2024").andExpect(jsonPath("$.full").value(true));
        wrapped(y.c().b(), "/api/v1/wrapped/couple?year=2024").andExpect(jsonPath("$.full").value(true));
    }

    @Test
    void onlyTheLinkedCoupleCanOpenItsWrapped() throws Exception {
        Year y = fixtures();
        mvc.perform(get("/api/v1/wrapped/couple?year=2024")).andExpect(status().isUnauthorized());
        User loner = user("Lou");
        wrapped(loner, "/api/v1/wrapped/couple?year=2024").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NO_PARTNER"));
        // One-sided link (the partner unlinked): no Wrapped, for either of them.
        User a = users.findById(y.c().a().getId()).orElseThrow();
        User b = users.findById(y.c().b().getId()).orElseThrow();
        b.setPartnerId(null);
        users.save(b);
        wrapped(a, "/api/v1/wrapped/couple?year=2024").andExpect(status().isNotFound());
        wrapped(b, "/api/v1/wrapped/couple?year=2024").andExpect(status().isNotFound());
    }

    @Test
    void periodsAreCheckedAndOnlyThePreviewOverrideOpensACustomRange() throws Exception {
        Year y = fixtures();
        for (String bad : new String[]{"abc", "1999", "3000", "20241"}) {
            wrapped(y.c().a(), "/api/v1/wrapped/couple?year=" + bad).andExpect(status().isBadRequest());
        }
        wrapped(y.c().a(), "/api/v1/wrapped/couple?from=2024-03-01&to=2024-03-31").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PREVIEW_NOT_ALLOWED"));
        // An admin may preview any range: March 2024 has "Static Orbit" only.
        User admin = users.findById(y.c().a().getId()).orElseThrow();
        admin.setRole(Role.ADMIN);
        users.save(admin);
        wrapped(admin, "/api/v1/wrapped/couple?from=2024-03-01&to=2024-03-31").andExpect(status().isOk())
                .andExpect(jsonPath("$.period.year").doesNotExist())
                .andExpect(jsonPath("$.cards[0].data.films").value(1));
        wrapped(admin, "/api/v1/wrapped/couple?from=2024-03-01&to=oops").andExpect(status().isBadRequest());
        // A year with nothing in it is EMPTY, not an error.
        wrapped(admin, "/api/v1/wrapped/couple?year=2012").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EMPTY")).andExpect(jsonPath("$.cards").isEmpty());
    }

    // ------------------------------------------------------------------ groups

    @Test
    void aGroupWrappedIsForItsMembersAndTheFullOneNeedsTheHostsGroupPlan() throws Exception {
        User host = user("Hana");
        User b = user("Bo");
        User outsider = user("Out");
        WatchGroup g = groups.save(WatchGroup.builder().name("Friday").ownerId(host.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        for (User u : List.of(host, b)) {
            members.save(WatchGroupMember.builder().groupId(g.getId()).userId(u.getId()).build());
        }
        String f1 = film("Group One", "2015", "Action", "100 min");
        String f2 = film("Group Two", "2016", "Action, Comedy", "80 min");
        long r1 = groupListed(g.getId(), host.getId(), f1, at(2024, 1, 10));
        groupListed(g.getId(), host.getId(), f2, at(2024, 2, 10));
        jdbc.update("INSERT INTO watch_group_movie_ratings (group_movie_id, user_id, rating) VALUES (?, ?, 4.5), (?, ?, 1.0), (?, ?, 0.5)",
                r1, host.getId(), r1, b.getId(), r1, outsider.getId());
        long vote = jdbc.queryForObject("""
                INSERT INTO group_votes (group_id, started_by, created_at, deadline_at, remind_at, closed_at, outcome, seed, winner_imdb_id)
                VALUES (?, ?, ?, ?, ?, ?, 'ALL_VOTED', 1, ?) RETURNING id""", Long.class, g.getId(), host.getId(),
                ts(at(2024, 1, 9)), ts(at(2024, 1, 10)), ts(at(2024, 1, 10)), ts(at(2024, 1, 9)), f1);
        jdbc.update("INSERT INTO group_vote_candidates (vote_id, position, imdb_id, title, source) VALUES (?, 0, ?, 'Group One', 'LIST'), (?, 1, ?, 'Group Two', 'LIST')",
                vote, f1, vote, f2);
        String path = "/api/v1/wrapped/groups/" + g.getId() + "?year=2024";

        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        wrapped(outsider, path).andExpect(status().isNotFound());
        wrapped(outsider, "/api/v1/wrapped/groups/999999999?year=2024").andExpect(status().isNotFound());

        wrapped(b, path).andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("GROUP"))
                .andExpect(jsonPath("$.full").value(false)).andExpect(jsonPath("$.unlockPlan").value("GROUP"))
                .andExpect(jsonPath("$.cards[?(@.type == 'VOTES')].locked").value(org.hamcrest.Matchers.contains(true)))
                .andExpect(content().string(not(containsString("winners"))));

        User fresh = users.findById(host.getId()).orElseThrow();
        fresh.setGroupPlanSlots(6);
        users.save(fresh);
        wrapped(b, path).andExpect(status().isOk()).andExpect(jsonPath("$.full").value(true))
                .andExpect(jsonPath("$.members[0].name").value("Bo"))
                .andExpect(jsonPath("$.cards[0].data.films").value(2))
                .andExpect(jsonPath("$.cards[0].data.minutes").value(180))
                .andExpect(jsonPath("$.cards[1].data.items[0].key").value("Action"))
                .andExpect(jsonPath("$.cards[?(@.type == 'VOTES')].data.count").value(org.hamcrest.Matchers.contains(1)))
                .andExpect(jsonPath("$.cards[?(@.type == 'VOTES')].data.winners[0].title").value(org.hamcrest.Matchers.contains("Group One")))
                // Open ratings: 4.5 against 1.0; the outsider's 0.5 is not counted.
                .andExpect(jsonPath("$.cards[?(@.type == 'DISAGREEMENT')].data.gap").value(org.hamcrest.Matchers.contains(3.5)))
                .andExpect(jsonPath("$.cards[?(@.type == 'DISAGREEMENT')].data.sealed").value(org.hamcrest.Matchers.contains(false)));
    }

    // ------------------------------------------------------------------ one person

    @Test
    void thePersonalWrappedCountsOwnCoupleAndGroupFilmsOnce() throws Exception {
        Couple c = couple();
        User me = c.a();
        String own = film("Own Film", "2024", "Drama", "100 min");
        String both = film("Both Lists", "2023", "Drama", "110 min");
        String shared = film("Couple Film", "1999", "Comedy", "90 min");
        String grouped = film("Group Film", "2010", "Drama", "80 min");
        String tooEarly = film("Before Joining", "2010", "Horror", "80 min");
        String skipped = film("Skipped Night", "2010", "Horror", "80 min");
        String partners = film("Partner Alone", "2010", "Horror", "80 min");
        String undated = film("Imported Long Ago", "2010", "Horror", "80 min");
        jdbc.update("UPDATE movies SET director = 'Ada Maker', actors = 'Sam Star, Kim Other' WHERE imdb_id IN (?, ?)", own, both);
        saved(me, own, at(2024, 3, 2), 3.0);
        saved(me, both, at(2024, 3, 9), 4.5);
        saved(c.b(), partners, at(2024, 3, 9), 5.0);
        saved(me, undated, at(2024, 3, 9), 5.0);
        jdbc.update("UPDATE user_favorites SET watched_at = NULL WHERE imdb_id = ?", undated);
        listed(c, both, "WATCHED", at(2024, 3, 9), 4.5, 1.0);
        listed(c, shared, "WATCHED", at(2024, 5, 1), 2.0, 5.0);

        User host = user("Hana");
        WatchGroup g = groups.save(WatchGroup.builder().name("Friday").ownerId(host.getId())
                .groupKey(UUID.randomUUID().toString()).build());
        members.save(WatchGroupMember.builder().groupId(g.getId()).userId(me.getId()).build());
        jdbc.update("UPDATE watch_group_members SET joined_at = ? WHERE group_id = ?", ts(at(2024, 6, 1)), g.getId());
        groupListed(g.getId(), host.getId(), tooEarly, at(2024, 5, 20));
        groupListed(g.getId(), host.getId(), grouped, at(2024, 7, 1));
        night(null, g.getId(), skipped, "WATCHED", at(2024, 8, 1));
        jdbc.update("INSERT INTO movie_night_rsvps (night_id, user_id, answer, answered_at) SELECT id, ?, 'NO', now() FROM movie_nights WHERE group_id = ?",
                me.getId(), g.getId());

        String path = "/api/v1/wrapped/me?year=2024";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        String locked = wrapped(me, path).andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("ME")).andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.full").value(false)).andExpect(jsonPath("$.unlockPlan").value("SOLO"))
                .andExpect(jsonPath("$.members.length()").value(1))
                .andExpect(jsonPath("$.cards[?(@.locked == false)].type").value(
                        org.hamcrest.Matchers.contains("INTRO", "TOP_GENRES", "SUMMARY")))
                .andExpect(jsonPath("$.cards[?(@.locked == true && @.data != null)]").isEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(locked).doesNotContain("Ada Maker").doesNotContain("Both Lists").contains("Own Film");

        User solo = users.findById(me.getId()).orElseThrow();
        solo.setSubscriptionPlan(SubscriptionPlan.SOLO);
        users.save(solo);
        String body = wrapped(me, path).andExpect(status().isOk()).andExpect(jsonPath("$.full").value(true))
                .andExpect(jsonPath("$.cards[*].type").value(org.hamcrest.Matchers.contains("INTRO", "TOP_GENRES", "MOODS",
                        "DECADES", "FAVORITE_FILM", "PEOPLE", "BUSIEST_MONTH", "LONGEST_NIGHT", "OWN_RATING", "LABELS", "SUMMARY")))
                // Own Film, Both Lists (once), Couple Film, Group Film
                .andExpect(jsonPath("$.cards[0].data.films").value(4))
                .andExpect(jsonPath("$.cards[0].data.minutes").value(380))
                .andExpect(jsonPath("$.cards[4].data.film.title").value("Both Lists"))
                .andExpect(jsonPath("$.cards[4].data.rating").value(4.5))
                .andExpect(jsonPath("$.cards[5].data.director.name").value("Ada Maker"))
                .andExpect(jsonPath("$.cards[5].data.actor.films").value(2))
                .andExpect(jsonPath("$.cards[6].data.month").value("2024-03"))
                .andExpect(jsonPath("$.cards[6].data.films").value(2))
                // 3, 4.5 and 2: only this person's own ratings
                .andExpect(jsonPath("$.cards[8].data.average").value(3.2))
                .andExpect(jsonPath("$.cards[8].data.count").value(3))
                .andExpect(jsonPath("$.cards[10].data.bestMatch.title").value("Both Lists"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Horror").doesNotContain("\"Ben\"").doesNotContain("@example.com");
        // The partner's Duo opens it too; a Solo of the partner does not.
        wrapped(c.b(), path).andExpect(jsonPath("$.full").value(false));
        duo(me);
        wrapped(c.b(), path).andExpect(jsonPath("$.full").value(true));
        // Someone with no films at all gets an empty year, not an error.
        wrapped(user("Lou"), path).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EMPTY"));
    }

    @Test
    void thePersonalPushIsOnlyForPeopleWithoutAPartnerAndAGroup() {
        Couple c = couple();
        User alone = user("Lou");
        String id = film("Lonely Film", "2020", "Drama", "90 min");
        saved(alone, id, at(2021, 6, 1), null);
        saved(c.a(), id, at(2021, 6, 1), null);
        notifier.announce(at(2021, 12, 1).withHour(10));
        notifier.announce(at(2021, 12, 2).withHour(10));
        verify(push, times(1)).notify(eq(alone.getId()), eq(PushCategory.WRAPPED_READY), anyMap(),
                eq("/Wrapped?mine=1&year=2021"), anyString());
        verify(push, never()).notify(eq(c.a().getId()), eq(PushCategory.WRAPPED_READY), anyMap(), anyString(), anyString());
    }

    // ------------------------------------------------------------------ watched_at and the December push

    @Test
    void theTriggerDatesAFilmWhenItBecomesWatchedThroughJpa() {
        Couple c = couple();
        String id = film("Dated", "2020", "Drama", "90 min");
        CoupleMovie m = coupleMovies.save(CoupleMovie.builder().coupleKey(c.key()).imdbId(id).title("Dated")
                .user1Id(c.low()).user2Id(c.high()).watchStatus(WatchStatus.WATCHLIST).build());
        assertThat(watchedAt(m.getId())).isNull();
        m.setWatchStatus(WatchStatus.WATCHED);
        m = coupleMovies.save(m);
        Timestamp first = watchedAt(m.getId());
        assertThat(first).isNotNull();
        m.setUser1Rating(4.0);
        m = coupleMovies.save(m);
        assertThat(watchedAt(m.getId())).isEqualTo(first);
        m.setWatchStatus(WatchStatus.WATCHLIST);
        coupleMovies.save(m);
        assertThat(watchedAt(m.getId())).isNull();
    }

    @Test
    void theWrappedPushGoesOutOnceInDecemberEvenWithTwoSchedulers() throws Exception {
        Couple c = couple();
        Couple unlinked = couple();
        String id = film("December Film", "2020", "Drama", "90 min");
        listed(c, id, "WATCHED", at(2022, 6, 1), null, null);
        listed(unlinked, id, "WATCHED", at(2022, 6, 1), null, null);
        User u = users.findById(unlinked.b().getId()).orElseThrow();
        u.setPartnerId(null);
        users.save(u);

        assertThat(notifier.announce(at(2022, 11, 30))).isZero();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> run = () -> notifier.announce(at(2022, 12, 1).withHour(10));
            Future<Integer> one = pool.submit(run);
            Future<Integer> two = pool.submit(run);
            assertThat(one.get() + two.get()).isGreaterThanOrEqualTo(2);
        } finally {
            pool.shutdown();
        }
        assertThat(notifier.announce(at(2022, 12, 2))).isZero();
        verify(push, times(1)).notify(eq(c.a().getId()), eq(PushCategory.WRAPPED_READY), anyMap(),
                eq("/Wrapped?year=2022"), anyString());
        verify(push, times(1)).notify(eq(c.b().getId()), eq(PushCategory.WRAPPED_READY), anyMap(),
                eq("/Wrapped?year=2022"), anyString());
        verify(push, never()).notify(eq(unlinked.a().getId()), eq(PushCategory.WRAPPED_READY), anyMap(), anyString(), anyString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM wrapped_notices WHERE year = 2022 AND subject_key = ?",
                Integer.class, "c:" + c.key())).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private record Couple(User a, User b, String key, long low, long high) {
    }

    private Couple couple() {
        User a = user("Ann");
        User b = user("Ben");
        a.setPartnerId(b.getId());
        b.setPartnerId(a.getId());
        users.save(a);
        users.save(b);
        long low = Math.min(a.getId(), b.getId());
        long high = Math.max(a.getId(), b.getId());
        return new Couple(a, b, low + ":" + high, low, high);
    }

    private void duo(User u) {
        User fresh = users.findById(u.getId()).orElseThrow();
        fresh.setSubscriptionPlan(SubscriptionPlan.DUO);
        users.save(fresh);
    }

    private String film(String title, String year, String genre, String runtime) {
        String id = "tt8" + String.format("%07d", SEQ.incrementAndGet());
        jdbc.update("INSERT INTO movies (imdb_id, title, year_val, genre, runtime) VALUES (?, ?, ?, ?, ?)",
                id, title, year, genre, runtime);
        return id;
    }

    /** A film on the couple's list; user1 is the lower id. Ratings in the order (a, b). */
    private long listed(Couple c, String imdbId, String status, LocalDateTime watchedAt, Double ratingA, Double ratingB) {
        boolean aLow = c.a().getId() == c.low();
        Double r1 = aLow ? ratingA : ratingB;
        Double r2 = aLow ? ratingB : ratingA;
        String title = jdbc.queryForObject("SELECT title FROM movies WHERE imdb_id = ?", String.class, imdbId);
        return jdbc.queryForObject("""
                INSERT INTO couple_movies (couple_key, imdb_id, title, watch_status, user1_id, user2_id, user1_rating,
                    user2_rating, created_at, watched_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""", Long.class, c.key(), imdbId, title, status,
                c.low(), c.high(), r1, r2, ts(watchedAt == null ? at(2024, 1, 1) : watchedAt.minusDays(30)),
                watchedAt == null ? null : ts(watchedAt));
    }

    private void saved(User u, String imdbId, LocalDateTime watchedAt, Double rating) {
        jdbc.update("""
                INSERT INTO user_favorites (user_id, imdb_id, title, year_val, genre, watch_status, user_rating, created_at, watched_at)
                SELECT ?, imdb_id, title, year_val, genre, 'WATCHED', ?, ?, ? FROM movies WHERE imdb_id = ?""",
                u.getId(), rating, ts(watchedAt.minusDays(3)), ts(watchedAt), imdbId);
    }

    private long groupListed(long groupId, long addedBy, String imdbId, LocalDateTime watchedAt) {
        return jdbc.queryForObject("""
                INSERT INTO watch_group_movies (group_id, added_by_user_id, imdb_id, title, watch_status, created_at, watched_at)
                SELECT ?, ?, imdb_id, title, 'WATCHED', ?, ? FROM movies WHERE imdb_id = ? RETURNING id""", Long.class,
                groupId, addedBy, ts(watchedAt.minusDays(3)), ts(watchedAt), imdbId);
    }

    private void night(String coupleKey, Long groupId, String imdbId, String status, LocalDateTime when) {
        jdbc.update("""
                INSERT INTO movie_nights (couple_key, group_id, created_at, updated_at, starts_at, local_start, time_zone,
                    imdb_id, title, status, watched_at)
                SELECT ?, ?, ?, ?, ?, ?, 'UTC', imdb_id, title, ?, ? FROM movies WHERE imdb_id = ?""",
                coupleKey, groupId, ts(when), ts(when), ts(when), ts(when), status,
                "WATCHED".equals(status) ? ts(when.plusHours(3)) : null, imdbId);
    }

    private UUID session(User by, User partner, LocalDateTime when) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO live_swipe_sessions (id, kind, created_by, partner_id, status, card_count, created_at, expires_at)
                VALUES (?, 'COUPLE', ?, ?, 'ENDED', 30, ?, ?)""", id, by.getId(), partner.getId(), ts(when),
                ts(when.plusHours(3)));
        return id;
    }

    private void match(UUID session, String imdbId, LocalDateTime when) {
        jdbc.update("INSERT INTO live_swipe_matches (session_id, imdb_id, matched_at) VALUES (?, ?, ?)", session, imdbId, ts(when));
    }

    private Timestamp watchedAt(long coupleMovieId) {
        return jdbc.queryForObject("SELECT watched_at FROM couple_movies WHERE id = ?", Timestamp.class, coupleMovieId);
    }

    private static LocalDateTime at(int y, int m, int d) {
        return LocalDateTime.of(y, m, d, 20, 0);
    }

    private static Timestamp ts(LocalDateTime t) {
        return Timestamp.valueOf(t);
    }

    private ResultActions wrapped(User u, String path) throws Exception {
        return mvc.perform(auth(get(path), u));
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User u) {
        return req.header("Authorization", "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow()));
    }

    private User user(String firstName) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("wrapped_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("wrapped_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName(firstName).lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(SubscriptionPlan.FREE).build());
    }
}
