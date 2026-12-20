package vladyslav.stasyshyn.couple_movie.translation;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.ai.CatalogueChatTools;
import vladyslav.stasyshyn.couple_movie.ai.ChatEvent;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.TmdbService;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-13: film data in the request's language (Accept-Language) with English fallback, and search that matches
 * localised titles with the PR #105 ranking tiers, accents ignored.
 */
@SpringBootTest(properties = "app.omdb.url=http://127.0.0.1:9")
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class LocalisedFilmDataIntegrationTest {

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

    private static final String SHAWSHANK = "tt0111161";
    private static final String CUCKOO = "tt0073486";
    private static final String INCEPTION = "tt1375666";
    private static final String PULP = "tt0110912";
    private static boolean seeded;

    @MockBean
    private TmdbService tmdbService;
    @MockBean
    private EmailService emailService;

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtService jwt;
    @Autowired private UserRepository users;
    @Autowired private CatalogueChatTools chatTools;

    @BeforeEach
    void seed() {
        if (seeded) {
            return;
        }
        List<Object[]> movies = new ArrayList<>(List.of(
                new Object[]{SHAWSHANK, "The Shawshank Redemption", "Drama", "Two imprisoned men bond.", "3,000,000", 9.3},
                new Object[]{CUCKOO, "One Flew Over the Cuckoo's Nest", "Drama", "A criminal pleads insanity.", "1,100,000", 8.7},
                new Object[]{INCEPTION, "Inception", "Sci-Fi", "A thief steals secrets through dreams.", "2,600,000", 8.8},
                new Object[]{PULP, "Pulp Fiction", "Crime", "Two mob hitmen.", "2,200,000", 8.9}));
        // Popular decoys whose Polish titles only resemble the queries.
        for (int i = 0; i < 20; i++) {
            movies.add(new Object[]{String.format("tx%07d", i), "Decoy " + i, "Drama", "Decoy plot.", "3,500,000", 9.9});
        }
        jdbc.batchUpdate("INSERT INTO movies (imdb_id, title, genre, plot, imdb_votes, imdb_rating, director, writer)"
                + " VALUES (?, ?, ?, ?, ?, ?, 'Someone', 'Someone')", movies);
        List<Object[]> rows = new ArrayList<>(List.of(
                new Object[]{SHAWSHANK, "pl", "Skazani na Shawshank", "Dwóch więźniów zaprzyjaźnia się.", null, "TMDB"},
                new Object[]{CUCKOO, "pl", "Lot nad kukułczym gniazdem", "Przestępca udaje chorobę psychiczną.", null, "TMDB"},
                new Object[]{INCEPTION, "pl", "Incepcja", null, "Twój umysł jest miejscem zbrodni", "TMDB"},
                new Object[]{INCEPTION, "de", "Inception", "Ein Dieb stiehlt Geheimnisse in Träumen.", null, "AI"},
                new Object[]{SHAWSHANK, "pt-BR", "Um Sonho de Liberdade", null, null, "TMDB"}));
        for (int i = 0; i < 20; i++) {
            rows.add(new Object[]{String.format("tx%07d", i), "pl", "Incepcja rozbójnika " + i, null, null, "TMDB"});
        }
        jdbc.batchUpdate("INSERT INTO movie_translations (imdb_id, language, title, overview, tagline, source)"
                + " VALUES (?, ?, ?, ?, ?, ?)", rows);
        jdbc.execute("ANALYZE movies");
        jdbc.execute("ANALYZE movie_translations");
        seeded = true;
    }

    @Test
    void polishTitlesFindTheFilmAndComeBackInPolishWithTheOriginalTitle() throws Exception {
        JsonNode first = search("Skazani na Shawshank", "pl").path("movies").path(0);
        assertThat(first.path("imdbId").asText()).isEqualTo(SHAWSHANK);
        assertThat(first.path("title").asText()).isEqualTo("Skazani na Shawshank");
        assertThat(first.path("originalTitle").asText()).isEqualTo("The Shawshank Redemption");
        assertThat(first.path("plot").asText()).isEqualTo("Dwóch więźniów zaprzyjaźnia się.");
    }

    @Test
    void accentsAndTyposAreIgnoredForLocalisedTitles() throws Exception {
        assertThat(firstId(search("kukulczym gniazdem", "pl"))).isEqualTo(CUCKOO);
        assertThat(firstId(search("lot nad kukułczym", "pl"))).isEqualTo(CUCKOO);
        // A one-letter typo is a strong match; equally strong matches then rank by popularity (as in PR #105).
        JsonNode typo = search("incepcia", "pl");
        assertThat(typo.path("movies").findValuesAsText("imdbId")).contains(INCEPTION);
        assertThat(typo.path("totalHits").asLong()).isEqualTo(21);
    }

    @Test
    void rankingTiersApplyToLocalisedTitles() throws Exception {
        // Exact localised title first, although 20 more popular films start with the same word.
        JsonNode page = search("Incepcja", "pl");
        assertThat(firstId(page)).isEqualTo(INCEPTION);
        assertThat(page.path("totalHits").asLong()).isEqualTo(21); // every film once, best match counts
        // Autocomplete and the merged "search all" use the same ranking.
        JsonNode auto = json.readTree(mvc.perform(get("/api/v1/movies/autocomplete").param("query", "skazani")
                .header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        assertThat(auto.path(0).path("imdbId").asText()).isEqualTo(SHAWSHANK);
        JsonNode all = json.readTree(mvc.perform(get("/api/v1/movies/search-all").param("title", "Incepcja")
                .header("Accept-Language", "pl")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        assertThat(all.path("Search").path(0).path("imdbID").asText()).isEqualTo(INCEPTION);
        assertThat(all.path("Search").path(0).path("Title").asText()).isEqualTo("Incepcja");
        assertThat(all.path("Search").path(0).path("OriginalTitle").asText()).isEqualTo("Inception");
    }

    @Test
    void englishAndUntranslatedFilmsFallBackToTheCatalogue() throws Exception {
        JsonNode en = search("Inception", "en").path("movies").path(0);
        assertThat(en.path("title").asText()).isEqualTo("Inception");
        assertThat(en.has("originalTitle")).isFalse();
        // Polish titles are not matched for an English user (only the English "Inception", by trigrams).
        JsonNode enHits = search("Incepcja", "en");
        assertThat(enHits.path("totalHits").asLong()).isEqualTo(1);
        assertThat(enHits.path("movies").path(0).path("title").asText()).isEqualTo("Inception");

        JsonNode pulp = search("Pulp Fiction", "pl").path("movies").path(0);
        assertThat(pulp.path("title").asText()).isEqualTo("Pulp Fiction");
        assertThat(pulp.path("plot").asText()).isEqualTo("Two mob hitmen.");
        assertThat(pulp.has("originalTitle")).isFalse();

        // An unsupported language is English; pt and pt-PT are Brazilian Portuguese.
        assertThat(search("Shawshank", "ja").path("movies").path(0).path("title").asText())
                .isEqualTo("The Shawshank Redemption");
        assertThat(search("Shawshank", "pt-PT").path("movies").path(0).path("title").asText())
                .isEqualTo("Um Sonho de Liberdade");
    }

    @Test
    void detailsUseTheLanguageFieldByField() throws Exception {
        JsonNode pl = details(INCEPTION, "pl");
        assertThat(pl.path("title").asText()).isEqualTo("Incepcja");
        assertThat(pl.path("originalTitle").asText()).isEqualTo("Inception");
        assertThat(pl.path("tagline").asText()).isEqualTo("Twój umysł jest miejscem zbrodni");
        assertThat(pl.path("plot").asText()).isEqualTo("A thief steals secrets through dreams."); // no Polish plot
        assertThat(pl.path("translationSource").asText()).isEqualTo("TMDB"); // shown as a TMDB credit

        JsonNode de = details(INCEPTION, "de-DE");
        assertThat(de.path("title").asText()).isEqualTo("Inception");
        assertThat(de.has("originalTitle")).isFalse(); // same title
        assertThat(de.path("plot").asText()).isEqualTo("Ein Dieb stiehlt Geheimnisse in Träumen.");
        assertThat(de.path("translationSource").asText()).isEqualTo("AI"); // marked as machine-translated

        // The catalogue row itself is never changed by localising a response.
        assertThat(jdbc.queryForObject("SELECT title FROM movies WHERE imdb_id = ?", String.class, INCEPTION))
                .isEqualTo("Inception");
        JsonNode en = details(INCEPTION, "en");
        assertThat(en.path("title").asText()).isEqualTo("Inception");
        assertThat(en.has("translationSource")).isFalse();
    }

    @Test
    void favouritesAndChatCardsAreLocalised() throws Exception {
        String n = UUID.randomUUID().toString().substring(0, 8);
        User u = users.save(User.builder().email("loc_" + n + "@example.com").displayUsername("loc_" + n)
                .password("x").firstName("L").lastName("O").role(Role.USER).isVerified(true).build());
        String token = "Bearer " + jwt.generateToken(u);
        mvc.perform(post("/api/v1/favorites").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"imdb_id\":\"" + SHAWSHANK + "\"}")).andExpect(status().is2xxSuccessful());

        JsonNode fav = json.readTree(mvc.perform(get("/api/v1/favorites").header("Authorization", token)
                .header("Accept-Language", "pl")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(fav.path(0).path("title").asText()).isEqualTo("Skazani na Shawshank");
        assertThat(fav.path(0).path("originalTitle").asText()).isEqualTo("The Shawshank Redemption");

        ChatEvent.FilmCard card = chatTools.film(SHAWSHANK, "pl").orElseThrow();
        assertThat(card.title()).isEqualTo("Skazani na Shawshank");
        assertThat(card.originalTitle()).isEqualTo("The Shawshank Redemption");
        assertThat(chatTools.film(SHAWSHANK, "en").orElseThrow().originalTitle()).isNull();
    }

    private JsonNode search(String query, String language) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/movies/advanced-search").param("query", query).param("size", "50")
                        .header("Accept-Language", language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode details(String imdbId, String language) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/movies/" + imdbId).header("Accept-Language", language))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static String firstId(JsonNode page) {
        return page.path("movies").path(0).path("imdbId").asText();
    }
}
