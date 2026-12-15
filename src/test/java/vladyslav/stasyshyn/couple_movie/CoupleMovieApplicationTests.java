package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.result.MockMvcResultHandlers;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.dto.AuthenticationRequest;
import vladyslav.stasyshyn.couple_movie.dto.RegisterRequest;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.util.Objects;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "DATASOURCE_URL=jdbc:postgresql://localhost:5433/couple_movie_test",
        "DATASOURCE_USERNAME=test",
        "DATASOURCE_PASSWORD=test",
        "MAIL_USERNAME=test",
        "MAIL_PASSWORD=test",
        "GOOGLE_CLIENT_ID=test",
        "GOOGLE_CLIENT_SECRET=test",
        "JWT_SECRET=1234567890123456789012345678901212345678901234567890123456789012",
        "JWT_EXPIRATION_MS=604800000",
        "OMDB_API_KEY=testApiKey",
        "OMDB_URL=http://www.omdbapi.com/",
        "TMDB_API_KEY=testApiKey",
        "AI_API_KEY=testApiKey"
})
@Testcontainers
@AutoConfigureMockMvc
class CoupleMovieApplicationTests {

    @MockBean
    private MovieSearchService movieSearchService;

    @MockBean
    private OmdbService omdbService;

    @MockBean
    private EmailService emailService;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void setUpMovies() {
        if (movieRepository.findById("tt1375666").isEmpty()) {
            movieRepository.save(Movie.builder()
                    .imdbId("tt1375666")
                    .title("Inception")
                    .build());
        }
        if (movieRepository.findById("tt0816692").isEmpty()) {
            movieRepository.save(Movie.builder()
                    .imdbId("tt0816692")
                    .title("Interstellar")
                    .build());
        }
    }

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
        // Testcontainers Postgres has no TLS; the production default is sslmode=require (IMP-11).
        registry.add("spring.datasource.hikari.data-source-properties.sslmode", () -> "disable");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void contextLoads() {
        Assertions.assertTrue(postgres.isRunning());
    }

    @Test
    void testAuthenticationController() throws Exception {
        String email = "auth_test@example.com";
        String password = "password123";
        RegisterRequest registerRequest = RegisterRequest.builder()
                .firstName("Auth")
                .lastName("Test")
                .username("authtest")
                .email(email)
                .password(password)
                .build();

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(Objects
                                .requireNonNull(objectMapper.writeValueAsString(registerRequest))))
                .andExpect(status().isOk());

        markVerified(email);
        AuthenticationRequest authRequest = new AuthenticationRequest(email, password);
        MvcResult authResult = mockMvc.perform(post("/api/v1/auth/authenticate")
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects
                                .requireNonNull(objectMapper.writeValueAsString(authRequest))))
                .andExpect(status().isOk())
                .andReturn();

        String responseStr = authResult.getResponse().getContentAsString();
        String token = objectMapper.readTree(responseStr).get("token").asText();
        Assertions.assertNotNull(token);
        Assertions.assertFalse(token.isEmpty());
    }

    @Test
    void testMovieController() throws Exception {
        mockMvc.perform(get("/api/v1/movies/search")
                        .param("title", "Inception"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/movies/tt1375666"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/movies/advanced-search")
                        .param("query", "Inception"))
                .andExpect(status().isOk());
    }

    @Test
    void testCoupleController() throws Exception {
        String tokenA = createAndAuthenticateUser("user1@example.com", "passwordA", "user1");
        String tokenB = createAndAuthenticateUser("user2@example.com", "passwordB", "user2");

        MvcResult inviteResult = mockMvc.perform(post("/api/v1/couple/invite")
                        .header("Authorization", "Bearer " + tokenA)
                        .param("username", "user2"))
                .andExpect(status().isOk())
                .andReturn();

        String inviteResponse = inviteResult.getResponse().getContentAsString();
        long requestId = objectMapper.readTree(inviteResponse).get("id").asLong();

        mockMvc.perform(get("/api/v1/couple/invites")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/couple/accept/" + requestId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/couple/partner")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/couple/movies")
                        .header("Authorization", "Bearer " + tokenA))
                .andDo(MockMvcResultHandlers.print())
                .andExpect(status().isOk());
    }

    @Test
    void testCoupleRejection() throws Exception {
        String tokenC = createAndAuthenticateUser("userC@example.com", "passwordC", "userC");
        String tokenD = createAndAuthenticateUser("userD@example.com", "passwordD", "userD");

        MvcResult inviteResult = mockMvc.perform(post("/api/v1/couple/invite")
                        .header("Authorization", "Bearer " + tokenC)
                        .param("username", "userD"))
                .andExpect(status().isOk())
                .andReturn();

        String inviteResponse = inviteResult.getResponse().getContentAsString();
        long requestId = objectMapper.readTree(inviteResponse).get("id").asLong();

        mockMvc.perform(post("/api/v1/couple/reject/" + requestId)
                        .header("Authorization", "Bearer " + tokenD))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/couple/partner")
                        .header("Authorization", "Bearer " + tokenC))
                .andExpect(status().isNotFound());
    }

    @Test
    void testFavoritesFlow() throws Exception {
        String token = createAndAuthenticateUser("fav_tester@example.com", "password123", "favtester");

        mockMvc.perform(post("/api/v1/favorites")
                        .header("Authorization", "Bearer " + token)
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects.requireNonNull("{\"imdb_id\": \"tt1375666\"}")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/favorites")
                        .header("Authorization", "Bearer " + token)
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects.requireNonNull("{\"imdb_id\": \"tt1375666\"}")))
                // IMP-05 (T-15): adding the same favourite twice is a conflict.
                .andExpect(status().isConflict());

        mockMvc.perform(patch("/api/v1/favorites/tt1375666")
                        .header("Authorization", "Bearer " + token)
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects.requireNonNull(
                                "{\"watch_status\": \"WATCHED\", \"user_rating\": 4.5}")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/favorites")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/favorites/tt1375666")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void testCoupleSharedMoviesFlow() throws Exception {
        String tokenA = createAndAuthenticateUser("couple_test_A@example.com", "passwordA", "coupleA");
        String tokenB = createAndAuthenticateUser("couple_test_B@example.com", "passwordB", "coupleB");

        MvcResult inviteResult = mockMvc.perform(post("/api/v1/couple/invite")
                        .header("Authorization", "Bearer " + tokenA)
                        .param("username", "coupleB"))
                .andExpect(status().isOk())
                .andReturn();
        long requestId = objectMapper.readTree(inviteResult.getResponse().getContentAsString()).get("id")
                .asLong();
        mockMvc.perform(post("/api/v1/couple/accept/" + requestId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/couple/movies")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects.requireNonNull("{\"imdb_id\": \"tt0816692\"}")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/couple/movies")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects.requireNonNull("{\"imdb_id\": \"tt0816692\"}")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/couple/movies")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/couple/movies/tt0816692")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects.requireNonNull("{\"watch_status\": \"WATCHLIST\"}")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/couple/movies/tt0816692/rate")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects.requireNonNull("{\"rating\": 4.0}")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/couple/movies/stats")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/couple/movies/tt0816692")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());
    }

    private void markVerified(String email) {
        var user = userRepository.findByEmail(email.toLowerCase()).orElseThrow();
        user.setVerified(true);
        userRepository.save(user);
    }

    private String createAndAuthenticateUser(String email, String password, String username) throws Exception {
        RegisterRequest registerRequest = RegisterRequest.builder()
                .firstName("Test")
                .lastName("User")
                .username(username)
                .email(email)
                .password(password)
                .build();

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects
                                .requireNonNull(objectMapper.writeValueAsString(registerRequest))))
                .andExpect(status().isOk());

        // Register answers neutrally without a token (IMP-03); sign in to get one.
        markVerified(email);
        MvcResult authResult = mockMvc.perform(post("/api/v1/auth/authenticate")
                        .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                        .content(Objects.requireNonNull(objectMapper.writeValueAsString(
                                new AuthenticationRequest(email, password)))))
                .andExpect(status().isOk())
                .andReturn();

        String responseStr = authResult.getResponse().getContentAsString();
        String token = objectMapper.readTree(responseStr).get("token").asText();
        Assertions.assertNotNull(token);
        Assertions.assertFalse(token.isEmpty());
        return token;
    }

    @Test
    void testWatchGroupAddMovie() throws Exception {
        String token = createAndAuthenticateUser("pro_user@example.com", "password", "prouser");
        User userObj = userRepository.findByEmail("pro_user@example.com").orElseThrow();
        userObj.setSubscriptionPlan(SubscriptionPlan.PRO);
        userRepository.save(userObj);

        MvcResult groupResult = mockMvc.perform(post("/api/v1/group-watch")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Test Group\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String groupResponse = groupResult.getResponse().getContentAsString();
        String groupKey = objectMapper.readTree(groupResponse).get("groupKey").asText();

        mockMvc.perform(post("/api/v1/group-watch/" + groupKey + "/movies")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imdb_id\": \"tt7767422\"}"))
                .andDo(MockMvcResultHandlers.print())
                .andExpect(status().isOk());
    }
}
