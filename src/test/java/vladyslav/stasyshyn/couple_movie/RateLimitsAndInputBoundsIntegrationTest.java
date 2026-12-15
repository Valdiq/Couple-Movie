package vladyslav.stasyshyn.couple_movie;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-05: rate limits (D-07, T-05, P-09) and input bounds (D-09, T-11, D-19, T-13, D-21, T-14, T-15).
 * Every request carries its own X-Forwarded-For client address unless a test shares one on purpose.
 */
@SpringBootTest(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.forwarded-hops=1",
        "app.rate-limit.policies.login-ip[0].capacity=3",
        "app.rate-limit.policies.login-ip[0].period=1m",
        "app.rate-limit.policies.login-account[0].capacity=4",
        "app.rate-limit.policies.login-account[0].period=1m",
        "app.rate-limit.policies.search-ip[0].capacity=5",
        "app.rate-limit.policies.search-ip[0].period=1m",
        "app.rate-limit.policies.ai-chat-user[0].capacity=2",
        "app.rate-limit.policies.ai-chat-user[0].period=1d",
        "app.max-request-body=64KB"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class RateLimitsAndInputBoundsIntegrationTest {

    private static final String PASSWORD = "password123";
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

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
    private MovieRepository movieRepository;

    // ---- rate limits ----

    @Test
    void loginIsLimitedPerIpWith429AndRetryAfter() throws Exception {
        String ip = freshIp();
        for (int i = 0; i < 3; i++) {
            login("nobody" + i + "@example.com", "wrong-password", ip).andExpect(status().isUnauthorized());
        }
        expectProblem(login("nobody9@example.com", "wrong-password", ip), 429)
                .andExpect(header().string("Retry-After", org.hamcrest.Matchers.matchesPattern("[1-9][0-9]*")));
        // A spoofed left-most X-Forwarded-For entry does not give a fresh bucket: only the last entry counts.
        expectProblem(mockMvc.perform(post("/api/v1/auth/authenticate").header("X-Forwarded-For", "1.2.3.4, " + ip)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "x@example.com", "password", "p")))), 429);
        // Another client is not affected.
        login("nobody@example.com", "wrong-password", freshIp()).andExpect(status().isUnauthorized());
    }

    @Test
    void loginIsLimitedPerAccountAcrossIps() throws Exception {
        registerAndLogin("victim_rl@example.com", "victimrl"); // uses 1 of 4
        for (int i = 0; i < 3; i++) {
            login("victim_rl@example.com", "guess" + i, freshIp()).andExpect(status().isUnauthorized());
        }
        expectProblem(login("VICTIM_RL@example.com", PASSWORD, freshIp()), 429);
    }

    @Test
    void forgotPasswordSendsAtMostThreeMailsPerAddress() throws Exception {
        registerAndLogin("bomb_rl@example.com", "bombrl");
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(withIp(post("/api/v1/auth/forgot-password"), freshIp()).contentType(MediaType.APPLICATION_JSON)
                    .content(json(Map.of("email", "bomb_rl@example.com")))).andExpect(status().isOk());
        }
        expectProblem(mockMvc.perform(withIp(post("/api/v1/auth/forgot-password"), freshIp())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "bomb_rl@example.com")))), 429);
        verify(emailService, times(3)).sendPasswordResetEmail(org.mockito.ArgumentMatchers.eq("bomb_rl@example.com"), anyString());
    }

    @Test
    void publicSearchIsLimitedPerIp() throws Exception {
        String ip = freshIp();
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(withIp(get("/api/v1/movies/autocomplete").param("query", "ma"), ip)).andExpect(status().isOk());
        }
        expectProblem(mockMvc.perform(withIp(get("/api/v1/movies/autocomplete").param("query", "ma"), ip)), 429);
        verify(movieSearchService, times(5)).autocomplete("ma", 5);
    }

    @Test
    void aiChatIsLimitedPerUserAndCapsMessageLength() throws Exception {
        String token = registerAndLogin("chat_rl@example.com", "chatrl");
        // AI is off in tests (503), but the limit is checked first and counts every call.
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(withIp(post("/api/v1/ai/chat/stream"), freshIp()).header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("message", "hi"))))
                    .andExpect(status().isServiceUnavailable());
        }
        expectProblem(mockMvc.perform(withIp(post("/api/v1/ai/chat/stream"), freshIp()).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("message", "hi")))), 429);

        String other = registerAndLogin("chat_rl2@example.com", "chatrltwo");
        expectProblem(mockMvc.perform(withIp(post("/api/v1/ai/chat/stream"), freshIp()).header("Authorization", "Bearer " + other)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("message", "x".repeat(1001))))), 400);
    }

    // ---- input bounds ----

    @Test
    void pageAndSizeAreBounded() throws Exception {
        expectProblem(mockMvc.perform(withIp(get("/api/v1/movies/by-genres").param("genres", "Drama")
                .param("size", "100000"), freshIp())), 400);
        expectProblem(mockMvc.perform(withIp(get("/api/v1/movies/by-genres").param("genres", "Drama")
                .param("page", "-1"), freshIp())), 400);
        expectProblem(mockMvc.perform(withIp(get("/api/v1/movies/autocomplete").param("query", "a")
                .param("limit", "51"), freshIp())), 400);
        expectProblem(mockMvc.perform(withIp(get("/api/v1/movies/advanced-search").param("query", "x".repeat(201)), freshIp())), 400);
        List<String> genres = Collections.nCopies(21, "Drama");
        expectProblem(mockMvc.perform(withIp(get("/api/v1/movies/filter").param("genres", genres.toArray(String[]::new)), freshIp())), 400);
        mockMvc.perform(withIp(get("/api/v1/movies/by-genres").param("genres", "Drama").param("size", "50"), freshIp()))
                .andExpect(status().isOk());
        verify(movieSearchService, never()).searchByGenres(org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.eq(100000));
    }

    @Test
    void batchRatingsAreCapped() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            ids.add("tt" + i);
        }
        expectProblem(mockMvc.perform(withIp(post("/api/v1/movies/batch-ratings"), freshIp())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("ids", ids)))), 400);
        mockMvc.perform(withIp(post("/api/v1/movies/batch-ratings"), freshIp())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("ids", ids.subList(0, 100)))))
                .andExpect(status().isOk());
    }

    @Test
    void oversizedBodyIs413AndLongTextIs400() throws Exception {
        String token = registerAndLogin("big_rl@example.com", "bigrl");
        expectProblem(mockMvc.perform(withIp(post("/api/v1/support/feedback"), freshIp()).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("topic", "t", "message", "x".repeat(70_000))))), 413);
        String body = expectProblem(mockMvc.perform(withIp(post("/api/v1/support/feedback"), freshIp())
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("topic", "t", "message", "x".repeat(5001))))), 400)
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("Message must be at most 5000 characters");
        expectProblem(mockMvc.perform(withIp(post("/api/v1/auth/register"), freshIp()).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("firstName", "A".repeat(51), "lastName", "User", "username", "longname",
                        "email", "long_rl@example.com", "password", PASSWORD)))), 400);
    }

    @Test
    void favouritesRejectBadInputAndDuplicates() throws Exception {
        movieRepository.save(Movie.builder().imdbId("tt0111161").title("Shawshank").build());
        String token = registerAndLogin("fav_rl@example.com", "favrl");
        String auth = "Bearer " + token;

        mockMvc.perform(withIp(post("/api/v1/favorites"), freshIp()).header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("imdb_id", "tt0111161"))))
                .andExpect(status().isOk());
        expectProblem(mockMvc.perform(withIp(post("/api/v1/favorites"), freshIp()).header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("imdb_id", "tt0111161")))), 409);

        for (String bad : new String[]{"{\"watchStatus\":\"BOGUS\"}", "{\"userRating\":\"NaN\"}",
                "{\"userRating\":1e9}", "{\"userRating\":-5}", "{\"userRating\":5.5}"}) {
            expectProblem(mockMvc.perform(withIp(patch("/api/v1/favorites/tt0111161"), freshIp()).header("Authorization", auth)
                    .contentType(MediaType.APPLICATION_JSON).content(bad)), 400);
        }
        mockMvc.perform(withIp(patch("/api/v1/favorites/tt0111161"), freshIp()).header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"watchStatus\":\"WATCHED\",\"userRating\":4.5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userRating").value(4.5));
    }

    @Test
    void coupleRatingsMustBeOnTheStarScale() throws Exception {
        String alice = "Bearer " + registerAndLogin("alice_rl@example.com", "alicerl");
        String bob = "Bearer " + registerAndLogin("bob_rl@example.com", "bobrl");
        String invite = mockMvc.perform(post("/api/v1/couple/invite").param("username", "bobrl").header("Authorization", alice))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mockMvc.perform(post("/api/v1/couple/accept/" + objectMapper.readTree(invite).get("id").asLong())
                .header("Authorization", bob)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/couple/movies").header("Authorization", alice)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("imdb_id", "tt0068646"))))
                .andExpect(status().isOk());

        for (String bad : new String[]{"11", "-3", "1e9", "\"NaN\"", "null", "\"abc\""}) {
            expectProblem(mockMvc.perform(post("/api/v1/couple/movies/tt0068646/rate").header("Authorization", alice)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":" + bad + "}")), 400);
        }
        expectProblem(mockMvc.perform(patch("/api/v1/couple/movies/tt0068646").header("Authorization", alice)
                .contentType(MediaType.APPLICATION_JSON).content("{\"watch_status\":\"BOGUS\"}")), 400);
        mockMvc.perform(post("/api/v1/couple/movies/tt0068646/rate").header("Authorization", alice)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":4.5}"))
                .andExpect(status().isOk());
    }

    @Test
    void groupRatingsAreValidatedAndTheGroupViewShowsThem() throws Exception {
        String owner = registerAndLogin("group_rl@example.com", "grouprl");
        User ownerUser = userRepository.findByEmail("group_rl@example.com").orElseThrow();
        ownerUser.setSubscriptionPlan(SubscriptionPlan.PRO);
        userRepository.save(ownerUser);
        String auth = "Bearer " + owner;
        movieRepository.save(Movie.builder().imdbId("tt0133093").title("The Matrix").imdbRating(8.7).build());

        expectProblem(mockMvc.perform(post("/api/v1/group-watch").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("name", "n".repeat(51))))), 400);
        String group = mockMvc.perform(post("/api/v1/group-watch").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("name", "Film night"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String key = objectMapper.readTree(group).get("groupKey").asText();
        mockMvc.perform(post("/api/v1/group-watch/" + key + "/movies").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("imdb_id", "tt0133093"))))
                .andExpect(status().isOk());

        for (String bad : new String[]{"{\"rating\":\"NaN\"}", "{\"rating\":1e9}", "{\"rating\":-5}",
                "{\"watch_status\":\"BOGUS\"}", "{\"wants_to_watch\":\"maybe\"}"}) {
            expectProblem(mockMvc.perform(put("/api/v1/group-watch/" + key + "/movies/tt0133093").header("Authorization", auth)
                    .contentType(MediaType.APPLICATION_JSON).content(bad)), 400);
        }
        mockMvc.perform(put("/api/v1/group-watch/" + key + "/movies/tt0133093").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":4}")).andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/group-watch/" + key).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movies[0].myRating").value(4.0))
                .andExpect(jsonPath("$.movies[0].imdbRating").value(8.7))
                .andExpect(jsonPath("$.movies[0].ratings[0].username").value("grouprl"));
    }

    // ---- helpers ----

    private static String freshIp() {
        int n = NEXT_IP.getAndIncrement();
        return "198.51." + (n / 250) + "." + (n % 250 + 1);
    }

    private static MockHttpServletRequestBuilder withIp(MockHttpServletRequestBuilder builder, String ip) {
        return builder.header("X-Forwarded-For", ip);
    }

    private ResultActions login(String email, String password, String ip) throws Exception {
        return mockMvc.perform(withIp(post("/api/v1/auth/authenticate"), ip).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email, "password", password))));
    }

    private String registerAndLogin(String email, String username) throws Exception {
        mockMvc.perform(withIp(post("/api/v1/auth/register"), freshIp()).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("firstName", "Test", "lastName", "User", "username", username,
                                "email", email, "password", PASSWORD))))
                .andExpect(status().isOk());
        User user = userRepository.findByEmail(email).orElseThrow();
        user.setVerified(true);
        userRepository.save(user);
        String body = login(email, PASSWORD, freshIp()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private ResultActions expectProblem(ResultActions actions, int status) throws Exception {
        return actions.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}
