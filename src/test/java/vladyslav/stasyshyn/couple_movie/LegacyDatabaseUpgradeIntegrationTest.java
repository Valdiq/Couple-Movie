package vladyslav.stasyshyn.couple_movie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * First deploy on the production copy: a database the old app created (Hibernate ddl-auto, no Flyway history)
 * with real-looking data. The app starts on it, so its own Flyway settings, the legacy-schema check and
 * Hibernate validation all run, exactly as on Cloud Run. Everything must end at the latest version with the
 * data kept, except what V2, V3, V4 and V8 are meant to clean up.
 */
@SpringBootTest
@ActiveProfiles("test")
class LegacyDatabaseUpgradeIntegrationTest {

    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"));

    static {
        POSTGRES.start();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        jdbc.execute(sql("db/legacy/pre-flyway-schema.sql"));
        jdbc.execute(sql("db/legacy/sample-data.sql"));
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    static String sql(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @MockBean
    private MovieSearchService movieSearchService;
    @MockBean
    private OmdbService omdbService;
    @MockBean
    private EmailService emailService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void baselinesAtVersionOneAndAppliesEveryLaterMigration() {
        assertThat(jdbc.queryForObject("select type from flyway_schema_history where version = '1'", String.class))
                .isEqualTo("BASELINE");
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where not success", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("select max(version::int) from flyway_schema_history", Integer.class))
                .isEqualTo(latestMigration());
    }

    @Test
    void keepsEveryRowExceptTheIntendedCleanups() {
        assertThat(count("users")).isEqualTo(6);
        assertThat(count("movies")).isEqualTo(4);
        assertThat(count("user_favorites")).isEqualTo(2);
        assertThat(count("couple_movies")).isEqualTo(1);
        assertThat(count("couple_requests")).isEqualTo(2);
        assertThat(count("auth_tokens")).isEqualTo(2);
        assertThat(count("emotion_genre_maps")).isEqualTo(2);
        assertThat(count("emotion_genres")).isEqualTo(3);
        assertThat(count("watch_groups")).isEqualTo(2);
        assertThat(count("watch_group_movies")).isEqualTo(1);
        assertThat(count("watch_group_movie_ratings")).isEqualTo(1);
        assertThat(count("watch_group_requests")).isEqualTo(2);
        assertThat(count("vector_store")).isEqualTo(2);
        // V4: the second group membership of user 1 goes, the oldest stays.
        assertThat(jdbc.queryForList("select id from watch_group_members order by id", Long.class))
                .containsExactly(1L, 3L);
    }

    @Test
    void cleansPartnerLinksEmailsAndPlansAsDesigned() {
        // V4: the mutual pair stays; the one-sided link (3 -> 2) and the self link (4 -> 4) are cleared.
        assertThat(jdbc.queryForList("select coalesce(partner_id, 0) from users order by id", Long.class))
                .containsExactly(2L, 1L, 0L, 0L, 0L, 0L);
        // V2: emails lower-cased unless two accounts differ only by case.
        assertThat(jdbc.queryForList("select email from users order by id", String.class)).containsExactly(
                "anna@example.com", "bob@example.com", "carol@example.com", "dan@example.com",
                "Dup@Example.com", "dup@example.com");
        assertThat(jdbc.queryForList("select receiver_email from couple_requests order by id", String.class))
                .containsExactly("bob@example.com", "Nobody@Example.com");
        // V8: PRO becomes SOLO, missing plans become FREE. V3: the Google account is verified, password dropped.
        assertThat(jdbc.queryForList("select subscription_plan from users order by id", String.class))
                .containsExactly("SOLO", "FREE", "FREE", "FREE", "FREE", "FREE");
        assertThat(jdbc.queryForMap("select password, is_verified, token_version from users where id = 3"))
                .containsEntry("password", null).containsEntry("is_verified", true).containsEntry("token_version", 1);
        assertThat(jdbc.queryForObject("select password from users where id = 1", String.class)).startsWith("$2a$10$");
    }

    @Test
    void keepsNonAsciiTextVectorsAndDerivesSearchColumns() {
        assertThat(jdbc.queryForObject("select first_name || ' ' || last_name from users where id = 1", String.class))
                .isEqualTo("Анна Kowalská");
        assertThat(jdbc.queryForObject("select title from watch_group_movies where id = 1", String.class))
                .isEqualTo("花樣年華");
        assertThat(jdbc.queryForObject("select name from watch_groups where id = 1", String.class))
                .isEqualTo("Kino Středa");
        assertThat(jdbc.queryForObject("select length(poster) from couple_movies", Integer.class)).isEqualTo(920);
        // V5 generated columns on existing rows.
        assertThat(jdbc.queryForMap("select title_norm, imdb_votes_num, year_num, has_win_award "
                + "from movies where imdb_id = 'tt0211915'"))
                .containsEntry("title_norm", "amelie").containsEntry("imdb_votes_num", 800000L)
                .containsEntry("year_num", 2001).containsEntry("has_win_award", true);
        assertThat(jdbc.queryForObject("select title_norm from movies where imdb_id = 'tt0405159'", String.class))
                .isEqualTo("ирония судьбы");
        // Vectors are untouched, byte for byte.
        assertThat(jdbc.queryForObject("select embedding = array_fill(0.25::real, array[384])::vector "
                + "from vector_store where id = '11111111-1111-1111-1111-111111111111'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select embedding = (select array_agg(((i % 7) - 3) / 10.0)::real[] "
                + "from generate_series(1, 384) i)::vector and metadata ->> 'title' = '花樣年華' "
                + "from vector_store where id = '22222222-2222-2222-2222-222222222222'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForList("select genre from emotion_genres where emotion_genre_map_id = 'happy' "
                + "order by genre", String.class)).containsExactly("Animation", "Comedy");
    }

    @Test
    void identityColumnsContinueAfterExistingIds() {
        Long id = jdbc.queryForObject("insert into users (email, is_verified) values ('new@example.com', true) "
                + "returning id", Long.class);
        jdbc.update("delete from users where id = ?", id);
        assertThat(id).isEqualTo(7L);
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    private static int latestMigration() {
        try {
            int max = 0;
            for (var r : new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
                    .getResources("classpath:db/migration/V*__*.sql")) {
                max = Math.max(max, Integer.parseInt(r.getFilename().substring(1, r.getFilename().indexOf("__"))));
            }
            return max;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
