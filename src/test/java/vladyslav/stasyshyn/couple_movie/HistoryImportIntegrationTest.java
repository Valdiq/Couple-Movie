package vladyslav.stasyshyn.couple_movie;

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
import org.springframework.mock.web.MockMultipartFile;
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
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.UserFavorite;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-04: import from Letterboxd and IMDb. Preview (match by IMDb id, exact title and year, fuzzy title), confirm
 * through the favourites service (free limit), idempotent re-import, access control, limits. Fixtures are made up.
 */
@SpringBootTest(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.policies.import-ip[0].capacity=1000",
        "app.rate-limit.policies.import-ip[0].period=1h",
        "app.rate-limit.policies.import-user[0].capacity=6",
        "app.rate-limit.policies.import-user[0].period=1h"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class HistoryImportIntegrationTest {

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
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtService jwt;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private MovieRepository movies;
    @Autowired private UserFavoriteRepository favorites;

    private static final AtomicInteger SEQ = new AtomicInteger();

    @BeforeEach
    void catalogue() {
        movie("tt9700001", "Paper Lanterns Over Kyiv", "2024");
        movie("tt9700002", "Salt, Smoke and Silver", "2019");
        movie("tt9700003", "The \"Quiet\" Harbour", "2011");
        movie("tt9700013", "The \"Quiet\" Harbour", "2012"); // a neighbour year: the exact year wins
        movie("tt9700004", "Northern Orchard", "1998");
        movie("tt9700014", "Northern Orchard", "1998"); // same title and year: ambiguous
        movie("tt9700005", "Glass Meadow", "2023");
        movie("tt9700006", "Amélie Rides North", "2001");
    }

    @Test
    void letterboxdZipPreviewMatchesConfirmsAndReimportsIdempotently() throws Exception {
        User u = user(SubscriptionPlan.SOLO);
        byte[] zip = zip(Map.of("ratings.csv", fixture("letterboxd-ratings.csv"),
                "watched.csv", fixture("letterboxd-watched.csv"),
                "watchlist.csv", fixture("letterboxd-watchlist.csv")));

        JsonNode p = body(preview(u, zip, "letterboxd.zip").andExpect(status().isOk()));
        assertThat(p.at("/sources/0").asText()).isEqualTo("LETTERBOXD");
        assertThat(p.at("/totals/rows").asInt()).isEqualTo(8);
        assertThat(p.at("/totals/invalid").asInt()).isEqualTo(1);
        // Paper Lanterns is in ratings and watched: one film.
        assertThat(p.at("/totals/films").asInt()).isEqualTo(7);
        assertThat(ids(p.get("matched"))).containsExactlyInAnyOrder("tt9700001", "tt9700002", "tt9700003", "tt9700005");
        assertThat(p.at("/totals/ambiguous").asInt()).isEqualTo(1);
        JsonNode orchard = p.at("/ambiguous/0");
        assertThat(orchard.get("title").asText()).isEqualTo("Northern Orchard");
        assertThat(ids(orchard.get("options"))).containsExactlyInAnyOrder("tt9700004", "tt9700014");
        assertThat(p.at("/totals/notFound").asInt()).isEqualTo(2);
        assertThat(p.at("/plan/favoritesLimit").isNull()).isTrue();

        String body = "{\"choices\":{\"" + orchard.get("id").asInt() + "\":\"tt9700014\"}}";
        JsonNode r = body(confirm(u, p.get("id").asText(), body).andExpect(status().isOk()));
        assertThat(r.get("added").asInt()).isEqualTo(5);
        assertThat(r.get("skippedByLimit").asInt()).isZero();
        assertThat(r.get("notImported").asInt()).isEqualTo(2);

        Map<String, UserFavorite> saved = favoritesOf(u);
        assertThat(saved).containsOnlyKeys("tt9700001", "tt9700002", "tt9700003", "tt9700005", "tt9700014");
        assertThat(saved.get("tt9700001").getUserRating()).isEqualTo(4.5);
        assertThat(saved.get("tt9700001").getWatchStatus()).isEqualTo(WatchStatus.WATCHED);
        assertThat(saved.get("tt9700002").getUserRating()).isEqualTo(0.5);
        assertThat(saved.get("tt9700014").getWatchStatus()).isEqualTo(WatchStatus.WATCHED);
        assertThat(saved.get("tt9700014").getUserRating()).isNull();
        assertThat(saved.get("tt9700005").getWatchStatus()).isEqualTo(WatchStatus.PLAN_TO_WATCH);
        assertThat(saved.get("tt9700005").getTitle()).isEqualTo("Glass Meadow");
        // Watched on the day the export gives, not today; that is what a Wrapped goes by.
        assertThat(jdbc.queryForObject("SELECT CAST(watched_at AS date) FROM user_favorites WHERE user_id = ? AND imdb_id = 'tt9700001'",
                java.time.LocalDate.class, u.getId())).isEqualTo("2024-01-03");
        assertThat(jdbc.queryForObject("SELECT watched_at FROM user_favorites WHERE user_id = ? AND imdb_id = 'tt9700005'",
                java.sql.Timestamp.class, u.getId())).isNull();

        // Confirming the same preview again returns the stored result and writes nothing.
        JsonNode again = body(confirm(u, p.get("id").asText(), body).andExpect(status().isOk()));
        assertThat(again).isEqualTo(r);

        // Re-importing the same file adds nothing and never duplicates.
        JsonNode p2 = body(preview(u, zip, "letterboxd.zip").andExpect(status().isOk()));
        assertThat(p2.at("/totals/alreadyInList").asInt()).isEqualTo(4);
        assertThat(p2.at("/totals/newFilms").asInt()).isZero();
        JsonNode r2 = body(confirm(u, p2.get("id").asText(), body).andExpect(status().isOk()));
        assertThat(r2.get("added").asInt()).isZero();
        assertThat(r2.get("unchanged").asInt()).isEqualTo(5);
        assertThat(favorites.countByUser(u)).isEqualTo(5);
    }

    @Test
    void imdbRatingsMatchByIdAndExistingEntriesAreUpgradedNotDowngraded() throws Exception {
        User u = user(SubscriptionPlan.SOLO);
        String csv = "Const,Your Rating,Date Rated,Title,URL,Title Type,Year\n"
                + "tt9700001,8,2024-01-01,Paper Lanterns Over Kyiv,x,Movie,2024\n"
                + "tt9700002,10,2024-01-01,Some Other Title Entirely,x,Movie,1950\n"
                + "tt9799999,6,2024-01-01,Not In Catalogue,x,Movie,2000\n";
        favorites.save(UserFavorite.builder().user(u).imdbId("tt9700001").title("Paper Lanterns Over Kyiv")
                .watchStatus(WatchStatus.PLAN_TO_WATCH).build());
        favorites.save(UserFavorite.builder().user(u).imdbId("tt9700002").title("Salt, Smoke and Silver")
                .watchStatus(WatchStatus.WATCHED).userRating(2.0).build());

        JsonNode p = body(preview(u, csv.getBytes(StandardCharsets.UTF_8), "ratings.csv")
                .andExpect(status().isOk()));
        assertThat(p.at("/sources/0").asText()).isEqualTo("IMDB");
        assertThat(ids(p.get("matched"))).containsExactlyInAnyOrder("tt9700001", "tt9700002");
        assertThat(p.at("/totals/notFound").asInt()).isEqualTo(1);

        JsonNode r = body(confirm(u, p.get("id").asText(), "{}").andExpect(status().isOk()));
        assertThat(r.get("updated").asInt()).isEqualTo(1);
        assertThat(r.get("unchanged").asInt()).isEqualTo(1);
        Map<String, UserFavorite> saved = favoritesOf(u);
        assertThat(saved.get("tt9700001").getWatchStatus()).isEqualTo(WatchStatus.WATCHED);
        assertThat(saved.get("tt9700001").getUserRating()).isEqualTo(4.0);
        assertThat(saved.get("tt9700002").getUserRating()).isEqualTo(2.0); // the user's own rating is kept
    }

    @Test
    void fuzzyTitlesAndAccentsAreOfferedForTheUserToPick() throws Exception {
        User u = user(SubscriptionPlan.SOLO);
        String csv = "Date,Name,Year,Letterboxd URI,Rating\n"
                + "2024-01-01,Paper Lantern Over Kyiv,2024,x,4\n"
                + "2024-01-01,Amelie Rides North,2001,x,5\n";
        JsonNode p = body(preview(u, csv.getBytes(StandardCharsets.UTF_8), "ratings.csv")
                .andExpect(status().isOk()));
        // "Amelie" matches "Amélie" exactly once accents are removed.
        assertThat(ids(p.get("matched"))).containsExactly("tt9700006");
        JsonNode typo = p.at("/ambiguous/0");
        assertThat(ids(typo.get("options"))).contains("tt9700001");
        assertThat(typo.get("suggested").asText()).isEqualTo("tt9700001");

        confirm(u, p.get("id").asText(), "{\"choices\":{\"" + typo.get("id").asInt() + "\":\"tt9799999\"}}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IMPORT_INVALID_CHOICE"));
        confirm(u, p.get("id").asText(), "{\"choices\":{\"" + typo.get("id").asInt() + "\":\"tt9700001\"}}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.added").value(2));
    }

    @Test
    void freePlanImportsUpToTheFavouritesLimitBestRatedFirst() throws Exception {
        User u = user(SubscriptionPlan.FREE);
        for (int i = 0; i < 13; i++) {
            String id = "tt98" + u.getId() + "0" + i;
            movie(id, "Filler " + id, "2000");
            favorites.save(UserFavorite.builder().user(u).imdbId(id).title("F").build());
        }
        String csv = "Const,Your Rating,Date Rated,Title,URL,Title Type,Year\n"
                + "tt9700005,,2024-01-01,Glass Meadow,x,Movie,2023\n"
                + "tt9700002,4,2024-01-01,Salt Smoke and Silver,x,Movie,2019\n"
                + "tt9700001,10,2024-01-01,Paper Lanterns Over Kyiv,x,Movie,2024\n";

        JsonNode p = body(preview(u, csv.getBytes(StandardCharsets.UTF_8), "ratings.csv")
                .andExpect(status().isOk()));
        assertThat(p.at("/plan/favoritesLimit").asInt()).isEqualTo(15);
        assertThat(p.at("/plan/room").asInt()).isEqualTo(2);

        JsonNode r = body(confirm(u, p.get("id").asText(), "{}").andExpect(status().isOk()));
        assertThat(r.get("added").asInt()).isEqualTo(2);
        assertThat(r.get("skippedByLimit").asInt()).isEqualTo(1);
        assertThat(r.get("favoritesLimit").asInt()).isEqualTo(15);
        assertThat(r.at("/skippedTitles/0").asText()).isEqualTo("Glass Meadow");
        assertThat(favoritesOf(u)).containsKeys("tt9700001", "tt9700002").doesNotContainKey("tt9700005");
    }

    @Test
    void accessControlExpiryAndBadInput() throws Exception {
        String csv = "Date,Name,Year,Letterboxd URI\n2024-01-01,Glass Meadow,2023,x\n";
        mvc.perform(multipart("/api/v1/import/preview").file(file(csv.getBytes(StandardCharsets.UTF_8), "watched.csv")))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/import/00000000-0000-0000-0000-000000000000/confirm")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());

        User owner = user(SubscriptionPlan.SOLO);
        User other = user(SubscriptionPlan.SOLO);
        JsonNode p = body(preview(owner, csv.getBytes(StandardCharsets.UTF_8), "watched.csv")
                .andExpect(status().isOk()));
        String id = p.get("id").asText();
        confirm(other, id, "{}").andExpect(status().isNotFound());
        assertThat(favorites.countByUser(other)).isZero();

        jdbc.update("update history_imports set created_at = created_at - interval '2 days' where id = ?::uuid", id);
        confirm(owner, id, "{}").andExpect(status().isGone()).andExpect(jsonPath("$.code").value("IMPORT_EXPIRED"));
        confirm(owner, "not-a-uuid", "{}").andExpect(status().isBadRequest());

        preview(owner, "Title;Rating\nX;5\n".getBytes(StandardCharsets.UTF_8), "x.csv")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IMPORT_UNSUPPORTED_FILE"));
        preview(owner, new byte[5 * 1024 * 1024 + 1], "big.csv")
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("IMPORT_FILE_TOO_LARGE"));
    }

    @Test
    void importsAreRateLimitedPerUser() throws Exception {
        User u = user(SubscriptionPlan.SOLO);
        byte[] csv = "Date,Name,Year,Letterboxd URI\n2024-01-01,Glass Meadow,2023,x\n".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < 6; i++) {
            preview(u, csv, "watched.csv").andExpect(status().isOk());
        }
        preview(u, csv, "watched.csv").andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
    }

    // ------------------------------------------------------------------ helpers

    private ResultActions preview(User u, byte[] content, String name) throws Exception {
        return mvc.perform(auth(multipart("/api/v1/import/preview").file(file(content, name)), u));
    }

    private ResultActions confirm(User u, String id, String body) throws Exception {
        return mvc.perform(auth(post("/api/v1/import/" + id + "/confirm"), u)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static MockMultipartFile file(byte[] content, String name) {
        return new MockMultipartFile("file", name, "text/csv", content);
    }

    private static java.util.List<String> ids(JsonNode array) {
        java.util.List<String> out = new java.util.ArrayList<>();
        array.forEach(n -> out.add(n.get("imdbId").asText()));
        return out;
    }

    private Map<String, UserFavorite> favoritesOf(User u) {
        return favorites.findByUser(u).stream().collect(Collectors.toMap(UserFavorite::getImdbId, f -> f));
    }

    private void movie(String id, String title, String year) {
        if (!movies.existsById(id)) {
            movies.save(Movie.builder().imdbId(id).title(title).year(year).type("movie").genre("Drama").build());
        }
    }

    private User user(SubscriptionPlan plan) {
        int n = SEQ.incrementAndGet();
        return users.save(User.builder().email("import_" + n + "@example.com").displayUsername("import_user_" + n)
                .password("x").firstName("Import").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(plan).build());
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req, User user) {
        return req.header("Authorization", "Bearer " + jwt.generateToken(users.findById(user.getId()).orElseThrow()));
    }

    private static byte[] fixture(String name) throws IOException {
        try (InputStream in = HistoryImportIntegrationTest.class.getResourceAsStream("/history/" + name)) {
            return in.readAllBytes();
        }
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
            for (var e : entries.entrySet()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
