package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.client.ResourceAccessException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** IMP-03: D-04/T-04 (DTOs), D-06/T-07/T-08 (RFC 7807, no internals), D-10/T-12 (no enumeration), D-22/T-10 (avatar, email case). */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class DataExposureAndErrorsIntegrationTest {

    private static final String PASSWORD = "password123";
    private static final String[] PRIVATE_FIELDS =
            {"password", "googleId", "stripeCustomerId", "stripeSubscriptionId", "email", "authorities", "receiverEmail"};

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"));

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
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;

    // ---- D-04 / T-04: couple endpoints return DTOs ----

    @Test
    void coupleEndpointsNeverExposePrivateFieldsOfTheOtherUser() throws Exception {
        String alice = registerAndLogin("alice_dto@example.com", "alicedto");
        String bob = registerAndLogin("bob_dto@example.com", "bobdto");
        for (String email : new String[]{"alice_dto@example.com", "bob_dto@example.com"}) {
            User u = userRepository.findByEmail(email).orElseThrow();
            u.setGoogleId("google-sub-123");
            u.setStripeCustomerId("cus_fake123");
            u.setStripeSubscriptionId("sub_fake123");
            userRepository.save(u);
        }

        String invite = mockMvc.perform(post("/api/v1/couple/invite").param("username", "bobdto").header("Authorization", bearer(alice)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertNoPrivateData(invite);
        long requestId = objectMapper.readTree(invite).get("id").asLong();

        String invites = mockMvc.perform(get("/api/v1/couple/invites").header("Authorization", bearer(bob)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sender.username").value("alicedto"))
                .andExpect(jsonPath("$[0].sender.firstName").value("Test"))
                .andReturn().getResponse().getContentAsString();
        assertNoPrivateData(invites);

        mockMvc.perform(post("/api/v1/couple/accept/" + requestId).header("Authorization", bearer(bob)))
                .andExpect(status().isOk());

        String partner = mockMvc.perform(get("/api/v1/couple/partner").header("Authorization", bearer(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("bobdto"))
                .andReturn().getResponse().getContentAsString();
        assertNoPrivateData(partner);
        assertThat(partner).doesNotContain("$2a$").doesNotContain("cus_fake").doesNotContain("google-sub");

        // T-08: state conflicts are 409 problems, not 400.
        String carol = registerAndLogin("carol_dto@example.com", "caroldto");
        expectProblem(mockMvc.perform(post("/api/v1/couple/invite").param("username", "bobdto").header("Authorization", bearer(carol))), 409);
        // Unknown invite id and someone else's invite: 404 without detail on who it belongs to.
        expectProblem(mockMvc.perform(post("/api/v1/couple/accept/999999").header("Authorization", bearer(carol))), 404);
        expectProblem(mockMvc.perform(post("/api/v1/couple/accept/" + requestId).header("Authorization", bearer(carol))), 404);
    }

    @Test
    void partnerIsNotFoundWhenThereIsNone() throws Exception {
        String solo = registerAndLogin("solo_dto@example.com", "solodto");
        mockMvc.perform(get("/api/v1/couple/partner").header("Authorization", bearer(solo)))
                .andExpect(status().isNotFound());
    }

    // ---- D-06 / T-08: RFC 7807 problems with correct codes and no internals ----

    @Test
    void groupNonMemberGets403AndUnknownGroupGets404() throws Exception {
        String owner = registerAndLogin("group_owner@example.com", "groupowner");
        User ownerUser = userRepository.findByEmail("group_owner@example.com").orElseThrow();
        ownerUser.setGroupPlanSlots(6); // IMP-14: only Group plan hosts create groups
        userRepository.save(ownerUser);
        String group = mockMvc.perform(post("/api/v1/group-watch").header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Film night\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertNoPrivateData(group);
        String groupKey = objectMapper.readTree(group).get("groupKey").asText();

        String stranger = registerAndLogin("group_stranger@example.com", "groupstranger");
        assertCode(expectProblem(mockMvc.perform(get("/api/v1/group-watch/" + groupKey).header("Authorization", bearer(stranger))), 403), "FORBIDDEN");
        assertCode(expectProblem(mockMvc.perform(get("/api/v1/group-watch/nope-key").header("Authorization", bearer(stranger))), 404), "NOT_FOUND");
        assertCode(expectProblem(mockMvc.perform(get("/api/v1/group-watch/nope-key")), 401), "UNAUTHORIZED");
    }

    @Test
    void malformedJsonIs400WithoutParserDetails() throws Exception {
        String body = expectProblem(mockMvc.perform(post("/api/v1/auth/authenticate")
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\": ")), 400);
        assertThat(body).doesNotContainIgnoringCase("jackson").doesNotContain("JSON parse").doesNotContain("vladyslav.");
        assertCode(body, "BAD_REQUEST");
    }

    @Test
    void wrongTypeInPathIs400WithoutClassNames() throws Exception {
        String token = registerAndLogin("type_user@example.com", "typeuser");
        String body = expectProblem(mockMvc.perform(post("/api/v1/couple/accept/not-a-number").header("Authorization", bearer(token))), 400);
        assertThat(body).doesNotContain("java.lang").doesNotContain("NumberFormatException");
    }

    @Test
    void validationErrorIs400WithFieldMessages() throws Exception {
        String body = expectProblem(mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"firstName\":\"Val\",\"lastName\":\"Id\",\"username\":\"validuser\",\"email\":\"not-an-email\",\"password\":\"password123\"}")), 400);
        assertThat(objectMapper.readTree(body).at("/errors/email").asText()).isEqualTo("Email must be valid");
        assertCode(body, "VALIDATION_FAILED");
    }

    /** P5.2: a specific error keeps its English detail and adds a specific, stable code. */
    @Test
    void takenUsernameHasASpecificCode() throws Exception {
        register("taken_a@example.com", "takenname").andExpect(status().isOk());
        String body = expectProblem(register("taken_b@example.com", "takenname"), 409);
        assertCode(body, "USERNAME_TAKEN");
        assertThat(objectMapper.readTree(body).get("detail").asText()).isEqualTo("Username is already taken");
    }

    @Test
    void badCredentialsAre401() throws Exception {
        registerAndLogin("creds_user@example.com", "credsuser");
        String body = expectProblem(mockMvc.perform(post("/api/v1/auth/authenticate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"creds_user@example.com\",\"password\":\"wrong-password\"}")), 401);
        assertThat(objectMapper.readTree(body).get("detail").asText()).isEqualTo("Invalid email or password");
        assertCode(body, "INVALID_CREDENTIALS");
    }

    @Test
    void unexpectedErrorIs500WithGenericMessageOnly() throws Exception {
        given(movieSearchService.getMovieDetails(anyString(), any()))
                .willThrow(new RuntimeException("ERROR: select * from users where email='x' jdbc:postgresql://db:5432"));
        String body = expectProblem(mockMvc.perform(get("/api/v1/movies/tt0000001")), 500);
        assertThat(body).doesNotContainIgnoringCase("select").doesNotContain("jdbc").doesNotContain("RuntimeException")
                .doesNotContain("at vladyslav");
        assertCode(body, "INTERNAL_ERROR");
    }

    @Test
    void upstreamFailureIs503WithoutTheUpstreamUrl() throws Exception {
        given(omdbService.searchMovies(anyString()))
                .willThrow(new ResourceAccessException("I/O error on GET request for \"https://www.omdbapi.com/?apikey=k&s=x\""));
        String body = expectProblem(mockMvc.perform(get("/api/v1/movies/search").param("title", "x")), 503);
        assertThat(body).doesNotContain("omdbapi").doesNotContain("apikey");
        assertCode(body, "UPSTREAM_UNAVAILABLE");
    }

    @Test
    void oauthFailureRedirectsWithAGenericCodeAndNoStackTrace() throws Exception {
        MvcResult result = mockMvc.perform(get("/login/oauth2/code/google").param("code", "x").param("state", "y"))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).endsWith("/login?error=oauth_failed");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("at org.").doesNotContain("Exception");
    }

    // ---- D-10 / T-12: no account enumeration ----

    @Test
    void forgotPasswordAnswersTheSameForKnownAndUnknownEmails() throws Exception {
        registerAndLogin("known_fp@example.com", "knownfp");
        String known = neutralPost("/api/v1/auth/forgot-password", "known_fp@example.com");
        String unknown = neutralPost("/api/v1/auth/forgot-password", "nobody_fp@example.com");
        assertThat(unknown).isEqualTo(known);
        verify(emailService).sendPasswordResetEmail(eq("known_fp@example.com"), anyString());
        verify(emailService, never()).sendPasswordResetEmail(eq("nobody_fp@example.com"), anyString());
    }

    @Test
    void resendVerificationAnswersTheSameForUnknownVerifiedAndUnverified() throws Exception {
        registerAndLogin("unverified_rv@example.com", "unverifiedrv");
        registerAndLogin("verified_rv@example.com", "verifiedrv");
        User verified = userRepository.findByEmail("verified_rv@example.com").orElseThrow();
        verified.setVerified(true);
        userRepository.save(verified);

        String a = neutralPost("/api/v1/auth/resend-verification", "unverified_rv@example.com");
        String b = neutralPost("/api/v1/auth/resend-verification", "verified_rv@example.com");
        String c = neutralPost("/api/v1/auth/resend-verification", "nobody_rv@example.com");
        assertThat(b).isEqualTo(a);
        assertThat(c).isEqualTo(a);
    }

    @Test
    void registerWithAKnownEmailLooksLikeSuccessAndCreatesNoSecondAccount() throws Exception {
        String first = register("dup_reg@example.com", "dupreg1").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String second = register("DUP_REG@example.com", "dupreg2").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(second).isEqualTo(first).doesNotContain("token");
        assertThat(userRepository.findByDisplayUsername("dupreg2")).isEmpty();
        verify(emailService).sendAccountExistsEmail("dup_reg@example.com");
        // Usernames are public, so a taken one is still a 409.
        expectProblem(register("other_reg@example.com", "dupreg1"), 409);
    }

    // ---- D-22: email case ----

    @Test
    void emailsAreStoredLowerCaseAndMatchedCaseInsensitively() throws Exception {
        register("Mixed.Case@Example.COM", "mixedcase").andExpect(status().isOk());
        assertThat(userRepository.findByEmail("mixed.case@example.com")).isPresent();
        markVerified("mixed.case@example.com");
        mockMvc.perform(post("/api/v1/auth/authenticate").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "MIXED.case@example.com", "password", PASSWORD))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
        neutralPost("/api/v1/auth/forgot-password", "  MIXED.CASE@EXAMPLE.COM ");
        verify(emailService).sendPasswordResetEmail(eq("mixed.case@example.com"), anyString());
    }

    // ---- D-22 / T-10: avatar_url ----

    @Test
    void avatarUrlAcceptsOnlyHttpsOrSmallInlineImages() throws Exception {
        String token = registerAndLogin("avatar_user@example.com", "avataruser");
        String[] rejected = {
                "javascript:alert(1)",
                "http://example.com/a.png",
                "data:text/html;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==",
                "data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=",
                "data:image/png;base64," + "A".repeat(200_000),
                "https://example.com/" + "a".repeat(2100),
                "https:///no-host.png",
        };
        for (String value : rejected) {
            expectProblem(updateAvatar(token, value), 400);
        }
        assertThat(userRepository.findByEmail("avatar_user@example.com").orElseThrow().getAvatarUrl()).isNull();

        updateAvatar(token, "https://lh3.googleusercontent.com/a/photo.jpg").andExpect(status().isOk())
                .andExpect(jsonPath("$.avatar_url").value("https://lh3.googleusercontent.com/a/photo.jpg"));
        updateAvatar(token, "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQ==").andExpect(status().isOk());
        updateAvatar(token, "").andExpect(status().isOk()).andExpect(jsonPath("$.avatar_url").doesNotExist());
    }

    // ---- helpers ----

    private ResultActions updateAvatar(String token, String value) throws Exception {
        return mockMvc.perform(put("/api/v1/auth/me").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("avatar_url", value))));
    }

    private String neutralPost(String path, String email) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void assertCode(String problem, String code) throws Exception {
        assertThat(objectMapper.readTree(problem).get("code").asText()).isEqualTo(code);
    }

    private String expectProblem(ResultActions actions, int status) throws Exception {
        String body = actions.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.detail").isNotEmpty())
                // P5.2: every problem carries a stable code that the frontend translates.
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("\"trace\"").doesNotContain("Exception:");
        return body;
    }

    private void assertNoPrivateData(String json) throws Exception {
        assertNoPrivateData(objectMapper.readTree(json));
    }

    private void assertNoPrivateData(JsonNode node) {
        if (node.isObject()) {
            for (String field : PRIVATE_FIELDS) {
                assertThat(node.has(field)).as("field %s in %s", field, node).isFalse();
            }
            node.fields().forEachRemaining(e -> assertNoPrivateData(e.getValue()));
        } else if (node.isArray()) {
            node.forEach(this::assertNoPrivateData);
        }
    }

    private ResultActions register(String email, String username) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("firstName", "Test", "lastName", "User", "username", username,
                        "email", email, "password", PASSWORD))));
    }

    private String registerAndLogin(String email, String username) throws Exception {
        register(email, username).andExpect(status().isOk());
        markVerified(email);
        String body = mockMvc.perform(post("/api/v1/auth/authenticate").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private void markVerified(String email) {
        User user = userRepository.findByEmail(email).orElseThrow();
        user.setVerified(true);
        userRepository.save(user);
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
