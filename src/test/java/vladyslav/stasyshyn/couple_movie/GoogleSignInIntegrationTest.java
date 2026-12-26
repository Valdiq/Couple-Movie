package vladyslav.stasyshyn.couple_movie;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Google sign-in against a fake Google (JDK HttpServer), set up as on staging and production: Google sends people back
 * to the site's address (GOOGLE_REDIRECT_URI), and the site hands them on to the backend's own callback.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class GoogleSignInIntegrationTest {

    private static final String SITE_CALLBACK = "https://site.example.test/assets/signin/google";

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"));

    static final HttpServer GOOGLE;
    static volatile String tokenRequest;

    static {
        try {
            GOOGLE = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        GOOGLE.createContext("/token", ex -> {
            tokenRequest = URLDecoder.decode(
                    new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), StandardCharsets.UTF_8);
            send(ex, "{\"access_token\":\"fake\",\"token_type\":\"Bearer\",\"expires_in\":3600}");
        });
        GOOGLE.createContext("/userinfo", ex -> send(ex, """
                {"sub":"g-1","email":"ann@example.test","email_verified":true,"given_name":"Ann","family_name":"Fox"}"""));
        GOOGLE.start();
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        String google = "http://127.0.0.1:" + GOOGLE.getAddress().getPort();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("GOOGLE_REDIRECT_URI", () -> SITE_CALLBACK);
        registry.add("spring.security.oauth2.client.provider.google.token-uri", () -> google + "/token");
        registry.add("spring.security.oauth2.client.provider.google.user-info-uri", () -> google + "/userinfo");
    }

    @AfterAll
    static void stopServer() {
        GOOGLE.stop(0);
    }

    @MockBean
    private EmailService emailService;

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;

    @Test
    void signsInWhenGoogleReturnsThroughTheSite() throws Exception {
        MvcResult start = mvc.perform(get("/oauth2/authorization/google")).andReturn();
        var query = UriComponentsBuilder.fromUriString(start.getResponse().getRedirectedUrl()).build(true).getQueryParams();
        assertThat(decode(query.getFirst("redirect_uri"))).isEqualTo(SITE_CALLBACK);

        MvcResult back = mvc.perform(get("/login/oauth2/code/google")
                .session((MockHttpSession) start.getRequest().getSession(false))
                .param("state", decode(query.getFirst("state")))
                .param("code", "one-time-code")).andReturn();

        assertThat(back.getResponse().getRedirectedUrl()).contains("/oauth2/redirect?code=");
        // Google refuses the exchange unless this is the same address as at the start.
        assertThat(tokenRequest).contains("redirect_uri=" + SITE_CALLBACK);
        assertThat(users.findByEmail("ann@example.test")).isPresent();
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static void send(HttpExchange ex, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
