package vladyslav.stasyshyn.couple_movie.loadtest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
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
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** IMP-17: with the flag off (the default, and production) the endpoints do not exist and nobody skips a limit. */
@SpringBootTest(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.forwarded-hops=1",
        "app.rate-limit.policies.search-ip[0].capacity=2",
        "app.rate-limit.policies.search-ip[0].period=1h"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class LoadTestDisabledIntegrationTest {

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
    private UserRepository userRepository;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private ApplicationContext context;

    @Test
    void endpointsAreAbsentEvenForAnAdmin() throws Exception {
        assertThat(context.getBeanNamesForType(LoadTestSeedService.class)).isEmpty();
        String admin = jwtService.generateToken(save("admin_off@example.com", Role.ADMIN));
        mockMvc.perform(post("/api/admin/loadtest/seed").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"users\":2,\"password\":\"loadtest-only-password\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/admin/loadtest/tokens").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/admin/loadtest/users").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
        // Non-admins are stopped before routing either way.
        String user = jwtService.generateToken(save("user_off@example.com", Role.USER));
        mockMvc.perform(post("/api/admin/loadtest/tokens").header("Authorization", "Bearer " + user))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/loadtest/tokens")).andExpect(status().isUnauthorized());
    }

    @Test
    void loadTestUsersAreLimitedPerIpLikeEveryoneElse() throws Exception {
        String token = jwtService.generateToken(save("loadtest+050@example.invalid", Role.USER));
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get("/api/v1/movies/autocomplete").param("query", "ma").header("X-Forwarded-For", "203.0.113.20")
                    .header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/v1/movies/autocomplete").param("query", "ma").header("X-Forwarded-For", "203.0.113.20")
                .header("Authorization", "Bearer " + token)).andExpect(status().isTooManyRequests());
    }

    private User save(String email, Role role) {
        return userRepository.save(User.builder().email(email).password("x").firstName("T").lastName("U").role(role)
                .isVerified(true).build());
    }
}
