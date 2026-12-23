package vladyslav.stasyshyn.couple_movie.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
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
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-13 (P7.1): data export and account deletion. Covers: every user-linked column in the schema is in
 * {@link UserDataMap} (fails when a new table is added without it), the export has rows from every exported link and
 * no secrets, deletion leaves no row of the user anywhere and keeps the partner's and other groups' data, the
 * confirmation step, sign-in required, and that an old token never works for a new account with the same email.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class AccountDataIntegrationTest {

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
    @Autowired private NamedParameterJdbcTemplate named;
    @Autowired private UserRepository users;

    private static final AtomicInteger SEQ = new AtomicInteger();

    /** Column names that point at a person, besides foreign keys to users. */
    private static final String USER_LIKE = "(user|email|owner|sender|partner|created_by|started_by|host|couple_key|subject_key|guest)";

    @Test
    void everyUserLinkedColumnInTheSchemaIsCovered() {
        Set<String> found = new TreeSet<>(jdbc.queryForList("""
                SELECT c.conrelid::regclass::text || '.' || a.attname
                  FROM pg_constraint c
                  JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = ANY (c.conkey)
                 WHERE c.contype = 'f' AND c.confrelid = 'users'::regclass""", String.class));
        found.addAll(jdbc.queryForList("""
                SELECT table_name || '.' || column_name FROM information_schema.columns
                 WHERE table_schema = 'public' AND table_name NOT IN ('users', 'flyway_schema_history')
                   AND data_type IN ('bigint', 'integer', 'character varying', 'text', 'uuid')
                   AND column_name ~ ?""", String.class, USER_LIKE));
        // Guests of an invite link are not accounts: their rows belong to the inviting user's session and go with it.
        found.removeIf(k -> k.startsWith("live_swipe_guests.") || k.equals("live_swipe_participants.guest_id"));
        Set<String> covered = UserDataMap.LINKS.stream().map(UserDataMap.Link::key).collect(Collectors.toSet());

        assertThat(found).as("user-linked columns missing from UserDataMap (add them to export and delete)")
                .isSubsetOf(covered);
        // Every FK to users that the service does not delete by hand must clean up on its own.
        Set<String> noAction = new TreeSet<>(jdbc.queryForList("""
                SELECT c.conrelid::regclass::text FROM pg_constraint c
                 WHERE c.contype = 'f' AND c.confrelid = 'users'::regclass AND c.confdeltype NOT IN ('c', 'n')""", String.class));
        assertThat(noAction).as("FKs to users without ON DELETE CASCADE/SET NULL").isSubsetOf(Set.of("auth_tokens", "user_favorites", "couple_requests"));
    }

    @Test
    void exportHasEveryLinkedTableAndNoSecretsThenDeletionLeavesNothing() throws Exception {
        World w = world();

        String body = mvc.perform(get("/api/v1/me/export").header("Authorization", token(w.a)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("attachment;")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn().getResponse().getContentAsString();
        JsonNode data = json.readTree(body).path("data");
        for (UserDataMap.Link link : UserDataMap.LINKS) {
            if (link.export()) {
                assertThat(data.path(link.key()).size()).as("export rows of " + link.key()).isPositive();
            } else {
                assertThat(data.has(link.key())).as(link.key() + " is not exported").isFalse();
            }
        }
        assertThat(data.path("users.id").get(0).path("email").asText()).isEqualTo(w.a.getEmail());
        assertThat(body).doesNotContain("\"password\"", "\"p256dh\"", "\"token_hash\"", "secret-token", "push-key", "hash-x");
        // Only the caller's own rows: the partner's account row is not in it.
        assertThat(data.path("users.id").size()).isEqualTo(1);

        mvc.perform(delete("/api/v1/me").header("Authorization", token(w.a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + w.a.getEmail().toUpperCase() + "\"}"))
                .andExpect(status().isNoContent());

        MapSqlParameterSource p = new MapSqlParameterSource("id", w.a.getId())
                .addValue("idText", String.valueOf(w.a.getId())).addValue("email", w.a.getEmail());
        for (UserDataMap.Link link : UserDataMap.LINKS) {
            Integer left = named.queryForObject("SELECT count(*) FROM " + link.table() + " WHERE " + link.where(), p, Integer.class);
            assertThat(left).as("rows left in " + link.key()).isZero();
        }
        // The partner and the group member keep their accounts; the hosted group is dissolved.
        assertThat(jdbc.queryForObject("SELECT partner_id FROM users WHERE id = ?", Long.class, w.b.getId())).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE id IN (?, ?)", Integer.class, w.b.getId(), w.d.getId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM watch_groups WHERE id = ?", Integer.class, w.group)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM watch_group_members WHERE group_id = ?", Integer.class, w.group)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sealed_rating_rounds", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_favorites WHERE user_id = ?", Integer.class, w.b.getId())).isEqualTo(1);

        // The deleted account's token no longer works, also not for a new account with the same email.
        mvc.perform(get("/api/v1/me/entitlements").header("Authorization", token(w.a))).andExpect(status().isUnauthorized());
        String oldToken = w.aToken;
        mvc.perform(get("/api/v1/me/entitlements").header("Authorization", oldToken)).andExpect(status().isUnauthorized());
        save(w.a.getEmail());
        mvc.perform(get("/api/v1/me/entitlements").header("Authorization", oldToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void deletingAMemberKeepsTheOtherGroupAndOnlyRemovesTheirEntries() throws Exception {
        User host = user();
        User a = user();
        long g = jdbc.queryForObject("INSERT INTO watch_groups (owner_id, group_key, name, created_at) VALUES (?, ?, 'Club', now()) RETURNING id",
                Long.class, host.getId(), "grp-" + UUID.randomUUID());
        jdbc.update("INSERT INTO watch_group_members (group_id, user_id, joined_at) VALUES (?, ?, now()), (?, ?, now())", g, host.getId(), g, a.getId());
        String film = film();
        long hostMovie = groupMovie(g, host.getId(), film);
        long aMovie = groupMovie(g, a.getId(), film());
        jdbc.update("INSERT INTO watch_group_movie_ratings (group_movie_id, user_id, rating) VALUES (?, ?, 4), (?, ?, 3), (?, ?, 5)",
                hostMovie, a.getId(), hostMovie, host.getId(), aMovie, host.getId());
        long vote = jdbc.queryForObject("""
                INSERT INTO group_votes (group_id, started_by, created_at, deadline_at, remind_at, seed)
                VALUES (?, ?, now(), now() + interval '2 hours', now() + interval '90 minutes', 7) RETURNING id""", Long.class, g, a.getId());

        mvc.perform(delete("/api/v1/me").header("Authorization", token(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + a.getEmail() + "\"}")).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM watch_groups WHERE id = ?", Integer.class, g)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT id FROM watch_group_movies WHERE group_id = ?", Long.class, g)).containsExactly(hostMovie);
        assertThat(jdbc.queryForList("SELECT user_id FROM watch_group_movie_ratings WHERE group_movie_id = ?", Long.class, hostMovie))
                .containsExactly(host.getId());
        assertThat(jdbc.queryForObject("SELECT started_by FROM group_votes WHERE id = ?", Long.class, vote)).isNull();
    }

    @Test
    void needsSignInAndTheRightConfirmation() throws Exception {
        mvc.perform(get("/api/v1/me/export")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/me").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"x@example.com\"}"))
                .andExpect(status().isUnauthorized());

        User a = user();
        User other = user();
        for (String bad : new String[]{"", "{}", "{\"email\":null}", "{\"email\":\"" + other.getEmail() + "\"}", "{\"email\":42}"}) {
            mvc.perform(delete("/api/v1/me").header("Authorization", token(a)).contentType(MediaType.APPLICATION_JSON).content(bad))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(delete("/api/v1/me").header("Authorization", token(a)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + other.getEmail() + "\"}")).andExpect(jsonPath("$.code").value("DELETE_CONFIRMATION_MISMATCH"));
        assertThat(users.findById(a.getId())).isPresent();
        assertThat(users.findById(other.getId())).isPresent();
    }

    // ---- fixtures

    private record World(User a, User b, User d, long group, String aToken) {
    }

    /** User A with a partner B, hosting a group with member D, and a row in every user-linked table. */
    private World world() {
        User a = user();
        User b = user();
        User d = user();
        long ai = a.getId();
        long bi = b.getId();
        jdbc.update("UPDATE users SET partner_id = ? WHERE id = ?", bi, ai);
        jdbc.update("UPDATE users SET partner_id = ? WHERE id = ?", ai, bi);
        String key = Math.min(ai, bi) + ":" + Math.max(ai, bi);
        String film = film();

        jdbc.update("INSERT INTO auth_tokens (created_at, expires_at, user_id, token, type) VALUES (now(), now() + interval '1 day', ?, ?, 'VERIFY_EMAIL')",
                ai, "secret-token-" + UUID.randomUUID());
        long coupleMovie = jdbc.queryForObject("""
                INSERT INTO couple_movies (couple_key, imdb_id, user1_id, user2_id, added_by_user_id, title, watch_status, created_at)
                VALUES (?, ?, ?, ?, ?, 'Shared', 'WATCHED', now()) RETURNING id""", Long.class, key, film, Math.min(ai, bi), Math.max(ai, bi), ai);
        jdbc.update("INSERT INTO couple_requests (created_at, sender_id, receiver_email, status) VALUES (now(), ?, ?, 'ACCEPTED')", ai, b.getEmail());
        jdbc.update("INSERT INTO couple_requests (created_at, sender_id, receiver_email, status) VALUES (now(), ?, ?, 'REJECTED')", d.getId(), a.getEmail());
        jdbc.update("INSERT INTO user_favorites (user_id, imdb_id, title, created_at) VALUES (?, ?, 'Mine', now()), (?, ?, 'Theirs', now())",
                ai, film, bi, film);
        jdbc.update("INSERT INTO history_imports (id, user_id, status, payload, created_at) VALUES (?, ?, 'PREVIEW', '{}', now())", UUID.randomUUID(), ai);
        jdbc.update("INSERT INTO skip_events (user_id, imdb_id, source) VALUES (?, ?, 'NOT_FOR_ME')", ai, film);
        jdbc.update("INSERT INTO user_watch_services (user_id, provider_id, name) VALUES (?, 8, 'Netflix')", ai);
        jdbc.update("""
                INSERT INTO push_subscriptions (user_id, endpoint, p256dh, auth, lang, created_at, last_used_at)
                VALUES (?, ?, 'push-key', 'push-key-auth', 'en', now(), now())""", ai, "https://push.example/" + UUID.randomUUID());
        jdbc.update("INSERT INTO push_preferences (user_id, updated_at) VALUES (?, now())", ai);

        long g = jdbc.queryForObject("INSERT INTO watch_groups (owner_id, group_key, name, created_at) VALUES (?, ?, 'Ours', now()) RETURNING id",
                Long.class, ai, "grp-" + UUID.randomUUID());
        jdbc.update("INSERT INTO watch_group_members (group_id, user_id, joined_at) VALUES (?, ?, now()), (?, ?, now())", g, ai, g, d.getId());
        jdbc.update("INSERT INTO watch_group_requests (invited_by_owner, created_at, group_id, user_id, status) VALUES (true, now(), ?, ?, 'ACCEPTED')", g, ai);
        long aMovie = groupMovie(g, ai, film);
        long dMovie = groupMovie(g, d.getId(), film());
        jdbc.update("INSERT INTO watch_group_movie_ratings (group_movie_id, user_id, rating) VALUES (?, ?, 4), (?, ?, 5)", dMovie, ai, aMovie, d.getId());
        long vote = jdbc.queryForObject("""
                INSERT INTO group_votes (group_id, started_by, created_at, deadline_at, remind_at, seed)
                VALUES (?, ?, now(), now() + interval '2 hours', now() + interval '90 minutes', 7) RETURNING id""", Long.class, g, ai);
        jdbc.update("INSERT INTO group_vote_ballots (vote_id, user_id, ranking, cast_at) VALUES (?, ?, ?, now())", vote, ai, film);

        UUID conv = UUID.randomUUID();
        jdbc.update("INSERT INTO ai_conversations (id, user_id, title, created_at, updated_at) VALUES (?, ?, 'Chat', now(), now())", conv, ai);
        jdbc.update("INSERT INTO ai_chat_messages (conversation_id, role, content, created_at) VALUES (?, 'USER', 'something cosy', now())", conv);
        jdbc.update("""
                INSERT INTO ai_pending_actions (id, user_id, conversation_id, imdb_id, title, target_list, status, created_at, expires_at)
                VALUES (?, ?, ?, ?, 'Film', 'FAVORITES', 'PENDING', now(), now() + interval '1 hour')""", UUID.randomUUID(), ai, conv, film);

        UUID mine = UUID.randomUUID();
        UUID theirs = UUID.randomUUID();
        String session = """
                INSERT INTO live_swipe_sessions (id, kind, created_by, partner_id, status, card_count, created_at, expires_at)
                VALUES (?, 'COUPLE', ?, ?, 'ACTIVE', 10, now(), now() + interval '1 hour')""";
        jdbc.update(session, mine, ai, bi);
        jdbc.update(session, theirs, bi, ai);
        long participant = jdbc.queryForObject("INSERT INTO live_swipe_participants (session_id, user_id, joined_at) VALUES (?, ?, now()) RETURNING id",
                Long.class, theirs, ai);
        jdbc.update("INSERT INTO live_swipe_swipes (participant_id, session_id, imdb_id, liked, swiped_at) VALUES (?, ?, ?, true, now())", participant, theirs, film);
        jdbc.update("INSERT INTO live_swipe_invites (token_hash, created_by, session_id, created_at, expires_at) VALUES (?, ?, ?, now(), now() + interval '1 day')",
                "hash-x" + UUID.randomUUID(), ai, mine);

        jdbc.update("INSERT INTO taste_score_history (subject_key, day, score, user_low, user_high) VALUES (?, current_date, 80, ?, ?)",
                "c:" + key, Math.min(ai, bi), Math.max(ai, bi));
        long round = jdbc.queryForObject("INSERT INTO sealed_rating_rounds (couple_movie_id, opened_at, reveal_due_at) VALUES (?, now(), now() + interval '7 days') RETURNING id",
                Long.class, coupleMovie);
        jdbc.update("INSERT INTO sealed_ratings (round_id, user_id, rating, note, sealed_at) VALUES (?, ?, 4.5, 'loved it', now())", round, ai);
        long night = jdbc.queryForObject("""
                INSERT INTO movie_nights (couple_key, created_by, created_at, updated_at, starts_at, local_start, time_zone)
                VALUES (?, ?, now(), now(), now() + interval '1 day', now() + interval '1 day', 'UTC') RETURNING id""", Long.class, key, ai);
        jdbc.update("INSERT INTO movie_night_rsvps (night_id, user_id, answer, answered_at) VALUES (?, ?, 'YES', now())", night, ai);
        jdbc.update("INSERT INTO wrapped_notices (year, subject_key, notified_at) VALUES (2026, ?, now())", "c:" + key);

        jdbc.update("INSERT INTO usage_events (user_id, day, kind, partner_id) VALUES (?, current_date, 'ACTIVE', ?), (?, current_date, 'ACTIVE', ?)", ai, bi, bi, ai);
        jdbc.update("INSERT INTO plan_interest (user_id, plan, pressed_at, answer) VALUES (?, 'DUO', now(), 'More quizzes')", ai);

        return new World(a, b, d, g, token(a));
    }

    private long groupMovie(long group, long by, String film) {
        return jdbc.queryForObject("""
                INSERT INTO watch_group_movies (added_by_user_id, created_at, group_id, imdb_id, title, watch_status)
                VALUES (?, now(), ?, ?, 'Film', 'WATCHED') RETURNING id""", Long.class, by, group, film);
    }

    private String film() {
        String id = "tt7" + String.format("%06d", SEQ.incrementAndGet());
        jdbc.update("INSERT INTO movies (imdb_id, title, year_val, type, genre) VALUES (?, ?, '2015', 'movie', 'Drama')", id, "Film " + id);
        return id;
    }

    private User user() {
        return save("acct_" + SEQ.incrementAndGet() + "_" + UUID.randomUUID() + "@example.com");
    }

    private User save(String email) {
        return users.save(User.builder().email(email)
                .displayUsername("acct_" + UUID.randomUUID().toString().substring(0, 12))
                .password("x").firstName("Sam").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(SubscriptionPlan.FREE).build());
    }

    private String token(User u) {
        return users.findById(u.getId()).map(x -> "Bearer " + jwt.generateToken(x)).orElse("Bearer " + jwt.generateToken(u));
    }
}
