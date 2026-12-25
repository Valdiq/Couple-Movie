package vladyslav.stasyshyn.couple_movie;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.history.HistoryImport;
import vladyslav.stasyshyn.couple_movie.history.HistoryImportRepository;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.CoupleRequest;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.UserFavorite;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupRequest;
import vladyslav.stasyshyn.couple_movie.model.RequestStatus;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.CoupleRequestRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRequestRepository;
import vladyslav.stasyshyn.couple_movie.ai.store.AiConversation;
import vladyslav.stasyshyn.couple_movie.ai.store.AiConversationRepository;
import vladyslav.stasyshyn.couple_movie.ai.store.AiPendingAction;
import vladyslav.stasyshyn.couple_movie.ai.store.AiPendingActionRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.service.TmdbService;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * IMP-09 (D-08, T-19): every controller endpoint is called as anonymous, the owner ("user"), the owner's partner,
 * an unrelated user ("other"), an admin and an F-01 guest (a guest token of the owner's invite, sent both as
 * {@code X-Guest-Token} and as a bearer token), and the status must match the rule below. Unless a rule says
 * otherwise, a guest is treated exactly like an anonymous caller: guests are denied everywhere but their session.
 *
 * <p>Endpoints are discovered from the {@code @RequestMapping} annotations of every {@code @RestController} in the
 * application package (including controllers that only load when AI is on), so a new endpoint without a rule in
 * {@link #RULES} fails {@link #everyEndpointHasARuleAndEveryRuleAnEndpoint()}.
 *
 * <p>Path variables point at the owner's resources: her watch group, a film in her lists, a join request to her
 * group, an invitation and a couple request addressed to her. After the anonymous, other and admin calls the test
 * also checks that none of those resources changed (no cross-account writes).
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class AccessControlMatrixIntegrationTest {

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

    // External services: no network calls from the matrix.
    @MockBean
    private MovieSearchService movieSearchService;
    @MockBean
    private OmdbService omdbService;
    @MockBean
    private TmdbService tmdbService;
    @MockBean
    private EmailService emailService;

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserRepository userRepository;
    @Autowired private MovieRepository movieRepository;
    @Autowired private CoupleMovieRepository coupleMovieRepository;
    @Autowired private CoupleRequestRepository coupleRequestRepository;
    @Autowired private UserFavoriteRepository favoriteRepository;
    @Autowired private WatchGroupRepository groupRepository;
    @Autowired private WatchGroupMemberRepository memberRepository;
    @Autowired private WatchGroupMovieRepository groupMovieRepository;
    @Autowired private WatchGroupRequestRepository groupRequestRepository;
    @Autowired private AiConversationRepository conversationRepository;
    @Autowired private AiPendingActionRepository actionRepository;
    @Autowired private HistoryImportRepository historyImportRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private static final String APP_PACKAGE = "vladyslav.stasyshyn.couple_movie";
    private static final String MOVIE = "tt0000042";
    private static final String PASSWORD = "password123";

    enum Caller { ANONYMOUS, OTHER, ADMIN, GUEST, PARTNER, USER }

    enum Expect {
        /** The security layer and the controller let the caller in: not 401/403, and no unexpected 5xx. */
        ALLOW,
        /** 401. */
        UNAUTHENTICATED,
        /** 403 (role rule). */
        FORBIDDEN,
        /** 403 or 404: the resource belongs to someone else and must not be readable or writable. */
        DENY
    }

    record Rule(Expect anonymous, Expect user, Expect partner, Expect other, Expect admin, Expect guest) {
        /** A guest gets what an anonymous caller gets. */
        Rule(Expect anonymous, Expect user, Expect partner, Expect other, Expect admin) {
            this(anonymous, user, partner, other, admin, anonymous);
        }

        Expect of(Caller caller) {
            return switch (caller) {
                case ANONYMOUS -> anonymous;
                case GUEST -> guest;
                case USER -> user;
                case PARTNER -> partner;
                case OTHER -> other;
                case ADMIN -> admin;
            };
        }
    }

    /** Anyone, signed in or not. */
    private static final Rule PUBLIC = new Rule(Expect.ALLOW, Expect.ALLOW, Expect.ALLOW, Expect.ALLOW, Expect.ALLOW);
    /** Any signed-in user, acting on their own data only. */
    private static final Rule SIGNED_IN = new Rule(Expect.UNAUTHENTICATED, Expect.ALLOW, Expect.ALLOW, Expect.ALLOW, Expect.ALLOW);
    /** Only the owner of the resource in the path (group owner/member, invitee); admins get no bypass. */
    private static final Rule OWNER = new Rule(Expect.UNAUTHENTICATED, Expect.ALLOW, Expect.DENY, Expect.DENY, Expect.DENY);
    /** F-02: the people who joined a live swipe session (here the owner and her partner); others get 404. */
    private static final Rule PARTICIPANTS = new Rule(Expect.UNAUTHENTICATED, Expect.ALLOW, Expect.ALLOW, Expect.DENY, Expect.DENY);
    /** F-01: only a guest token works; the session comes from the token. Account tokens get 401. */
    private static final Rule GUEST_ONLY = new Rule(Expect.UNAUTHENTICATED, Expect.UNAUTHENTICATED,
            Expect.UNAUTHENTICATED, Expect.UNAUTHENTICATED, Expect.UNAUTHENTICATED, Expect.ALLOW);
    /** ADMIN role only. */
    private static final Rule ADMIN_ONLY = new Rule(Expect.UNAUTHENTICATED, Expect.FORBIDDEN, Expect.FORBIDDEN, Expect.FORBIDDEN, Expect.ALLOW);

    /** One rule per endpoint, keyed "METHOD /path". Add a rule here for every new endpoint. */
    static final Map<String, Rule> RULES = new TreeMap<>(Map.ofEntries(
            // Authentication
            entry("POST /api/v1/auth/register", PUBLIC),
            entry("POST /api/v1/auth/authenticate", PUBLIC),
            entry("POST /api/v1/auth/oauth2/exchange", PUBLIC),
            entry("POST /api/v1/auth/logout", PUBLIC),
            entry("GET /api/v1/auth/me", SIGNED_IN),
            entry("PUT /api/v1/auth/me", SIGNED_IN),
            entry("POST /api/v1/auth/update-password", SIGNED_IN),
            entry("POST /api/v1/auth/verify-email", PUBLIC),
            entry("POST /api/v1/auth/resend-verification", PUBLIC),
            entry("POST /api/v1/auth/forgot-password", PUBLIC),
            entry("POST /api/v1/auth/forgot-password-token", PUBLIC),
            // Movies catalogue (public) and per-user AI features
            entry("GET /api/v1/movies/search", PUBLIC),
            entry("GET /api/v1/movies/search-all", PUBLIC),
            entry("GET /api/v1/movies/trending", PUBLIC),
            entry("GET /api/v1/movies/advanced-search", PUBLIC),
            entry("GET /api/v1/movies/autocomplete", PUBLIC),
            entry("GET /api/v1/movies/search/ai", SIGNED_IN),
            entry("GET /api/v1/movies/by-genres", PUBLIC),
            entry("GET /api/v1/movies/by-emotion", PUBLIC),
            entry("GET /api/v1/movies/by-emotions", PUBLIC),
            entry("GET /api/v1/movies/filter", PUBLIC),
            entry("GET /api/v1/movies/{imdbId}", PUBLIC),
            // F-03: public like the film details; personal (saved country, "mine") only for the signed-in caller.
            entry("GET /api/v1/movies/{imdbId}/poster", PUBLIC),
            entry("GET /api/v1/movies/{imdbId}/watch-providers", PUBLIC),
            entry("GET /api/v1/movies/random", SIGNED_IN),
            entry("POST /api/v1/movies/batch-ratings", PUBLIC),
            entry("GET /api/v1/movies/recommendations", SIGNED_IN),
            entry("GET /api/v1/emotions", PUBLIC),
            entry("GET /api/v1/emotions/genres", PUBLIC),
            // Couple link: requestId is a couple request addressed to the owner
            entry("POST /api/v1/couple/invite", SIGNED_IN),
            entry("POST /api/v1/couple/accept/{requestId}", OWNER),
            entry("POST /api/v1/couple/reject/{requestId}", OWNER),
            entry("GET /api/v1/couple/invites", SIGNED_IN),
            entry("GET /api/v1/couple/partner", SIGNED_IN),
            entry("POST /api/v1/couple/break", SIGNED_IN),
            // Couple list: scoped to the caller's couple
            entry("GET /api/v1/couple/movies", SIGNED_IN),
            entry("GET /api/v1/couple/movies/my-ids", SIGNED_IN),
            entry("POST /api/v1/couple/movies", SIGNED_IN),
            entry("DELETE /api/v1/couple/movies/{imdbId}", SIGNED_IN),
            entry("PATCH /api/v1/couple/movies/{imdbId}", SIGNED_IN),
            entry("POST /api/v1/couple/movies/{imdbId}/rate", SIGNED_IN),
            entry("GET /api/v1/couple/movies/stats", SIGNED_IN),
            entry("GET /api/v1/couple/movies/check/{imdbId}", SIGNED_IN),
            // Favourites: scoped to the caller
            entry("GET /api/v1/favorites", SIGNED_IN),
            entry("GET /api/v1/favorites/ids", SIGNED_IN),
            entry("POST /api/v1/favorites", SIGNED_IN),
            entry("PATCH /api/v1/favorites/{imdbId}", SIGNED_IN),
            entry("DELETE /api/v1/favorites/{imdbId}", SIGNED_IN),
            entry("GET /api/v1/favorites/check/{imdbId}", SIGNED_IN),
            // F-04: history import; a preview of another user is a 404.
            entry("POST /api/v1/import/preview", SIGNED_IN),
            entry("POST /api/v1/import/{importId}/confirm", OWNER),
            // Watch groups: groupKey is the owner's group
            entry("POST /api/v1/group-watch", SIGNED_IN),
            entry("POST /api/v1/group-watch/join/{groupKey}", SIGNED_IN),
            entry("GET /api/v1/group-watch/my-groups", SIGNED_IN),
            entry("GET /api/v1/group-watch/{groupKey}", OWNER),
            entry("POST /api/v1/group-watch/{groupKey}/movies", OWNER),
            entry("DELETE /api/v1/group-watch/{groupKey}/movies/{imdbId}", OWNER),
            entry("PUT /api/v1/group-watch/{groupKey}/movies/{imdbId}", OWNER),
            entry("GET /api/v1/group-watch/requests", SIGNED_IN),
            entry("POST /api/v1/group-watch/requests/{requestId}/accept", OWNER),
            entry("POST /api/v1/group-watch/requests/{requestId}/reject", OWNER),
            entry("GET /api/v1/group-watch/invitations", SIGNED_IN),
            entry("POST /api/v1/group-watch/invitations/{requestId}/accept", OWNER),
            entry("POST /api/v1/group-watch/invitations/{requestId}/decline", OWNER),
            entry("POST /api/v1/group-watch/invite-username", SIGNED_IN),
            entry("DELETE /api/v1/group-watch/{groupKey}/members/{userId}", OWNER),
            entry("POST /api/v1/group-watch/{groupKey}/leave", OWNER),
            entry("GET /api/v1/group-watch/{groupKey}/recommendations", OWNER),
            // AI chat v2 (IMP-16): conversationId and actionId belong to the owner
            entry("POST /api/v1/ai/chat/stream", SIGNED_IN),
            entry("GET /api/v1/ai/chat/conversations", SIGNED_IN),
            entry("GET /api/v1/ai/chat/conversations/{conversationId}", OWNER),
            entry("DELETE /api/v1/ai/chat/conversations/{conversationId}", OWNER),
            entry("POST /api/v1/ai/chat/actions/{actionId}/confirm", OWNER),
            entry("POST /api/v1/ai/chat/actions/{actionId}/decline", OWNER),
            // F-02: live swipe; sessionId is a session the owner started and her partner joined
            entry("POST /api/v1/live-swipe/sessions", SIGNED_IN),
            entry("GET /api/v1/live-swipe/sessions/open", SIGNED_IN),
            entry("GET /api/v1/live-swipe/sessions/{sessionId}", PARTICIPANTS),
            entry("POST /api/v1/live-swipe/sessions/{sessionId}/join", PARTICIPANTS),
            entry("POST /api/v1/live-swipe/sessions/{sessionId}/swipes", PARTICIPANTS),
            entry("GET /api/v1/live-swipe/sessions/{sessionId}/events", PARTICIPANTS),
            entry("POST /api/v1/live-swipe/sessions/{sessionId}/matches/{imdbId}/list", PARTICIPANTS),
            entry("POST /api/v1/live-swipe/sessions/{sessionId}/end", OWNER),
            // F-01: invite links and the guest's own session
            entry("POST /api/v1/invites", SIGNED_IN),
            entry("GET /api/v1/invites", SIGNED_IN),
            entry("DELETE /api/v1/invites/{inviteId}", OWNER),
            entry("POST /api/v1/invites/preview", PUBLIC),
            entry("POST /api/v1/invites/guest", PUBLIC),
            entry("POST /api/v1/invites/accept", SIGNED_IN),
            entry("GET /api/v1/guest/session", GUEST_ONLY),
            entry("POST /api/v1/guest/session/swipes", GUEST_ONLY),
            entry("GET /api/v1/guest/session/events", GUEST_ONLY),
            // F-05: push subscriptions and settings are the caller's own
            entry("GET /api/v1/push/config", SIGNED_IN),
            entry("POST /api/v1/push/subscribe", SIGNED_IN),
            entry("POST /api/v1/push/unsubscribe", SIGNED_IN),
            entry("GET /api/v1/push/preferences", SIGNED_IN),
            entry("PUT /api/v1/push/preferences", SIGNED_IN),
            entry("PUT /api/v1/push/language", SIGNED_IN),
            // F-06: compatibility of the caller's own couple, or of a group the caller is in (others get 404)
            entry("GET /api/v1/taste/me", SIGNED_IN),
            entry("GET /api/v1/taste/couple", SIGNED_IN),
            entry("GET /api/v1/taste/groups/{groupId}", OWNER),
            // F-08: the Wrapped of the caller's own couple, or of a group the caller is in (others get 404)
            entry("GET /api/v1/wrapped/me", SIGNED_IN),
            entry("GET /api/v1/wrapped/couple", SIGNED_IN),
            entry("GET /api/v1/wrapped/groups/{groupId}", OWNER),
            // F-14: Surprise Me for the caller (or the caller's couple), or for a group the caller is in (others get 404)
            entry("POST /api/v1/surprise", SIGNED_IN),
            entry("POST /api/v1/surprise/groups/{groupId}", OWNER),
            // F-07: sealed ratings of the caller's couple, or of a group the caller is a member of
            entry("GET /api/v1/sealed-ratings/couple", SIGNED_IN),
            entry("POST /api/v1/sealed-ratings/couple/{imdbId}", SIGNED_IN),
            entry("GET /api/v1/sealed-ratings/groups/{groupId}", OWNER),
            entry("POST /api/v1/sealed-ratings/groups/{groupId}/{imdbId}", OWNER),
            // F-11: group votes; only members of the group (404 for everyone else, ballots stay secret)
            entry("GET /api/v1/group-votes/groups/{groupId}", OWNER),
            entry("POST /api/v1/group-votes/groups/{groupId}", OWNER),
            entry("GET /api/v1/group-votes/{voteId}", OWNER),
            entry("POST /api/v1/group-votes/{voteId}/ballot", OWNER),
            entry("POST /api/v1/group-votes/{voteId}/cancel", OWNER),
            // F-12: movie nights of the caller's couple, or of a group the caller is a member of (404 for anyone else)
            entry("GET /api/v1/movie-nights/couple", SIGNED_IN),
            entry("POST /api/v1/movie-nights/couple", SIGNED_IN),
            entry("GET /api/v1/movie-nights/groups/{groupId}", OWNER),
            entry("POST /api/v1/movie-nights/groups/{groupId}", OWNER),
            entry("GET /api/v1/movie-nights/{nightId}", OWNER),
            entry("PUT /api/v1/movie-nights/{nightId}", OWNER),
            entry("POST /api/v1/movie-nights/{nightId}/rsvp", OWNER),
            entry("POST /api/v1/movie-nights/{nightId}/vote", OWNER),
            entry("POST /api/v1/movie-nights/{nightId}/watched", OWNER),
            entry("POST /api/v1/movie-nights/{nightId}/skip", OWNER),
            entry("POST /api/v1/movie-nights/{nightId}/cancel", OWNER),
            // F-09: the caller's own skip history; another user's call only ever touches their own
            entry("GET /api/v1/skips", SIGNED_IN),
            entry("PUT /api/v1/skips/settings", SIGNED_IN),
            entry("DELETE /api/v1/skips", SIGNED_IN),
            // F-03: the caller's own country and services, and the provider list for picking them.
            entry("GET /api/v1/watch/settings", SIGNED_IN),
            entry("PUT /api/v1/watch/settings", SIGNED_IN),
            entry("GET /api/v1/watch/providers", SIGNED_IN),
            entry("POST /api/v1/skips/not-for-me/{imdbId}", SIGNED_IN),
            entry("DELETE /api/v1/skips/not-for-me/{imdbId}", SIGNED_IN),
            // Plans (IMP-14): the caller's own entitlements and trial
            entry("GET /api/v1/plans", PUBLIC),
            entry("GET /api/v1/me/entitlements", SIGNED_IN),
            entry("POST /api/v1/me/trial", SIGNED_IN),
            // Asking for a paid plan while payments are closed: only ever the caller's own rows
            entry("POST /api/v1/plan-interest/view", SIGNED_IN),
            entry("POST /api/v1/plan-interest/press", SIGNED_IN),
            entry("PUT /api/v1/plan-interest/notify", SIGNED_IN),
            entry("PUT /api/v1/plan-interest/answer", SIGNED_IN),
            // IMP-13: own data export and account deletion; only ever the caller's own account.
            entry("GET /api/v1/me/export", SIGNED_IN),
            entry("DELETE /api/v1/me", SIGNED_IN),
            // Payments and support
            entry("POST /api/v1/subscription/checkout", SIGNED_IN),
            entry("POST /api/v1/subscription/portal", SIGNED_IN),
            entry("POST /api/webhook/stripe", PUBLIC),
            entry("POST /api/v1/support/feedback", SIGNED_IN),
            // Admin
            entry("POST /api/admin/ai/backfill-vectors", ADMIN_ONLY),
            entry("GET /api/admin/ai/embeddings", ADMIN_ONLY),
            entry("POST /api/admin/translations/backfill", ADMIN_ONLY),
            entry("POST /api/admin/translations/stop", ADMIN_ONLY),
            entry("GET /api/admin/translations/status", ADMIN_ONLY),
            entry("POST /api/admin/series/import", ADMIN_ONLY),
            entry("POST /api/admin/series/stop", ADMIN_ONLY),
            entry("GET /api/admin/series/status", ADMIN_ONLY),
            entry("GET /api/admin/system", ADMIN_ONLY),
            entry("GET /api/admin/statistics", ADMIN_ONLY),
            entry("GET /api/admin/safety/users", ADMIN_ONLY),
            entry("POST /api/admin/safety/users/{userId}/pause", ADMIN_ONLY),
            entry("POST /api/admin/safety/users/{userId}/ban", ADMIN_ONLY),
            entry("POST /api/admin/safety/users/{userId}/restore", ADMIN_ONLY),
            entry("GET /api/admin/safety/ai-chat", ADMIN_ONLY),
            entry("PUT /api/admin/safety/ai-chat", ADMIN_ONLY)
    ));

    /** Request bodies where "{}" would not exercise the endpoint; {userEmail} is replaced with the owner's email. */
    private static final Map<String, String> BODIES = Map.of(
            "POST /api/v1/auth/authenticate", "{\"email\":\"{userEmail}\",\"password\":\"" + PASSWORD + "\"}",
            "POST /api/v1/auth/update-password", "{\"currentPassword\":\"wrong-password\",\"newPassword\":\"another-password-1\"}",
            "POST /api/v1/group-watch/{groupKey}/movies", "{\"imdb_id\":\"" + MOVIE + "\"}",
            "POST /api/v1/live-swipe/sessions/{sessionId}/swipes", "{\"imdbId\":\"" + MOVIE + "\",\"liked\":true}",
            "POST /api/v1/guest/session/swipes", "{\"imdbId\":\"" + MOVIE + "\",\"liked\":true}",
            "POST /api/v1/invites/preview", "{\"token\":\"{inviteToken}\"}",
            "POST /api/v1/invites/guest", "{\"token\":\"{inviteToken}\",\"displayName\":\"Sam\"}",
            "POST /api/v1/invites/accept", "{\"token\":\"{inviteToken}\"}");

    /** Query strings for endpoints whose required parameters are validated before the access check. */
    private static final Map<String, String> QUERIES = Map.of(
            "GET /api/v1/movies/search/ai", "query=romantic+comedy",
            "POST /api/admin/translations/backfill", "maxFilms=1&ai=false");

    @Test
    void everyEndpointHasARuleAndEveryRuleAnEndpoint() {
        Set<String> endpoints = discoverEndpoints();
        assertThat(endpoints).as("endpoints found by scanning @RestController classes").hasSizeGreaterThan(50);
        Set<String> withoutRule = new TreeSet<>(endpoints);
        withoutRule.removeAll(RULES.keySet());
        Set<String> staleRules = new TreeSet<>(RULES.keySet());
        staleRules.removeAll(endpoints);
        assertThat(withoutRule).as("endpoints without an access rule; add one to RULES").isEmpty();
        assertThat(staleRules).as("rules for endpoints that no longer exist; remove them from RULES").isEmpty();
    }

    @TestFactory
    Stream<DynamicTest> everyEndpointEnforcesItsRuleForEveryCaller() {
        return discoverEndpoints().stream()
                .filter(RULES::containsKey)
                .map(endpoint -> DynamicTest.dynamicTest(endpoint, () -> checkEndpoint(endpoint, RULES.get(endpoint))));
    }

    private void checkEndpoint(String endpoint, Rule rule) throws Exception {
        Fixture fx = createFixture();
        List<String> failures = new ArrayList<>();
        for (Caller caller : Caller.values()) {
            if (caller == Caller.PARTNER) {
                // Anonymous, other and admin calls are done: nothing of the owner's may have changed.
                fx.assertUntouched(endpoint);
            }
            int status = call(endpoint, caller, fx);
            Expect expect = rule.of(caller);
            if (!matches(expect, status)) {
                failures.add(caller + " expected " + expect + " but got " + status);
            }
        }
        assertThat(failures).as(endpoint).isEmpty();
    }

    private static boolean matches(Expect expect, int status) {
        return switch (expect) {
            // 503 is the deliberate answer of a disabled integration (AI, Stripe) in the test profile.
            case ALLOW -> status != 401 && status != 403 && (status < 500 || status == 503);
            case UNAUTHENTICATED -> status == 401;
            case FORBIDDEN -> status == 403;
            case DENY -> status == 403 || status == 404;
        };
    }

    private int call(String endpoint, Caller caller, Fixture fx) throws Exception {
        String[] parts = endpoint.split(" ", 2);
        String path = parts[1]
                .replace("{groupKey}", fx.group.getGroupKey())
                .replace("{groupId}", String.valueOf(fx.group.getId()))
                .replace("{imdbId}", MOVIE)
                .replace("{userId}", String.valueOf(fx.member.getId()))
                .replace("{conversationId}", fx.conversation.getId().toString())
                .replace("{actionId}", fx.action.getId().toString())
                .replace("{importId}", fx.historyImport.getId().toString())
                .replace("{sessionId}", fx.liveSession.toString())
                .replace("{inviteId}", String.valueOf(fx.inviteId))
                .replace("{voteId}", String.valueOf(fx.voteId))
                .replace("{nightId}", String.valueOf(fx.nightId));
        if (path.contains("{requestId}")) {
            long requestId = path.startsWith("/api/v1/couple/") ? fx.coupleRequest.getId()
                    : path.contains("/invitations/") ? fx.invitation.getId()
                    : fx.joinRequest.getId();
            path = path.replace("{requestId}", String.valueOf(requestId));
        }
        assertThat(path).as("unresolved path variable in " + endpoint).doesNotContain("{");

        HttpMethod method = HttpMethod.valueOf(parts[0]);
        String query = QUERIES.get(endpoint);
        MockHttpServletRequestBuilder req = request(method, query == null ? path : path + "?" + query);
        if (method != HttpMethod.GET && method != HttpMethod.DELETE) {
            req.contentType(MediaType.APPLICATION_JSON)
                    .content(BODIES.getOrDefault(endpoint, "{}").replace("{userEmail}", fx.user.getEmail())
                            .replace("{inviteToken}", fx.inviteToken));
        }
        if (caller == Caller.GUEST) {
            // Both ways a client could present it; neither may open anything outside /api/v1/guest/**.
            req.header("X-Guest-Token", fx.guestToken).header("Authorization", "Bearer " + fx.guestToken);
        }
        User who = switch (caller) {
            case ANONYMOUS, GUEST -> null;
            case USER -> fx.user;
            case PARTNER -> fx.partner;
            case OTHER -> fx.other;
            case ADMIN -> fx.admin;
        };
        if (who != null) {
            // A fresh token per call: logout and password changes revoke earlier ones.
            User current = userRepository.findById(who.getId()).orElseThrow();
            req.header("Authorization", "Bearer " + jwtService.generateToken(current));
        }
        return mockMvc.perform(req).andReturn().getResponse().getStatus();
    }

    /** Endpoints of every @RestController in the application package, as "METHOD /path". */
    static Set<String> discoverEndpoints() {
        // Conditions are evaluated against an environment with every optional feature on, so controllers that
        // only load with AI enabled are listed too.
        StandardEnvironment allFeaturesOn = new StandardEnvironment();
        allFeaturesOn.getPropertySources().addFirst(new MapPropertySource("all-features", Map.of("app.ai.enabled", "true")));
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false, allFeaturesOn);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<String> endpoints = new TreeSet<>();
        scanner.findCandidateComponents(APP_PACKAGE).forEach(bean -> {
            Class<?> type = ClassUtils.resolveClassName(bean.getBeanClassName(), AccessControlMatrixIntegrationTest.class.getClassLoader());
            RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
            String prefix = base != null && base.path().length > 0 ? base.path()[0] : "";
            for (Method m : type.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(m, RequestMapping.class);
                if (mapping == null) {
                    continue;
                }
                String[] paths = mapping.path().length > 0 ? mapping.path() : new String[]{""};
                for (String p : paths) {
                    for (RequestMethod verb : mapping.method()) {
                        endpoints.add(verb.name() + " " + prefix + p);
                    }
                }
            }
        });
        return endpoints;
    }

    // ---------------------------------------------------------------- fixture

    private static final AtomicInteger SEQ = new AtomicInteger();

    private final class Fixture {
        User user;
        User partner;
        User other;
        User admin;
        User member;
        WatchGroup group;
        WatchGroupRequest joinRequest;
        WatchGroupRequest invitation;
        CoupleRequest coupleRequest;
        AiConversation conversation;
        AiPendingAction action;
        HistoryImport historyImport;
        UUID liveSession;
        UUID inviteSession;
        long inviteId;
        String inviteToken;
        String guestToken;
        long voteId;
        long nightId;

        void assertUntouched(String endpoint) {
            String why = "owner's data changed by a non-owner call to " + endpoint;
            assertThat(conversationRepository.findById(conversation.getId())).as(why).isPresent();
            assertThat(actionRepository.findById(action.getId()).orElseThrow().getStatus()).as(why)
                    .isEqualTo(AiPendingAction.Status.PENDING);
            assertThat(userRepository.findById(user.getId()).orElseThrow().getPartnerId()).as(why).isEqualTo(partner.getId());
            assertThat(groupRepository.findByGroupKey(group.getGroupKey())).as(why).isPresent();
            assertThat(memberRepository.findByGroupIdAndUserId(group.getId(), member.getId())).as(why).isPresent();
            assertThat(memberRepository.findByGroupIdAndUserId(group.getId(), user.getId())).as(why).isPresent();
            assertThat(groupMovieRepository.findByGroupId(group.getId())).as(why).hasSize(1);
            assertThat(groupRequestRepository.findById(joinRequest.getId()).orElseThrow().getStatus()).as(why).isEqualTo(RequestStatus.PENDING);
            assertThat(groupRequestRepository.findById(invitation.getId()).orElseThrow().getStatus()).as(why).isEqualTo(RequestStatus.PENDING);
            assertThat(coupleRequestRepository.findById(coupleRequest.getId()).orElseThrow().getStatus()).as(why).isEqualTo(RequestStatus.PENDING);
            CoupleMovie shared = coupleMovieRepository.findByCoupleKeyAndImdbId(
                    CoupleMovie.buildCoupleKey(user.getId(), partner.getId()), MOVIE).orElse(null);
            assertThat(shared).as(why).isNotNull();
            // F-07: nobody outside the couple or the group opened a sealed rating on their films.
            assertThat(jdbc.queryForObject("SELECT count(*) FROM sealed_ratings", Integer.class)).as(why).isZero();
            // F-11: nobody outside the group voted in, cancelled or started a vote of the group.
            assertThat(jdbc.queryForObject("SELECT count(*) FROM group_vote_ballots WHERE vote_id = ?", Integer.class,
                    voteId)).as(why).isZero();
            assertThat(jdbc.queryForObject("SELECT closed_at IS NULL FROM group_votes WHERE id = ?", Boolean.class,
                    voteId)).as(why).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM group_votes WHERE group_id = ?", Integer.class,
                    group.getId())).as(why).isEqualTo(1);
            // F-12: nobody outside the group answered, changed, cancelled or planned one of its movie nights.
            assertThat(jdbc.queryForObject("SELECT count(*) FROM movie_night_rsvps WHERE night_id = ?", Integer.class,
                    nightId)).as(why).isZero();
            assertThat(jdbc.queryForObject("SELECT status || local_start FROM movie_nights WHERE id = ?", String.class,
                    nightId)).as(why).isEqualTo("PLANNED2099-01-01 20:00:00");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM movie_nights", Integer.class)).as(why).isEqualTo(1);
            assertThat(favoriteRepository.existsByUserAndImdbId(user, MOVIE)).as(why).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM skip_events WHERE user_id = ?", Integer.class,
                    user.getId())).as(why).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT skip_hide_days FROM users WHERE id = ?", Integer.class,
                    user.getId())).as(why).isEqualTo(30);
            assertThat(jdbc.queryForObject("SELECT status FROM live_swipe_sessions WHERE id = ?", String.class,
                    liveSession)).as(why).isEqualTo("ACTIVE");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_participants WHERE session_id = ?",
                    Integer.class, liveSession)).as(why).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_swipes WHERE session_id = ?",
                    Integer.class, liveSession)).as(why).isZero();
            assertThat(jdbc.queryForObject("SELECT revoked_at IS NULL FROM live_swipe_invites WHERE id = ?",
                    Boolean.class, inviteId)).as(why).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM live_swipe_participants WHERE session_id = ? "
                    + "AND user_id = ?", Integer.class, inviteSession, user.getId())).as(why).isEqualTo(1);
        }
    }

    private Fixture createFixture() throws Exception {
        if (!movieRepository.existsById(MOVIE)) {
            movieRepository.save(Movie.builder().imdbId(MOVIE).title("Matrix Film").year("2001").type("movie")
                    .genre("Drama").director("D").writer("W").plot("P").imdbRating(7.0).build());
        }
        Fixture fx = new Fixture();
        fx.user = newUser("owner", Role.USER);
        fx.partner = newUser("partner", Role.USER);
        fx.other = newUser("other", Role.USER);
        fx.admin = newUser("admin", Role.ADMIN);
        fx.member = newUser("member", Role.USER);
        // F-09: the owner's own skip; nobody else's call may remove it or change the owner's setting.
        jdbc.update("INSERT INTO skip_events (user_id, imdb_id, source) VALUES (?, ?, 'NOT_FOR_ME')", fx.user.getId(), MOVIE);
        User applicant = newUser("applicant", Role.USER);
        User otherOwner = newUser("otherowner", Role.USER);
        User suitor = newUser("suitor", Role.USER);

        fx.user.setPartnerId(fx.partner.getId());
        fx.partner.setPartnerId(fx.user.getId());
        userRepository.save(fx.user);
        userRepository.save(fx.partner);

        fx.group = newGroup(fx.user);
        memberRepository.save(WatchGroupMember.builder().groupId(fx.group.getId()).userId(fx.member.getId()).build());
        groupMovieRepository.save(WatchGroupMovie.builder().groupId(fx.group.getId()).imdbId(MOVIE)
                .title("Matrix Film").addedByUserId(fx.user.getId()).build());
        fx.joinRequest = groupRequestRepository.save(WatchGroupRequest.builder().groupId(fx.group.getId())
                .userId(applicant.getId()).status(RequestStatus.PENDING).createdAt(LocalDateTime.now()).build());
        WatchGroup otherGroup = newGroup(otherOwner);
        fx.invitation = groupRequestRepository.save(WatchGroupRequest.builder().groupId(otherGroup.getId())
                .userId(fx.user.getId()).status(RequestStatus.PENDING).invitedByOwner(true)
                .createdAt(LocalDateTime.now()).build());

        fx.coupleRequest = coupleRequestRepository.save(CoupleRequest.builder().sender(suitor)
                .receiverEmail(fx.user.getEmail()).status(RequestStatus.PENDING).createdAt(LocalDateTime.now()).build());
        coupleMovieRepository.save(CoupleMovie.builder()
                .coupleKey(CoupleMovie.buildCoupleKey(fx.user.getId(), fx.partner.getId()))
                .imdbId(MOVIE).title("Matrix Film").addedByUserId(fx.user.getId()).userYouAdded(true).build());
        favoriteRepository.save(UserFavorite.builder().user(fx.user).imdbId(MOVIE).title("Matrix Film").build());
        LocalDateTime now = LocalDateTime.now();
        fx.conversation = conversationRepository.save(new AiConversation(UUID.randomUUID(), fx.user.getId(), "Owner chat", now, now));
        fx.action = actionRepository.save(new AiPendingAction(UUID.randomUUID(), fx.user.getId(), fx.conversation.getId(),
                MOVIE, "Matrix Film", AiPendingAction.TargetList.FAVORITES, null, AiPendingAction.Status.PENDING,
                now, now.plusHours(1)));
        fx.historyImport = historyImportRepository.save(HistoryImport.builder().id(UUID.randomUUID())
                .userId(fx.user.getId()).status(HistoryImport.PREVIEW).createdAt(now)
                .payload("{\"sources\":[],\"files\":[],\"rows\":0,\"invalid\":0,\"entries\":[]}").build());
        // F-11: an open vote of the group on three films.
        fx.voteId = jdbc.queryForObject("""
                INSERT INTO group_votes (group_id, started_by, created_at, deadline_at, remind_at, seed)
                VALUES (?, ?, now(), now() + interval '2 hours', now() + interval '90 minutes', 7) RETURNING id
                """, Long.class, fx.group.getId(), fx.user.getId());
        for (int i = 0; i < 3; i++) {
            jdbc.update("INSERT INTO group_vote_candidates (vote_id, position, imdb_id, title, source) "
                    + "VALUES (?, ?, ?, ?, 'LIST')", fx.voteId, i, i == 0 ? MOVIE : "tt990000" + i, "Film " + i);
        }
        // F-12: a planned movie night of the group, planned by the owner.
        jdbc.update("DELETE FROM movie_nights");
        fx.nightId = jdbc.queryForObject("""
                INSERT INTO movie_nights (group_id, created_by, created_at, updated_at, starts_at, local_start, time_zone)
                VALUES (?, ?, now(), now(), now() + interval '2 days', '2099-01-01 20:00', 'UTC') RETURNING id
                """, Long.class, fx.group.getId(), fx.user.getId());
        fx.liveSession = UUID.randomUUID();
        jdbc.update("INSERT INTO live_swipe_sessions (id, kind, created_by, partner_id, status, card_count, created_at, "
                + "expires_at) VALUES (?, 'COUPLE', ?, ?, 'ACTIVE', 1, now(), now() + interval '1 hour')",
                fx.liveSession, fx.user.getId(), fx.partner.getId());
        jdbc.update("INSERT INTO live_swipe_cards (session_id, position, imdb_id) VALUES (?, 0, ?)", fx.liveSession, MOVIE);
        jdbc.update("INSERT INTO live_swipe_matches (session_id, imdb_id, matched_at) VALUES (?, ?, now())", fx.liveSession, MOVIE);
        for (User u : List.of(fx.user, fx.partner)) {
            jdbc.update("INSERT INTO live_swipe_participants (session_id, user_id, joined_at) VALUES (?, ?, now())",
                    fx.liveSession, u.getId());
        }
        // F-01: the owner's starter deck with an invite link and one guest who joined through it.
        fx.inviteSession = UUID.randomUUID();
        jdbc.update("INSERT INTO live_swipe_sessions (id, kind, created_by, status, card_count, created_at, expires_at) "
                + "VALUES (?, 'INVITE', ?, 'ACTIVE', 1, now(), now() + interval '1 day')", fx.inviteSession, fx.user.getId());
        jdbc.update("INSERT INTO live_swipe_cards (session_id, position, imdb_id) VALUES (?, 0, ?)", fx.inviteSession, MOVIE);
        jdbc.update("INSERT INTO live_swipe_participants (session_id, user_id, joined_at) VALUES (?, ?, now())",
                fx.inviteSession, fx.user.getId());
        fx.inviteToken = "invite-" + UUID.randomUUID();
        fx.guestToken = "guest-" + UUID.randomUUID();
        fx.inviteId = jdbc.queryForObject("INSERT INTO live_swipe_invites (token_hash, created_by, session_id, created_at, "
                + "expires_at) VALUES (?, ?, ?, now(), now() + interval '1 day') RETURNING id", Long.class,
                sha256(fx.inviteToken), fx.user.getId(), fx.inviteSession);
        Long guestId = jdbc.queryForObject("INSERT INTO live_swipe_guests (invite_id, session_id, display_name, token_hash, "
                + "created_at, expires_at) VALUES (?, ?, 'Guest', ?, now(), now() + interval '1 day') RETURNING id",
                Long.class, fx.inviteId, fx.inviteSession, sha256(fx.guestToken));
        jdbc.update("INSERT INTO live_swipe_participants (session_id, guest_id, joined_at) VALUES (?, ?, now())",
                fx.inviteSession, guestId);
        return fx;
    }

    private static String sha256(String token) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private WatchGroup newGroup(User owner) {
        WatchGroup group = groupRepository.save(WatchGroup.builder().name("Group of " + owner.getDisplayUsername())
                .ownerId(owner.getId()).groupKey(UUID.randomUUID().toString()).build());
        memberRepository.save(WatchGroupMember.builder().groupId(group.getId()).userId(owner.getId()).build());
        return group;
    }

    private User newUser(String role, Role systemRole) {
        int n = SEQ.incrementAndGet();
        return userRepository.save(User.builder()
                .email("acl_" + role + n + "@example.com")
                .displayUsername("acl_" + role + n)
                .password(passwordEncoder.encode(PASSWORD))
                .firstName("Acl").lastName("User")
                .role(systemRole)
                .isVerified(true)
                // Duo plus a Group plan, so plan limits (also 403) never hide an access-control answer.
                .subscriptionPlan(SubscriptionPlan.DUO)
                .groupPlanSlots(10)
                .build());
    }
}
