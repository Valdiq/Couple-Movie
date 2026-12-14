package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stripe.net.Webhook;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.dto.RegisterRequest;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** IMP-02: D-01 (admin endpoint), D-02 (JWT fallback key), D-03 (Stripe fallback secrets). */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class SecurityHardeningIntegrationTest {

    private static final String BACKFILL = "/api/admin/ai/backfill-vectors";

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
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;

    @Test
    void anonymousCallerGets401OnAdminEndpoint() throws Exception {
        mockMvc.perform(post(BACKFILL)).andExpect(status().isUnauthorized());
    }

    @Test
    void regularUserGets403OnAdminEndpoint() throws Exception {
        String token = register("plain_user@example.com", "plainuser");
        mockMvc.perform(post(BACKFILL).header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminPassesTheSecurityRule() throws Exception {
        String token = register("admin_user@example.com", "adminuser");
        User admin = userRepository.findByEmail("admin_user@example.com").orElseThrow();
        admin.setRole(Role.ADMIN);
        userRepository.save(admin);
        // AI is off in the test profile, so the controller is absent; any status other than 401/403
        // proves the security rule let the admin through (the global handler answers 404).
        int status = mockMvc.perform(post(BACKFILL).header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus();
        assertThat(status).isNotIn(401, 403);
    }

    @Test
    void tokenSignedWithOldPublicFallbackKeyIsRejected() throws Exception {
        String realToken = register("jwt_victim@example.com", "jwtvictim");
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + realToken))
                .andExpect(status().isOk());

        String forged = Jwts.builder()
                .setSubject("jwt_victim@example.com")
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(
                        vladyslav.stasyshyn.couple_movie.config.JwtServiceSecretTest.PUBLISHED_FALLBACK_KEY)),
                        SignatureAlgorithm.HS256)
                .compact();
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void webhookIsDisabledAndCannotGrantProWhenStripeIsNotConfigured() throws Exception {
        register("webhook_target@example.com", "webhooktarget");
        User target = userRepository.findByEmail("webhook_target@example.com").orElseThrow();

        String payload = """
                {"id":"evt_forged","object":"event","type":"checkout.session.completed",
                 "data":{"object":{"id":"cs_forged","object":"checkout.session","customer":"cus_x",
                 "subscription":"sub_x","metadata":{"userId":"%d"}}}}""".formatted(target.getId());
        long ts = System.currentTimeMillis() / 1000;
        String sig = Webhook.Util.computeHmacSha256("whsec_mock", ts + "." + payload);

        mockMvc.perform(post("/api/webhook/stripe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Stripe-Signature", "t=" + ts + ",v1=" + sig)
                        .content(payload))
                .andExpect(status().isServiceUnavailable());

        assertThat(userRepository.findById(target.getId()).orElseThrow().getSubscriptionPlan())
                .isNotEqualTo(SubscriptionPlan.PRO);
    }

    @Test
    void checkoutAndPortalAreDisabledWhenStripeIsNotConfigured() throws Exception {
        String token = register("checkout_user@example.com", "checkoutuser");
        mockMvc.perform(post("/api/v1/subscription/checkout").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable());
        mockMvc.perform(post("/api/v1/subscription/portal").header("Authorization", "Bearer " + token))
                .andExpect(status().isServiceUnavailable());
    }

    private void markVerified(String email) {
        User user = userRepository.findByEmail(email).orElseThrow();
        user.setVerified(true);
        userRepository.save(user);
    }

    private String register(String email, String username) throws Exception {
        RegisterRequest request = RegisterRequest.builder()
                .firstName("Test").lastName("User").username(username)
                .email(email).password("password123").build();
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        // Register no longer returns a token (IMP-03, no enumeration); sign in instead.
        markVerified(email);
        String body = mockMvc.perform(post("/api/v1/auth/authenticate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }
}
