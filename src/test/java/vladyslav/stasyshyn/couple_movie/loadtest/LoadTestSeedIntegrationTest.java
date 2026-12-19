package vladyslav.stasyshyn.couple_movie.loadtest;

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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-17: the staging load-test seeding endpoints with the flag on: access control (anonymous, user, admin), input
 * checks, idempotent seeding, working tokens, the per-IP limit exemption for load-test users only, and a cleanup
 * that removes load-test users with their data and never touches real users.
 */
@SpringBootTest(properties = {
        "app.loadtest.seed-enabled=true",
        "app.rate-limit.enabled=true",
        "app.rate-limit.forwarded-hops=1",
        "app.rate-limit.policies.search-ip[0].capacity=2",
        "app.rate-limit.policies.search-ip[0].period=1h"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class LoadTestSeedIntegrationTest {

    private static final String PASSWORD = "loadtest-only-password";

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
    @Autowired
    private JwtService jwtService;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbc;

    private String adminToken;
    private String userToken;
    private User realUser;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from user_favorites");
        jdbc.update("delete from watch_group_members");
        jdbc.update("delete from watch_groups");
        jdbc.update("update users set partner_id = null");
        jdbc.update("delete from users");
        for (int i = 1; i <= 3; i++) {
            jdbc.update("insert into movies (imdb_id, title, imdb_rating, director, plot, genre, writer) "
                    + "values (?, ?, 7.5, 'D', 'P', 'Drama', 'W') on conflict do nothing", "tt000000" + i, "Film " + i);
        }
        adminToken = jwtService.generateToken(save("admin_lt@example.com", Role.ADMIN));
        realUser = save("loadtest+001@example.com", Role.USER); // looks similar, but is a real address
        userToken = jwtService.generateToken(realUser);
    }

    @Test
    void everyEndpointNeedsAnAdmin() throws Exception {
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{
                post("/api/admin/loadtest/seed"), post("/api/admin/loadtest/tokens"), delete("/api/admin/loadtest/users")}) {
            mockMvc.perform(json(request, seedBody(4))).andExpect(status().isUnauthorized());
        }
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{
                post("/api/admin/loadtest/seed"), post("/api/admin/loadtest/tokens"), delete("/api/admin/loadtest/users")}) {
            mockMvc.perform(json(request, seedBody(4)).header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isForbidden());
        }
        assertThat(loadTestUsers()).isZero();
    }

    @Test
    void rejectsBadInput() throws Exception {
        for (Map<String, Object> body : new Map[]{seedBody(3), seedBody(0), seedBody(202),
                Map.of("users", 4, "password", "short"), Map.of("users", 4, "groups", 2, "groupSize", 3, "password", PASSWORD),
                Map.of("users", 4, "groups", 1, "groupSize", 11, "password", PASSWORD)}) {
            mockMvc.perform(admin(post("/api/admin/loadtest/seed"), body)).andExpect(status().isBadRequest());
        }
        assertThat(loadTestUsers()).isZero();
    }

    @Test
    void seedIsIdempotentAndBuildsCouplesGroupsAndFavourites() throws Exception {
        Map<String, Object> body = new HashMap<>(seedBody(8));
        body.put("groups", 1);
        body.put("groupSize", 4);
        mockMvc.perform(admin(post("/api/admin/loadtest/seed"), body)).andExpect(status().isOk());
        JsonNode result = read(mockMvc.perform(admin(post("/api/admin/loadtest/seed"), body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(result.get("users").asInt()).isEqualTo(8);
        assertThat(result.get("couples").asInt()).isEqualTo(4);

        assertThat(loadTestUsers()).isEqualTo(8);
        User one = userRepository.findByEmail("loadtest+001@example.invalid").orElseThrow();
        User two = userRepository.findByEmail("loadtest+002@example.invalid").orElseThrow();
        assertThat(one.getPartnerId()).isEqualTo(two.getId());
        assertThat(two.getPartnerId()).isEqualTo(one.getId());
        assertThat(one.isVerified()).isTrue();
        assertThat(one.getRole()).isEqualTo(Role.USER);
        assertThat(passwordEncoder.matches(PASSWORD, one.getPassword())).isTrue();
        assertThat(one.getGroupPlanSlots()).isEqualTo(6);
        assertThat(jdbc.queryForObject("select count(*) from watch_groups", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from watch_group_members", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from user_favorites where user_id = ?", Integer.class, one.getId()))
                .isEqualTo(3);
    }

    @Test
    void tokensSignInEveryLoadTestUserAndSkipOnlyTheirPerIpLimits() throws Exception {
        mockMvc.perform(admin(post("/api/admin/loadtest/seed"), seedBody(4))).andExpect(status().isOk());
        JsonNode tokens = read(mockMvc.perform(post("/api/admin/loadtest/tokens").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(tokens.get("users")).hasSize(4);
        assertThat(tokens.get("films")).hasSize(3);
        JsonNode first = tokens.get("users").get(0);
        assertThat(first.get("n").asInt()).isEqualTo(1);
        assertThat(first.get("partnerId").asLong()).isEqualTo(tokens.get("users").get(1).get("id").asLong());
        String loadToken = first.get("token").asText();
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + loadToken)).andExpect(status().isOk());

        // One shared address (the runner): the load-test user is never limited per IP; a real user still is.
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/v1/movies/autocomplete").param("query", "ma").header("X-Forwarded-For", "203.0.113.7")
                    .header("Authorization", "Bearer " + loadToken)).andExpect(status().isOk());
        }
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get("/api/v1/movies/autocomplete").param("query", "ma").header("X-Forwarded-For", "203.0.113.8")
                    .header("Authorization", "Bearer " + userToken)).andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/v1/movies/autocomplete").param("query", "ma").header("X-Forwarded-For", "203.0.113.8")
                .header("Authorization", "Bearer " + userToken)).andExpect(status().isTooManyRequests());
    }

    @Test
    void cleanupRemovesLoadTestUsersWithTheirDataAndKeepsRealUsers() throws Exception {
        Map<String, Object> body = new HashMap<>(seedBody(6));
        body.put("groups", 1);
        body.put("groupSize", 3);
        mockMvc.perform(admin(post("/api/admin/loadtest/seed"), body)).andExpect(status().isOk());
        User one = userRepository.findByEmail("loadtest+001@example.invalid").orElseThrow();
        jdbc.update("insert into couple_movies (couple_key, imdb_id, user1_id, user2_id, created_at) values (?, 'tt0000001', ?, ?, now())",
                one.getId() + ":" + one.getPartnerId(), one.getId(), one.getPartnerId());
        jdbc.update("insert into user_favorites (user_id, imdb_id, created_at) values (?, 'tt0000002', now())", realUser.getId());

        JsonNode result = read(mockMvc.perform(delete("/api/admin/loadtest/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(result.get("users").asInt()).isEqualTo(6);
        assertThat(loadTestUsers()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from couple_movies", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from watch_groups", Integer.class)).isZero();
        assertThat(userRepository.findById(realUser.getId())).isPresent();
        assertThat(jdbc.queryForObject("select count(*) from user_favorites", Integer.class)).isEqualTo(1);
        // Nothing left: a second cleanup is a no-op.
        mockMvc.perform(delete("/api/admin/loadtest/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    private User save(String email, Role role) {
        return userRepository.save(User.builder().email(email).password(passwordEncoder.encode("password123"))
                .firstName("T").lastName("U").role(role).isVerified(true).build());
    }

    private int loadTestUsers() {
        return jdbc.queryForObject("select count(*) from users where email like 'loadtest+%@example.invalid'", Integer.class);
    }

    private static Map<String, Object> seedBody(int users) {
        return Map.of("users", users, "groups", 0, "password", PASSWORD);
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return json(request, body).header("Authorization", "Bearer " + adminToken);
    }

    private JsonNode read(String body) throws Exception {
        return objectMapper.readTree(body);
    }
}
