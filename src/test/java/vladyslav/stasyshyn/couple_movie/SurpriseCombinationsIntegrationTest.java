package vladyslav.stasyshyn.couple_movie;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * R-08: Surprise Me over a realistic catalogue (several thousand films with OMDb-style values, a vector for each,
 * the real moods). Every mix of who (me, couple, group), mood, length and era either returns a film that fits or
 * a 404 {@code SURPRISE_NO_FILMS} naming the choice to loosen, and stays fast. Before the fix, once a candidate query
 * had run a few times on one connection Postgres switched to a generic plan that re-ran the HNSW scan once per
 * matching film: seconds per roll here, minutes on staging, mostly with "classic".
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SurpriseCombinationsIntegrationTest {

    // Started here, not by @Container: with one test instance per class Spring builds the context before the
    // Testcontainers extension would start it. Ryuk removes it after the run.
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"))
            .withDatabaseName("couple_movie_test")
            .withUsername("test")
            .withPassword("test");

    static {
        postgres.start();
    }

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
    @Autowired private WatchGroupRepository groups;
    @Autowired private WatchGroupMemberRepository members;

    @Value("${app.ai.embedding.model-id}")
    private String embeddingModel;

    static final int FILMS = 6000;
    /** Any one roll, generous for a shared CI runner (the first ones run on a cold cache). */
    static final long BUDGET_MS = 1500;
    /**
     * A warm roll. Measured here: about 30 ms with the fix; before it, once the generic plan kicked in, 600 ms and
     * more per roll on this small catalogue (it grows with the number of matching films).
     */
    static final long WARM_MS = 300;

    /** The frontend's moods with the genres staging maps them to. "Nostalgic" has no film newer than 1980. */
    static final Map<String, List<String>> MOODS = Map.ofEntries(
            Map.entry("romantic", List.of("Romance", "Drama")), Map.entry("exciting", List.of("Action", "Adventure")),
            Map.entry("happy", List.of("Comedy", "Family")), Map.entry("cozy", List.of("Family", "Animation")),
            Map.entry("thrilling", List.of("Thriller", "Horror")), Map.entry("uplifting", List.of("Music", "Biography")),
            Map.entry("nostalgic", List.of("Western")), Map.entry("mysterious", List.of("Mystery", "Crime")),
            Map.entry("adventurous", List.of("Adventure", "Fantasy")), Map.entry("emotional", List.of("Drama", "War")),
            Map.entry("passionate", List.of("Romance")), Map.entry("inspiring", List.of("Biography", "Documentary")));

    private User me;
    private User partner;
    private WatchGroup group;

    @BeforeAll
    void seed() {
        // OMDb-style values as on staging: "N/A" years, runtimes and votes, series years "1999–2003", runtimes the
        // filter cannot read ("1 h 30 min"), series and episodes next to films, two genres per film, a vector for each.
        jdbc.update("""
                INSERT INTO movies (imdb_id, title, year_val, type, genre, imdb_votes, runtime, imdb_rating)
                SELECT 'tt' || lpad(i::text, 7, '0'), 'Film ' || i,
                       CASE WHEN i % 50 = 0 THEN 'N/A'
                            WHEN i % 37 = 0 THEN (1960 + i % 60) || '–' || (1965 + i % 60)
                            WHEN i % 20 = 18 THEN (1930 + i % 50)::text
                            ELSE (2026 - (power((i * 7919 % 1000) / 1000.0, 1.8) * 100)::int)::text END,
                       CASE WHEN i % 9 = 0 THEN 'series' WHEN i % 23 = 0 THEN 'episode' ELSE 'movie' END,
                       (ARRAY['Drama','Comedy','Romance','Action','Thriller','Horror','Documentary','Crime','Adventure',
                              'Family','Animation','Mystery','Sci-Fi','Fantasy','Music','Biography','History','War',
                              'Western','Short'])[1 + i % 20]
                         || ', ' || (ARRAY['Drama','Comedy','Romance','Action','Thriller','Crime','Mystery','Adventure'])[1 + i * 7 % 8],
                       CASE WHEN i % 11 = 0 THEN 'N/A' ELSE to_char((power((i * 104729 % 1000) / 1000.0, 6) * 2000000)::bigint + 5, 'FM9,999,999') END,
                       CASE WHEN i % 13 = 0 THEN 'N/A' WHEN i % 41 = 0 THEN '1 h 30 min' ELSE (40 + i * 31 % 130) || ' min' END,
                       round((3 + (i % 60) / 10.0)::numeric, 1)
                  FROM generate_series(1, ?) i
                """, FILMS);
        jdbc.update("""
                INSERT INTO vector_store (id, content, metadata, embedding)
                SELECT gen_random_uuid(), 'x', jsonb_build_object('imdb_id', 'tt' || lpad(i::text, 7, '0'), 'embedding_model', ?),
                       (SELECT array_agg(CASE WHEN d = 1 + i % 7 THEN 1.0 ELSE ((i::bigint * d * 7919) % 1000) / 2000.0 - 0.25 END
                                         ORDER BY d) FROM generate_series(1, 384) d)::vector
                  FROM generate_series(1, ?) i
                """, embeddingModel, FILMS);
        MOODS.forEach((mood, genres) -> {
            jdbc.update("INSERT INTO emotion_genre_maps (id, emotion) VALUES (?, ?)", "map-" + mood, mood);
            genres.forEach(g -> jdbc.update("INSERT INTO emotion_genres (emotion_genre_map_id, genre) VALUES (?, ?)", "map-" + mood, g));
        });
        jdbc.execute("ANALYZE movies");
        jdbc.execute("ANALYZE vector_store");

        me = user(SubscriptionPlan.DUO);
        partner = user(SubscriptionPlan.DUO);
        jdbc.update("update users set partner_id = ? where id = ?", partner.getId(), me.getId());
        jdbc.update("update users set partner_id = ? where id = ?", me.getId(), partner.getId());
        User third = user(SubscriptionPlan.FREE);
        jdbc.update("UPDATE users SET group_plan_slots = 6 WHERE id = ?", me.getId());
        group = groups.save(WatchGroup.builder().name("G").ownerId(me.getId()).groupKey(UUID.randomUUID().toString()).build());
        for (User u : List.of(me, partner, third)) {
            members.save(WatchGroupMember.builder().groupId(group.getId()).userId(u.getId()).build());
        }
        // Tastes: 30 favourites each, so the vector path runs (and the "already seen" filters have rows to check).
        for (int i = 1; i <= 30; i++) {
            favourite(me, i * 97);
            favourite(partner, i * 89 + 3);
            favourite(third, i * 61 + 5);
        }
    }

    @Test
    void everyMixReturnsAFittingFilmOrNamesTheChoiceToLoosenAndStaysFast() throws Exception {
        int year = LocalDate.now(ZoneOffset.UTC).getYear();
        List<String> moods = new ArrayList<>(MOODS.keySet());
        moods.add(0, null);
        List<Long> times = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int films = 0;
        int empty = 0;
        for (String who : List.of("ME", "COUPLE", "GROUP")) {
            for (String era : List.of("ANY", "NEW", "CLASSIC")) {
                for (Integer runtime : Arrays.asList(null, 90, 120)) {
                    for (String mood : moods) {
                        String body = json.writeValueAsString(body(who, mood, runtime, era));
                        long start = System.nanoTime();
                        MockHttpServletResponse res = roll(who, body);
                        long ms = (System.nanoTime() - start) / 1_000_000;
                        times.add(ms);
                        String combo = who + "/" + era + "/" + runtime + "/" + mood;
                        if (ms > BUDGET_MS) {
                            failures.add(combo + " took " + ms + " ms");
                        }
                        JsonNode r = json.readTree(res.getContentAsString());
                        if (res.getStatus() == 200) {
                            films++;
                            String problem = misfit(r.get("movie"), mood, runtime, era, year);
                            if (problem != null) {
                                failures.add(combo + ": " + problem);
                            }
                        } else if (res.getStatus() == 404 && "SURPRISE_NO_FILMS".equals(r.path("code").asText())) {
                            empty++;
                            if (!List.of("ERA", "LENGTH", "MOOD").contains(r.path("loosen").asText())) {
                                failures.add(combo + ": no film and no choice named to loosen: " + r);
                            }
                        } else {
                            failures.add(combo + ": " + res.getStatus() + " " + r);
                        }
                    }
                }
            }
        }
        List<Long> sorted = times.stream().sorted().toList();
        System.out.printf("R-08 surprise combinations: %d rolls, %d films, %d none; p50 %d ms, p95 %d ms, max %d ms%n",
                sorted.size(), films, empty, sorted.get(sorted.size() / 2), sorted.get(sorted.size() * 95 / 100),
                sorted.get(sorted.size() - 1));
        assertThat(failures).isEmpty();
        assertThat(sorted.get(sorted.size() * 95 / 100)).as("p95 ms").isLessThan(WARM_MS);
        assertThat(films).isGreaterThan(empty);
    }

    @Test
    void nothingFitsNamesTheChoiceToLoosen() throws Exception {
        // Westerns only go up to 1980 here: "nostalgic" with "new" finds nothing because of the era.
        JsonNode r = json.readTree(roll("ME", json.writeValueAsString(body("ME", "nostalgic", null, "NEW"))).getContentAsString());
        assertThat(r.path("code").asText()).isEqualTo("SURPRISE_NO_FILMS");
        assertThat(r.path("loosen").asText()).isEqualTo("ERA");
    }

    @Test
    void anotherOneManyTimesInARowStaysFast() throws Exception {
        // The same query shape again and again on one connection: what made Postgres switch to the generic plan.
        List<String> shown = new ArrayList<>();
        String skipped = null;
        for (int i = 0; i < 20; i++) {
            Map<String, Object> b = body("COUPLE", "emotional", 120, "CLASSIC");
            b.put("exclude", shown);
            if (skipped != null) {
                b.put("skipped", skipped);
            }
            long start = System.nanoTime();
            MockHttpServletResponse res = roll("COUPLE", json.writeValueAsString(b));
            long ms = (System.nanoTime() - start) / 1_000_000;
            assertThat(res.getStatus()).as("roll %d: %s", i, res.getContentAsString()).isEqualTo(200);
            assertThat(ms).as("roll %d took %d ms", i, ms).isLessThan(i == 0 ? BUDGET_MS : WARM_MS);
            skipped = json.readTree(res.getContentAsString()).at("/movie/imdbId").asText();
            shown.add(skipped);
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Why the film does not fit the choices, or null when it does. */
    private static String misfit(JsonNode movie, String mood, Integer runtime, String era, int year) {
        String genre = movie.path("genre").asText("").toLowerCase(Locale.ROOT);
        if (mood != null && MOODS.get(mood).stream().noneMatch(g -> genre.contains(g.toLowerCase(Locale.ROOT)))) {
            return "genre " + genre;
        }
        String rt = movie.path("runtime").asText("");
        if (runtime != null && (!rt.matches("\\d+ min") || Integer.parseInt(rt.split(" ")[0]) > runtime)) {
            return "runtime " + rt;
        }
        String y = movie.path("year").asText("");
        int filmYear = y.matches("\\d{4}.*") ? Integer.parseInt(y.substring(0, 4)) : 0;
        if ("NEW".equals(era) && filmYear < year - 3 || "CLASSIC".equals(era) && (filmYear < 1 || filmYear > year - 25)) {
            return "year " + y;
        }
        return null;
    }

    private static Map<String, Object> body(String who, String mood, Integer runtime, String era) {
        Map<String, Object> b = new java.util.HashMap<>();
        if (!"GROUP".equals(who)) {
            b.put("who", who);
        }
        b.put("mood", mood);
        b.put("maxRuntime", runtime);
        b.put("era", era);
        return b;
    }

    private MockHttpServletResponse roll(String who, String body) throws Exception {
        String path = "GROUP".equals(who) ? "/api/v1/surprise/groups/" + group.getId() : "/api/v1/surprise";
        return mvc.perform(post(path).header("Authorization", "Bearer " + jwt.generateToken(users.findById(me.getId()).orElseThrow()))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }

    private void favourite(User u, int film) {
        jdbc.update("INSERT INTO user_favorites (user_id, imdb_id, title, watch_status, user_rating, created_at) "
                + "VALUES (?, ?, 'x', 'WATCHED', 5.0, now()) ON CONFLICT DO NOTHING", u.getId(), "tt" + String.format("%07d", film));
    }

    private User user(SubscriptionPlan plan) {
        String n = UUID.randomUUID().toString().substring(0, 8);
        return users.save(User.builder().email("combo_" + n + "@example.com").displayUsername("combo_" + n)
                .password("x").firstName("Sam").lastName("Tester").role(Role.USER).isVerified(true)
                .subscriptionPlan(plan).build());
    }
}
