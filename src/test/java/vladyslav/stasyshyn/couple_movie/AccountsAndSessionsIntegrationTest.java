package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.OAuth2LoginSuccessHandler;
import vladyslav.stasyshyn.couple_movie.entity.AuthToken;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.repository.AuthTokenRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** IMP-04: D-05 (verification, Google linking), D-16 / T-09 (revocation, no JWT in URL), D-20 / T-06 (401 JSON). */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class AccountsAndSessionsIntegrationTest {

    private static final String PASSWORD = "password123";
    private static final String ME = "/api/v1/auth/me";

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
    private MovieSearchService movieSearchService;
    @MockBean
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private AuthTokenRepository authTokenRepository;
    @Autowired
    private OAuth2LoginSuccessHandler oAuth2LoginSuccessHandler;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    // ---- D-05: email verification before password login ----

    @Test
    void unverifiedAccountCannotSignInUntilItConfirmsTheEmail() throws Exception {
        String email = "unverified_login@example.com";
        register(email, "unverifiedlogin");

        login(email, PASSWORD).andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.token").doesNotExist());

        // Resend works and its link verifies the account.
        mockMvc.perform(post("/api/v1/auth/resend-verification").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email)))).andExpect(status().isOk());
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService, atLeastOnce()).sendVerificationEmail(eq(email), link.capture());
        List<String> tokens = link.getAllValues();
        assertThat(tokens).hasSizeGreaterThanOrEqualTo(2);
        mockMvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", tokens.get(tokens.size() - 1))))).andExpect(status().isOk());

        login(email, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void wrongPasswordOnUnverifiedAccountDoesNotRevealVerificationState() throws Exception {
        String email = "unverified_wrongpw@example.com";
        register(email, "unverifiedwrongpw");
        // P5.2: every problem has a code; here it must be the same as for any wrong password, not EMAIL_NOT_VERIFIED.
        login(email, "not-the-password").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    // ---- D-16 / T-09: token revocation ----

    @Test
    void logoutRevokesTheToken() throws Exception {
        String token = verifiedLogin("logout_user@example.com", "logoutuser");
        mockMvc.perform(get(ME).header("Authorization", bearer(token))).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/logout").header("Authorization", bearer(token)))
                .andExpect(status().isOk());

        mockMvc.perform(get(ME).header("Authorization", bearer(token))).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/favorites").header("Authorization", bearer(token)))
                .andExpect(status().isUnauthorized());
        // Signing in again gives a working token.
        String fresh = tokenOf(login("logout_user@example.com", PASSWORD).andExpect(status().isOk()));
        mockMvc.perform(get(ME).header("Authorization", bearer(fresh))).andExpect(status().isOk());
    }

    @Test
    void passwordResetRevokesOldTokens() throws Exception {
        String email = "reset_user@example.com";
        String token = verifiedLogin(email, "resetuser");

        mockMvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email)))).andExpect(status().isOk());
        ArgumentCaptor<String> resetToken = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(eq(email), resetToken.capture());
        mockMvc.perform(post("/api/v1/auth/forgot-password-token").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", resetToken.getValue(), "newPassword", "brandNewPass1"))))
                .andExpect(status().isOk());

        mockMvc.perform(get(ME).header("Authorization", bearer(token))).andExpect(status().isUnauthorized());
        login(email, "brandNewPass1").andExpect(status().isOk());
    }

    @Test
    void passwordChangeRevokesOtherSessionsAndReturnsAFreshToken() throws Exception {
        String email = "change_pw@example.com";
        String oldToken = verifiedLogin(email, "changepw");

        String body = mockMvc.perform(post("/api/v1/auth/update-password").header("Authorization", bearer(oldToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("currentPassword", PASSWORD, "newPassword", "anotherPass9"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String newToken = objectMapper.readTree(body).get("token").asText();

        mockMvc.perform(get(ME).header("Authorization", bearer(oldToken))).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ME).header("Authorization", bearer(newToken))).andExpect(status().isOk());
    }

    @Test
    void tokenWithoutVersionClaimIsRejected() throws Exception {
        verifiedLogin("legacy_token@example.com", "legacytoken");
        String legacy = Jwts.builder()
                .subject("legacy_token@example.com")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret)), Jwts.SIG.HS256)
                .compact();
        mockMvc.perform(get(ME).header("Authorization", bearer(legacy))).andExpect(status().isUnauthorized());
    }

    // ---- D-20 / T-06: 401 problem JSON instead of a redirect ----

    @Test
    void protectedAndUnknownApiPathsAnswer401ProblemNotARedirect() throws Exception {
        for (String path : List.of("/api/v1/favorites", "/api/v1/couple/movies", "/api/v1/does-not-exist")) {
            mockMvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist("Location"))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.message").isNotEmpty());
        }
    }

    // ---- D-05 / D-16: Google sign-in ----

    @Test
    void googleSignInDropsThePasswordOfAPreRegisteredUnverifiedAccount() throws Exception {
        String email = "victim_google@example.com";
        register(email, "attackerprereg"); // attacker registers the victim's email and never verifies it

        String code = googleSignIn(email, true);

        User victim = userRepository.findByEmail(email).orElseThrow();
        assertThat(victim.isVerified()).isTrue();
        assertThat(victim.getPassword()).isNull();
        assertThat(victim.getGoogleId()).isEqualTo("google-" + email);
        // The attacker's password no longer opens the account.
        login(email, PASSWORD).andExpect(status().isUnauthorized());
        // The victim's Google session works.
        String token = exchange(code).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mockMvc.perform(get(ME).header("Authorization", bearer(objectMapper.readTree(token).get("token").asText())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void googleSignInKeepsThePasswordOfAVerifiedAccount() throws Exception {
        String email = "verified_google@example.com";
        verifiedLogin(email, "verifiedgoogle");
        googleSignIn(email, true);
        login(email, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void googleSignInWithUnverifiedGoogleEmailIsRefused() throws Exception {
        String email = "unverified_google@example.com";
        MockHttpServletResponse response = runGoogleHandler(email, false);
        assertThat(response.getRedirectedUrl()).endsWith(OAuth2LoginSuccessHandler.OAUTH_FAILED_PATH);
        assertThat(userRepository.findByEmail(email)).isEmpty();
    }

    @Test
    void oauthCodeIsSingleUseAndTheRedirectCarriesNoJwt() throws Exception {
        String email = "new_google@example.com";
        MockHttpServletResponse response = runGoogleHandler(email, true);
        String url = response.getRedirectedUrl();
        assertThat(url).contains("/oauth2/redirect?code=").doesNotContain("token=");
        String code = UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("code");
        assertThat(code).doesNotContain(".");
        assertThat(userRepository.findByEmail(email).orElseThrow().isVerified()).isTrue();

        exchange(code).andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
        exchange(code).andExpect(status().isBadRequest()).andExpect(jsonPath("$.token").doesNotExist());
        exchange("made-up-code").andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/oauth2/exchange").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void expiredOauthCodeIsRejected() throws Exception {
        String code = googleSignIn("expired_code@example.com", true);
        Long userId = userRepository.findByEmail("expired_code@example.com").orElseThrow().getId();
        AuthToken stored = authTokenRepository.findAll().stream()
                .filter(t -> t.getType() == AuthToken.TokenType.OAUTH_CODE && t.getUser().getId().equals(userId))
                .findFirst().orElseThrow();
        stored.setExpiresAt(LocalDateTime.now().minusSeconds(1));
        authTokenRepository.save(stored);
        exchange(code).andExpect(status().isBadRequest());
    }

    // ---- Pausing and banning ----

    private static final String USERS = "/api/admin/safety/users";

    @Test
    void aPauseEndsSessionsAndRefusesEverySignInUntilItIsUndone() throws Exception {
        String admin = admin("pauseadmin");
        String email = "paused_user@example.com";
        String token = verifiedLogin(email, "pauseduser");
        long id = userRepository.findByEmail(email).orElseThrow().getId();
        String code = googleSignIn(email, true);
        User stale = userRepository.findById(id).orElseThrow();

        act(admin, id, "pause", "{\"days\":7}").andExpect(status().isNoContent());
        // A request that loaded the user before the pause must not undo it when it saves.
        stale.setAvatarUrl("https://img.example/a.png");
        userRepository.save(stale);

        mockMvc.perform(get(ME).header("Authorization", bearer(token))).andExpect(status().isUnauthorized());
        login(email, PASSWORD).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_PAUSED"))
                .andExpect(jsonPath("$.until").isNotEmpty()).andExpect(jsonPath("$.token").doesNotExist());
        login(email, "not-the-password").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        exchange(code).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_PAUSED"));
        assertThat(runGoogleHandler(email, true).getRedirectedUrl()).contains("/login?error=account_paused&until=2")
                .doesNotContain("code=");
        mockMvc.perform(get(USERS).param("query", "PAUSED_user").header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.users[0].id").value(id)).andExpect(jsonPath("$.users[0].status").value("PAUSED"))
                .andExpect(jsonPath("$.users[0].until").isNotEmpty());

        act(admin, id, "restore", "").andExpect(status().isNoContent());
        // Somebody else may hold the old session, so it stays closed; the owner signs in again.
        mockMvc.perform(get(ME).header("Authorization", bearer(token))).andExpect(status().isUnauthorized());
        login(email, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void aPauseEndsByItselfAndABanDoesNot() throws Exception {
        String admin = admin("banadmin");
        String email = "banned_user@example.com";
        verifiedLogin(email, "banneduser");
        long id = userRepository.findByEmail(email).orElseThrow().getId();

        act(admin, id, "pause", "{\"days\":1}").andExpect(status().isNoContent());
        jdbc.update("update users set blocked_until = now() at time zone 'utc' - interval '1 minute' where id = ?", id);
        login(email, PASSWORD).andExpect(status().isOk());
        mockMvc.perform(get(USERS).param("query", String.valueOf(id)).header("Authorization", bearer(admin)))
                .andExpect(jsonPath("$.users[?(@.id == " + id + ")].status").value("ACTIVE"));

        act(admin, id, "ban", "").andExpect(status().isNoContent());
        login(email, PASSWORD).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_BANNED"))
                .andExpect(jsonPath("$.until").doesNotExist());
        assertThat(runGoogleHandler(email, true).getRedirectedUrl()).endsWith("/login?error=account_banned");
    }

    @Test
    void anAdminAccountCannotBePausedOrBanned() throws Exception {
        String admin = admin("safeadmin");
        long id = userRepository.findByEmail("safeadmin@example.com").orElseThrow().getId();
        for (String action : List.of("pause", "ban")) {
            act(admin, id, action, "{}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_ACCOUNT"));
        }
        act(admin, 999_999_999L, "ban", "").andExpect(status().isNotFound());
        act(admin, id, "pause", "{\"days\":0}").andExpect(status().isBadRequest());
        mockMvc.perform(get(ME).header("Authorization", bearer(admin))).andExpect(status().isOk());
    }

    private String admin(String name) throws Exception {
        String token = verifiedLogin(name + "@example.com", name);
        jdbc.update("update users set role = 'ADMIN' where username = ?", name);
        return token;
    }

    private ResultActions act(String token, long id, String action, String body) throws Exception {
        return mockMvc.perform(post(USERS + "/" + id + "/" + action).header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // ---- helpers ----

    private String googleSignIn(String email, boolean emailVerified) throws Exception {
        String url = runGoogleHandler(email, emailVerified).getRedirectedUrl();
        assertThat(url).contains("/oauth2/redirect?code=");
        return UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("code");
    }

    private MockHttpServletResponse runGoogleHandler(String email, boolean emailVerified) throws Exception {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("sub", "google-" + email);
        attributes.put("email", email);
        attributes.put("email_verified", emailVerified);
        attributes.put("given_name", "Google");
        attributes.put("family_name", "Person");
        DefaultOAuth2User principal = new DefaultOAuth2User(
                List.of(new SimpleGrantedAuthority("OAUTH2_USER")), attributes, "sub");
        OAuth2AuthenticationToken authentication =
                new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google");
        MockHttpServletResponse response = new MockHttpServletResponse();
        oAuth2LoginSuccessHandler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication);
        return response;
    }

    private ResultActions exchange(String code) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/oauth2/exchange").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("code", code))));
    }

    private void register(String email, String username) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("firstName", "Test", "lastName", "User", "username", username,
                                "email", email, "password", PASSWORD))))
                .andExpect(status().isOk());
    }

    private String verifiedLogin(String email, String username) throws Exception {
        register(email, username);
        User user = userRepository.findByEmail(email).orElseThrow();
        user.setVerified(true);
        userRepository.save(user);
        return tokenOf(login(email, PASSWORD).andExpect(status().isOk()));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/authenticate").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email, "password", password))));
    }

    private String tokenOf(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).get("token").asText();
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
