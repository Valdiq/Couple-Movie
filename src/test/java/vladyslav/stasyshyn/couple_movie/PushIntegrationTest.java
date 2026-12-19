package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.push.PushGateway;
import vladyslav.stasyshyn.couple_movie.push.TestKeys;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-05: Web Push. Subscriptions are stored per browser and only for allowed push services, notifications go to the
 * right people for a live match, a join, an accepted invite and a new partner link, the user's settings are
 * respected, and a subscription the push service reports as gone is deleted. A fake gateway stands in for the push
 * services; the VAPID keys are generated for this run. Sends happen synchronously after commit here (async=false).
 */
@SpringBootTest(properties = {"app.live-swipe.deck-size=60", "app.push.async=false"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class PushIntegrationTest {

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("couple_movie_test")
            .withUsername("test")
            .withPassword("test");

    static final TestKeys VAPID = TestKeys.generate();

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("app.push.public-key", () -> VAPID.publicKey);
        registry.add("app.push.private-key", () -> VAPID.privateKey);
        registry.add("app.push.subject", () -> "mailto:test@example.com");
    }

    /** Records every send; answers 201 unless a status was set for the endpoint. */
    static class FakePushGateway implements PushGateway {
        record Sent(String endpoint, JsonNode payload) {
        }

        final List<Sent> sent = new CopyOnWriteArrayList<>();
        final Map<String, Integer> statuses = new ConcurrentHashMap<>();

        @Override
        public int send(Target target, byte[] payload, Duration ttl, String topic) throws Exception {
            sent.add(new Sent(target.endpoint(), new ObjectMapper().readTree(new String(payload, StandardCharsets.UTF_8))));
            return statuses.getOrDefault(target.endpoint(), 201);
        }

        List<Sent> to(String endpoint) {
            return sent.stream().filter(s -> s.endpoint().equals(endpoint)).toList();
        }
    }

    @TestConfiguration
    static class FakeGatewayConfig {
        @Bean
        @Primary
        FakePushGateway fakePushGateway() {
            return new FakePushGateway();
        }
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
    @Autowired private FakePushGateway gateway;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @BeforeEach
    void catalogue() {
        gateway.sent.clear();
        gateway.statuses.clear();
        for (int i = 0; i < 40; i++) {
            jdbc.update("""
                    INSERT INTO movies (imdb_id, title, year_val, type, genre, runtime, imdb_rating, imdb_votes, plot)
                    VALUES (?, ?, '2001', 'movie', 'Comedy', '95 min', 7.0, ?, 'A plot') ON CONFLICT (imdb_id) DO NOTHING
                    """, String.format("tt66%04d", i), "Push Film " + i, String.valueOf(1000 + i));
        }
    }

    @Test
    void configShowsThePublicKeyOnly() throws Exception {
        User alice = user();
        mvc.perform(auth(get("/api/v1/push/config"), alice)).andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.publicKey").value(VAPID.publicKey))
                .andExpect(jsonPath("$.privateKey").doesNotExist());
        mvc.perform(get("/api/v1/push/config")).andExpect(status().isUnauthorized());
    }

    @Test
    void subscribeStoresOneRowPerBrowserAndRejectsUnknownPushServices() throws Exception {
        User alice = user();
        User bob = user();
        String endpoint = endpoint();
        subscribe(alice, endpoint, "pl-PL").andExpect(status().isNoContent());
        subscribe(alice, endpoint, "pl").andExpect(status().isNoContent());
        assertThat(rows(alice)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT lang FROM push_subscriptions WHERE endpoint = ?", String.class, endpoint))
                .isEqualTo("pl");

        // The same browser signed in as bob now belongs to bob only.
        subscribe(bob, endpoint, "xx").andExpect(status().isNoContent());
        assertThat(rows(alice)).isZero();
        assertThat(rows(bob)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT lang FROM push_subscriptions WHERE endpoint = ?", String.class, endpoint))
                .isEqualTo("en");

        // The server only ever posts to known push services (no SSRF), over https on the default port.
        for (String bad : List.of("http://fcm.googleapis.com/fcm/send/x", "https://evil.example.com/push",
                "https://localhost/push", "https://fcm.googleapis.com:8443/x", "https://user@fcm.googleapis.com/x",
                "https://fcm.googleapis.com.evil.example/x", "https://push.services.mozilla.com.evil/x", "not a url")) {
            subscribe(alice, bad, "en").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("PUSH_SUBSCRIPTION_INVALID"));
        }
        subscribe(alice, "https://updates.push.services.mozilla.com/wpush/v2/" + UUID.randomUUID(), "en")
                .andExpect(status().isNoContent());
        // Keys must be a P-256 point and a 16-byte secret.
        mvc.perform(auth(post("/api/v1/push/subscribe"), alice).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endpoint\":\"" + endpoint() + "\",\"keys\":{\"p256dh\":\"abc\",\"auth\":\"abc\"}}"))
                .andExpect(status().isBadRequest());
        // Missing or malformed bodies are 4xx, never 5xx.
        mvc.perform(auth(post("/api/v1/push/subscribe"), alice).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(auth(post("/api/v1/push/subscribe"), alice).contentType(MediaType.APPLICATION_JSON).content("[1"))
                .andExpect(status().is4xxClientError());
        mvc.perform(auth(post("/api/v1/push/subscribe"), alice)).andExpect(status().is4xxClientError());
    }

    @Test
    void aUserKeepsTheirTenMostRecentBrowsers() throws Exception {
        User alice = user();
        for (int i = 0; i < 12; i++) {
            subscribe(alice, endpoint(), "en").andExpect(status().isNoContent());
        }
        assertThat(rows(alice)).isEqualTo(10);
    }

    @Test
    void unsubscribeRemovesOnlyTheCallersOwnBrowser() throws Exception {
        User alice = user();
        User mallory = user();
        String endpoint = endpoint();
        subscribe(alice, endpoint, "en").andExpect(status().isNoContent());
        unsubscribe(mallory, endpoint).andExpect(status().isNoContent());
        assertThat(rows(alice)).isEqualTo(1);
        unsubscribe(alice, endpoint).andExpect(status().isNoContent());
        unsubscribe(alice, endpoint).andExpect(status().isNoContent());
        assertThat(rows(alice)).isZero();
        mvc.perform(auth(post("/api/v1/push/unsubscribe"), alice).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aLiveMatchNotifiesTheOthersAndAJoinNotifiesTheStarter() throws Exception {
        User alice = user();
        User bob = user();
        link(alice, bob);
        String aliceBrowser = endpoint();
        String bobBrowser = endpoint();
        subscribe(alice, aliceBrowser, "de").andExpect(status().isNoContent());
        subscribe(bob, bobBrowser, "en").andExpect(status().isNoContent());

        JsonNode started = body(mvc.perform(auth(post("/api/v1/live-swipe/sessions"), alice)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isCreated()));
        String id = started.get("id").asText();
        String first = started.at("/cards/0/imdbId").asText();
        String title = started.at("/cards/0/title").asText();
        assertThat(gateway.sent).isEmpty();

        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/join"), bob)).andExpect(status().isOk());
        assertThat(gateway.to(aliceBrowser)).hasSize(1);
        JsonNode joined = gateway.to(aliceBrowser).get(0).payload();
        assertThat(joined.get("type").asText()).isEqualTo("SESSION_JOINED");
        assertThat(joined.get("lang").asText()).isEqualTo("de");
        assertThat(joined.at("/params/name").asText()).isEqualTo("Pusher");
        assertThat(joined.get("url").asText()).isEqualTo("/Swipe?session=" + id);
        // Joining again is not news.
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/join"), bob)).andExpect(status().isOk());
        assertThat(gateway.to(aliceBrowser)).hasSize(1);
        assertThat(gateway.to(bobBrowser)).isEmpty();

        swipe(alice, id, first).andExpect(jsonPath("$.match").value(false));
        swipe(bob, id, first).andExpect(jsonPath("$.match").value(true));
        // Alice gets the match; bob made it on screen and gets nothing.
        assertThat(gateway.to(bobBrowser)).isEmpty();
        assertThat(gateway.to(aliceBrowser)).hasSize(2);
        JsonNode match = gateway.to(aliceBrowser).get(1).payload();
        assertThat(match.get("type").asText()).isEqualTo("LIVE_MATCH");
        assertThat(match.at("/params/title").asText()).isEqualTo(title);
        // A repeated swipe on a match sends nothing new.
        swipe(bob, id, first).andExpect(jsonPath("$.match").value(true));
        assertThat(gateway.sent).hasSize(2);
    }

    @Test
    void settingsTurnCategoriesOff() throws Exception {
        User alice = user();
        User bob = user();
        link(alice, bob);
        String aliceBrowser = endpoint();
        subscribe(alice, aliceBrowser, "en").andExpect(status().isNoContent());

        mvc.perform(auth(get("/api/v1/push/preferences"), alice)).andExpect(status().isOk())
                .andExpect(jsonPath("$.liveMatch").value(true)).andExpect(jsonPath("$.sessionJoined").value(true))
                .andExpect(jsonPath("$.inviteAccepted").value(true)).andExpect(jsonPath("$.partnerLinked").value(true))
                .andExpect(jsonPath("$.sealedRatings").value(true)).andExpect(jsonPath("$.groupVotes").value(true))
                .andExpect(jsonPath("$.movieNights").value(true))
                .andExpect(jsonPath("$.wrapped").value(true));
        // F-12: one switch for every movie-night notification; it survives other updates.
        mvc.perform(auth(put("/api/v1/push/preferences"), alice).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"movieNights\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.movieNights").value(false)).andExpect(jsonPath("$.groupVotes").value(true));
        // F-11: one switch for every vote notification; it survives other updates.
        mvc.perform(auth(put("/api/v1/push/preferences"), alice).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"groupVotes\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.groupVotes").value(false)).andExpect(jsonPath("$.sealedRatings").value(true));
        // F-07: one switch for "partner sealed" and "revealed".
        mvc.perform(auth(put("/api/v1/push/preferences"), alice).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sealedRatings\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.sealedRatings").value(false)).andExpect(jsonPath("$.liveMatch").value(true));
        // Absent fields keep their value.
        mvc.perform(auth(put("/api/v1/push/preferences"), alice).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionJoined\":false}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionJoined").value(false)).andExpect(jsonPath("$.liveMatch").value(true));
        mvc.perform(auth(put("/api/v1/push/preferences"), alice).contentType(MediaType.APPLICATION_JSON)
                .content("{\"liveMatch\":false}")).andExpect(status().isOk());
        mvc.perform(auth(get("/api/v1/push/preferences"), alice))
                .andExpect(jsonPath("$.sessionJoined").value(false)).andExpect(jsonPath("$.liveMatch").value(false));
        // Another user's settings are their own.
        mvc.perform(auth(get("/api/v1/push/preferences"), bob)).andExpect(jsonPath("$.liveMatch").value(true));
        mvc.perform(auth(put("/api/v1/push/preferences"), alice).contentType(MediaType.APPLICATION_JSON)
                .content("{\"liveMatch\":\"maybe\"}")).andExpect(status().is4xxClientError());

        JsonNode started = body(mvc.perform(auth(post("/api/v1/live-swipe/sessions"), alice)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isCreated()));
        String id = started.get("id").asText();
        String first = started.at("/cards/0/imdbId").asText();
        mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/join"), bob)).andExpect(status().isOk());
        swipe(alice, id, first);
        swipe(bob, id, first).andExpect(jsonPath("$.match").value(true));
        // Both categories alice would have received are off.
        assertThat(gateway.sent).isEmpty();
    }

    @Test
    void aGoneSubscriptionIsDeletedAndOthersKeepWorking() throws Exception {
        User alice = user();
        User bob = user();
        String gone = endpoint();
        String missing = endpoint();
        String failing = endpoint();
        String fine = endpoint();
        for (String e : List.of(gone, missing, failing, fine)) {
            subscribe(alice, e, "en").andExpect(status().isNoContent());
        }
        gateway.statuses.put(gone, 410);
        gateway.statuses.put(missing, 404);
        gateway.statuses.put(failing, 500);

        String requestId = coupleInvite(bob, alice);
        mvc.perform(auth(post("/api/v1/couple/accept/" + requestId), bob)).andExpect(status().isOk());

        // Bob accepted alice's request: alice is told, on every browser she has.
        assertThat(gateway.sent).hasSize(4).allSatisfy(s -> {
            assertThat(s.payload().get("type").asText()).isEqualTo("PARTNER_LINKED");
            assertThat(s.payload().at("/params/name").asText()).isEqualTo("Pusher");
            assertThat(s.payload().get("url").asText()).isEqualTo("/Couple");
        });
        List<String> left = jdbc.queryForList("SELECT endpoint FROM push_subscriptions WHERE user_id = ?", String.class,
                alice.getId());
        assertThat(left).containsExactlyInAnyOrder(failing, fine);
    }

    @Test
    void anAcceptedInviteLinkNotifiesTheInviter() throws Exception {
        User alice = user();
        User carol = user();
        link(alice, carol);
        User dan = user();
        String aliceBrowser = endpoint();
        subscribe(alice, aliceBrowser, "en").andExpect(status().isNoContent());

        JsonNode created = body(mvc.perform(auth(post("/api/v1/invites"), alice).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isCreated()));
        String token = created.get("token").asText();

        // A guest joining the link's session tells alice.
        mvc.perform(post("/api/v1/invites/guest").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("token", token, "displayName", "Sam"))))
                .andExpect(status().isCreated());
        assertThat(gateway.to(aliceBrowser)).hasSize(1);
        assertThat(gateway.to(aliceBrowser).get(0).payload().get("type").asText()).isEqualTo("SESSION_JOINED");
        assertThat(gateway.to(aliceBrowser).get(0).payload().at("/params/name").asText()).isEqualTo("Sam");

        // Alice already has a partner, so dan accepting is an accepted invite, not a new partner.
        mvc.perform(auth(post("/api/v1/invites/accept"), dan).contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}")).andExpect(status().isOk());
        assertThat(gateway.to(aliceBrowser)).hasSize(2);
        assertThat(gateway.to(aliceBrowser).get(1).payload().get("type").asText()).isEqualTo("INVITE_ACCEPTED");
    }

    // ------------------------------------------------------------------ helpers

    private static String endpoint() {
        return "https://fcm.googleapis.com/fcm/send/" + UUID.randomUUID();
    }

    private ResultActions subscribe(User u, String endpoint, String lang) throws Exception {
        TestKeys browser = TestKeys.generate();
        String body = json.writeValueAsString(Map.of("endpoint", endpoint, "lang", lang,
                "keys", Map.of("p256dh", browser.publicKey, "auth", TestKeys.authSecret())));
        return mvc.perform(auth(post("/api/v1/push/subscribe"), u).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions unsubscribe(User u, String endpoint) throws Exception {
        return mvc.perform(auth(post("/api/v1/push/unsubscribe"), u).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("endpoint", endpoint))));
    }

    private ResultActions swipe(User u, String id, String imdb) throws Exception {
        return mvc.perform(auth(post("/api/v1/live-swipe/sessions/" + id + "/swipes"), u)
                .contentType(MediaType.APPLICATION_JSON).content("{\"imdbId\":\"" + imdb + "\",\"liked\":true}"));
    }

    /** {@code from} sends a couple request to {@code to}; returns its id. */
    private String coupleInvite(User to, User from) throws Exception {
        mvc.perform(auth(post("/api/v1/couple/invite").param("username", users.findById(to.getId()).orElseThrow()
                .getDisplayUsername()), from)).andExpect(status().isOk());
        List<Long> ids = jdbc.queryForList("SELECT id FROM couple_requests WHERE receiver_email = ? AND status = 'PENDING'",
                Long.class, to.getEmail());
        return String.valueOf(new ArrayList<>(ids).get(0));
    }

    private int rows(User u) {
        return jdbc.queryForObject("SELECT count(*) FROM push_subscriptions WHERE user_id = ?", Integer.class, u.getId());
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private User user() {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("push_" + n + "_" + UUID.randomUUID() + "@example.com")
                .displayUsername("push_" + n + "_" + UUID.randomUUID().toString().substring(0, 6))
                .password("x").firstName("Pusher").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(SubscriptionPlan.FREE).build());
    }

    private void link(User a, User b) {
        jdbc.update("update users set partner_id = ? where id = ?", b.getId(), a.getId());
        jdbc.update("update users set partner_id = ? where id = ?", a.getId(), b.getId());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User u) {
        return req.header("Authorization", "Bearer " + jwt.generateToken(users.findById(u.getId()).orElseThrow()));
    }
}
