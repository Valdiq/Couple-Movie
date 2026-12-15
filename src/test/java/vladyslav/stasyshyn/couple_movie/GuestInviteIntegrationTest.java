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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.liveswipe.GuestInviteService;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-01: guest invite links. A signed-in user creates a link, a guest joins with only a name and swipes, both see the
 * match, the guest signs up and keeps the swipes and becomes the inviter's partner (only when both are single).
 * Links expire and can be revoked, every unusable link looks the same, tokens are stored hashed, and a guest token
 * opens nothing but the guest's own session.
 */
@SpringBootTest(properties = {"app.live-swipe.deck-size=60"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class GuestInviteIntegrationTest {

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
    @Autowired private GuestInviteService invites;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @BeforeEach
    void catalogue() {
        for (int i = 0; i < 40; i++) {
            jdbc.update("""
                    INSERT INTO movies (imdb_id, title, year_val, type, genre, runtime, imdb_rating, imdb_votes, plot)
                    VALUES (?, ?, '2001', 'movie', 'Drama', '100 min', 7.0, ?, 'A plot') ON CONFLICT (imdb_id) DO NOTHING
                    """, String.format("tt66%04d", i), "Guest film " + i, String.valueOf(1000 + i));
        }
    }

    @Test
    void aGuestSwipesTheStarterDeckToAMatchThenSignsUpAndKeepsEverything() throws Exception {
        User alice = user(SubscriptionPlan.FREE);

        JsonNode created = body(create(alice, "{}").andExpect(status().isCreated()));
        String token = created.get("token").asText();
        String sessionId = created.get("sessionId").asText();
        assertThat(token).hasSizeGreaterThanOrEqualTo(43);
        // Only the hash is stored.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_invites WHERE token_hash = ?", Integer.class, token)).isZero();
        assertThat(jdbc.queryForObject("SELECT kind FROM live_swipe_sessions WHERE id = ?::uuid", String.class, sessionId))
                .isEqualTo("INVITE");

        // Anyone holding the link sees who invited them, without an account.
        mvc.perform(post("/api/v1/invites/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.inviterName").value("Swiper"))
                .andExpect(jsonPath("$.kind").value("INVITE"));

        JsonNode joined = body(guestJoin(token, "  Sam  ").andExpect(status().isCreated()));
        String guestToken = joined.get("guestToken").asText();
        assertThat(joined.get("sessionId").asText()).isEqualTo(sessionId);
        assertThat(joined.at("/view/shared/participants")).hasSize(2);
        assertThat(joined.at("/view/shared/participants/1/name").asText()).isEqualTo("Sam");
        assertThat(joined.at("/view/shared/participants/1/guest").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_guests WHERE token_hash = ?", Integer.class, guestToken)).isZero();

        List<String> deck = cards(joined.get("view"));
        assertThat(deck).hasSize(30); // the free deck size applies
        String first = deck.get(0);

        mvc.perform(guest(get("/api/v1/guest/session"), guestToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(sessionId)).andExpect(jsonPath("$.startedByMe").value(false));
        guestSwipe(guestToken, deck.get(1), false).andExpect(jsonPath("$.match").value(false));
        guestSwipe(guestToken, first, true).andExpect(jsonPath("$.match").value(false));
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + sessionId + "/swipes"), alice)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"imdbId\":\"" + first + "\",\"liked\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.match").value(true));
        // Both see it.
        mvc.perform(guest(get("/api/v1/guest/session"), guestToken))
                .andExpect(jsonPath("$.shared.matches[0].film.imdbId").value(first));
        mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + sessionId), alice))
                .andExpect(jsonPath("$.shared.matches[0].film.imdbId").value(first));
        // The guest can neither end the session nor touch alice's lists: those need an account.
        mvc.perform(guest(post("/api/v1/live-swipe/sessions/" + sessionId + "/end"), guestToken))
                .andExpect(status().isUnauthorized());

        // Sam signs up and accepts with the guest token: swipes move, and the two single people become partners.
        User sam = user(SubscriptionPlan.FREE);
        mvc.perform(guest(auth(post("/api/v1/invites/accept"), sam), guestToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sessionId").value(sessionId))
                .andExpect(jsonPath("$.partnerLinked").value(true)).andExpect(jsonPath("$.swipesMoved").value(true));
        assertThat(users.findById(sam.getId()).orElseThrow().getPartnerId()).isEqualTo(alice.getId());
        assertThat(users.findById(alice.getId()).orElseThrow().getPartnerId()).isEqualTo(sam.getId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_guests WHERE session_id = ?::uuid", Integer.class, sessionId)).isZero();

        JsonNode samView = body(mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + sessionId), sam)).andExpect(status().isOk()));
        assertThat(samView.at("/mySwipes/" + first).asBoolean()).isTrue();
        assertThat(samView.at("/mySwipes/" + deck.get(1)).asBoolean()).isFalse();
        assertThat(samView.at("/shared/participants")).hasSize(2);
        assertThat(samView.at("/shared/participants/1/guest").asBoolean()).isFalse();
        // The session is in Sam's list now, and the match can go on their new shared list.
        mvc.perform(auth(get("/api/v1/live-swipe/sessions/open"), sam)).andExpect(jsonPath("$[0].id").value(sessionId));
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + sessionId + "/matches/" + first + "/list"), sam))
                .andExpect(status().isOk()).andExpect(jsonPath("$.list").value("COUPLE"));
        // The guest pass is spent.
        mvc.perform(guest(get("/api/v1/guest/session"), guestToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void anInviteIntoACoupleSessionIsForThatSessionOnly() throws Exception {
        User alice = user(SubscriptionPlan.DUO);
        User bob = user(SubscriptionPlan.FREE);
        link(alice, bob);
        String sessionId = body(mvc.perform(auth(post("/api/v1/live-swipe/sessions"), alice)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isCreated())).get("id").asText();

        JsonNode created = body(create(alice, "{\"sessionId\":\"" + sessionId + "\"}").andExpect(status().isCreated()));
        assertThat(created.get("sessionId").asText()).isEqualTo(sessionId);
        // Never longer than the session it opens.
        String sessionEnd = jdbc.queryForObject("SELECT expires_at::text FROM live_swipe_sessions WHERE id = ?::uuid",
                String.class, sessionId);
        String inviteEnd = jdbc.queryForObject("SELECT expires_at::text FROM live_swipe_invites WHERE id = ?",
                String.class, created.get("id").asLong());
        assertThat(inviteEnd).isEqualTo(sessionEnd);

        String guestToken = body(guestJoin(created.get("token").asText(), "Carol").andExpect(status().isCreated()))
                .get("guestToken").asText();
        User carol = user(SubscriptionPlan.FREE);
        mvc.perform(guest(auth(post("/api/v1/invites/accept"), carol), guestToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + created.get("token").asText() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.partnerLinked").value(false));
        // One-partner rule: alice stays with bob; carol is in the session only.
        assertThat(users.findById(alice.getId()).orElseThrow().getPartnerId()).isEqualTo(bob.getId());
        assertThat(users.findById(carol.getId()).orElseThrow().getPartnerId()).isNull();
        mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + sessionId), carol)).andExpect(status().isOk());

        // Only a participant can invite into a session.
        User mallory = user(SubscriptionPlan.DUO);
        create(mallory, "{\"sessionId\":\"" + sessionId + "\"}").andExpect(status().isNotFound());
        create(mallory, "{\"sessionId\":\"not-a-uuid\"}").andExpect(status().isNotFound());
    }

    @Test
    void aSignedInInviteeCanJoinWithoutBeingAGuestFirst() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        User dan = user(SubscriptionPlan.FREE);
        JsonNode created = body(create(alice, "{}").andExpect(status().isCreated()));
        String token = created.get("token").asText();
        mvc.perform(auth(post("/api/v1/invites/accept"), alice).contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVITE_OWN"));
        mvc.perform(auth(post("/api/v1/invites/accept"), dan).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.partnerLinked").value(true))
                .andExpect(jsonPath("$.swipesMoved").value(false));
        mvc.perform(auth(get("/api/v1/live-swipe/sessions/" + created.get("sessionId").asText()), dan))
                .andExpect(status().isOk());
    }

    @Test
    void expiredRevokedAndUnknownLinksAllLookTheSame() throws Exception {
        User alice = user(SubscriptionPlan.DUO);
        JsonNode a = body(create(alice, "{}").andExpect(status().isCreated()));
        JsonNode b = body(create(alice, "{}").andExpect(status().isCreated()));
        String guestToken = body(guestJoin(b.get("token").asText(), "Eve").andExpect(status().isCreated()))
                .get("guestToken").asText();

        jdbc.update("UPDATE live_swipe_invites SET expires_at = now() - interval '1 minute' WHERE id = ?", a.get("id").asLong());
        mvc.perform(auth(delete("/api/v1/invites/" + b.get("id").asLong()), alice)).andExpect(status().isNoContent());
        // Revoking twice is fine; someone else's invite is not found.
        mvc.perform(auth(delete("/api/v1/invites/" + b.get("id").asLong()), alice)).andExpect(status().isNoContent());
        mvc.perform(auth(delete("/api/v1/invites/" + b.get("id").asLong()), user(SubscriptionPlan.FREE)))
                .andExpect(status().isNotFound());

        List<String> answers = new ArrayList<>();
        for (String token : List.of(a.get("token").asText(), b.get("token").asText(), "x".repeat(43), "")) {
            answers.add(mvc.perform(post("/api/v1/invites/preview").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"token\":\"" + token + "\"}")).andExpect(status().isNotFound()).andReturn().getResponse()
                    .getContentAsString().replaceAll("\"instance\":\"[^\"]*\"", ""));
            guestJoin(token, "Eve").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("INVITE_NOT_FOUND"));
        }
        assertThat(answers).containsOnly(answers.get(0));
        // Revoking removed the guest who came through the link.
        mvc.perform(guest(get("/api/v1/guest/session"), guestToken)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GUEST_UNAUTHORIZED"));
        // Only active invites are listed.
        mvc.perform(auth(get("/api/v1/invites"), alice)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void expiredGuestsLoseAccessAndAreCleanedUp() throws Exception {
        User alice = user(SubscriptionPlan.DUO);
        JsonNode created = body(create(alice, "{}").andExpect(status().isCreated()));
        String guestToken = body(guestJoin(created.get("token").asText(), "Finn").andExpect(status().isCreated()))
                .get("guestToken").asText();
        String sessionId = created.get("sessionId").asText();
        jdbc.update("UPDATE live_swipe_guests SET expires_at = now() - interval '1 minute' WHERE session_id = ?::uuid", sessionId);

        mvc.perform(guest(get("/api/v1/guest/session"), guestToken)).andExpect(status().isUnauthorized());
        // An expired guest pass no longer moves swipes on sign-up.
        User finn = user(SubscriptionPlan.FREE);
        mvc.perform(guest(auth(post("/api/v1/invites/accept"), finn), guestToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + created.get("token").asText() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.swipesMoved").value(false));

        invites.cleanUp();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_guests WHERE session_id = ?::uuid", Integer.class, sessionId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_participants WHERE session_id = ?::uuid AND guest_id IS NOT NULL",
                Integer.class, sessionId)).isZero();
    }

    @Test
    void aGuestTokenOpensNothingButTheGuestsSession() throws Exception {
        User alice = user(SubscriptionPlan.DUO);
        JsonNode created = body(create(alice, "{}").andExpect(status().isCreated()));
        String sessionId = created.get("sessionId").asText();
        String guestToken = body(guestJoin(created.get("token").asText(), "Gus").andExpect(status().isCreated()))
                .get("guestToken").asText();

        for (MockHttpServletRequestBuilder req : List.of(get("/api/v1/live-swipe/sessions/" + sessionId),
                get("/api/v1/live-swipe/sessions/open"), get("/api/v1/auth/me"), get("/api/v1/invites"),
                post("/api/v1/invites").contentType(MediaType.APPLICATION_JSON).content("{}"),
                get("/api/v1/couple/partner"), get("/api/v1/favorites"))) {
            int asHeader = mvc.perform(guest(req, guestToken)).andReturn().getResponse().getStatus();
            int asBearer = mvc.perform(req.header("Authorization", "Bearer " + guestToken)).andReturn().getResponse().getStatus();
            assertThat(List.of(asHeader, asBearer)).containsOnly(401);
        }
        // An account token is no guest pass.
        mvc.perform(auth(get("/api/v1/guest/session"), alice)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/guest/session").header("X-Guest-Token", "y".repeat(500))).andExpect(status().isUnauthorized());
        // A card outside the deck, and a malformed swipe, are client errors.
        guestSwipe(guestToken, "tt0000001", true).andExpect(status().isBadRequest());
        mvc.perform(guest(post("/api/v1/guest/session/swipes"), guestToken).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void guestsAndInvitesAreCapped() throws Exception {
        User alice = user(SubscriptionPlan.FREE);
        JsonNode created = body(create(alice, "{}").andExpect(status().isCreated()));
        String token = created.get("token").asText();
        guestJoin(token, "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVITE_NAME_INVALID"));
        guestJoin(token, "x".repeat(41)).andExpect(status().isBadRequest());
        guestJoin(token, "<b>").andExpect(status().isBadRequest());
        guestJoin(token, "One").andExpect(status().isCreated());
        guestJoin(token, "Two").andExpect(status().isCreated());
        guestJoin(token, "Three").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVITE_FULL"));

        // A starter deck is a live swipe session: free plans get two a week.
        create(alice, "{}").andExpect(status().isCreated());
        create(alice, "{}").andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ helpers

    private ResultActions create(User u, String body) throws Exception {
        return mvc.perform(auth(post("/api/v1/invites"), u).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions guestJoin(String token, String name) throws Exception {
        return mvc.perform(post("/api/v1/invites/guest").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("token", token, "displayName", name))));
    }

    private ResultActions guestSwipe(String guestToken, String imdb, boolean liked) throws Exception {
        return mvc.perform(guest(post("/api/v1/guest/session/swipes"), guestToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"imdbId\":\"" + imdb + "\",\"liked\":" + liked + "}"));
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
        return users.save(User.builder().email("guest_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("guest_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Swiper").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(plan).build());
    }

    private void link(User a, User b) {
        jdbc.update("update users set partner_id = ? where id = ?", b.getId(), a.getId());
        jdbc.update("update users set partner_id = ? where id = ?", a.getId(), b.getId());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User u) {
        return req.header("Authorization", "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow()));
    }

    private static MockHttpServletRequestBuilder guest(MockHttpServletRequestBuilder req, String guestToken) {
        return req.header("X-Guest-Token", guestToken);
    }
}
