package vladyslav.stasyshyn.couple_movie;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.schedule.DatabaseActivity;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.service.MovieSearchService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * IMP-10: S-07/D-15 (Flyway owns the schema, Hibernate only validates it) and S-06 (public health, nothing else).
 * The context only starts if V1__baseline.sql matches every entity, because ddl-auto is "validate".
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureMockMvc
class FlywayAndHealthIntegrationTest {

    private static final DockerImageName PGVECTOR =
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres");

    @Container
    @SuppressWarnings("resource")
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PGVECTOR);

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
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private DatabaseActivity activity;

    @Test
    void freshDatabaseIsMigratedByFlyway() {
        Integer applied = jdbcTemplate.queryForObject(
                "select count(*) from flyway_schema_history where version = '1' and success", Integer.class);
        assertThat(applied).isEqualTo(1);
    }

    @Test
    void vectorStoreTableAndIndexComeFromTheMigration() {
        String type = jdbcTemplate.queryForObject(
                "select format_type(atttypid, atttypmod) from pg_attribute "
                        + "where attrelid = 'vector_store'::regclass and attname = 'embedding'", String.class);
        assertThat(type).isEqualTo("vector(384)");
        Integer index = jdbcTemplate.queryForObject(
                "select count(*) from pg_indexes where indexname = 'vector_store_embedding_idx'", Integer.class);
        assertThat(index).isEqualTo(1);
    }

    @Test
    void existingDatabaseWithoutFlywayHistoryIsBaselinedNotRecreated() throws Exception {
        // Simulate a production database that Hibernate ddl-auto created before Flyway existed.
        jdbcTemplate.execute("create database legacy_db");
        String legacyUrl = postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/legacy_db");
        DriverManagerDataSource legacy =
                new DriverManagerDataSource(legacyUrl, postgres.getUsername(), postgres.getPassword());
        JdbcTemplate legacyJdbc = new JdbcTemplate(legacy);
        legacyJdbc.execute(new ClassPathResource("db/migration/V1__baseline.sql")
                .getContentAsString(StandardCharsets.UTF_8));
        legacyJdbc.update("insert into users (email, is_verified) values ('Kept@Example.com', true)");
        // Two accounts that differ only by case: V2 must not merge or break them.
        legacyJdbc.update("insert into users (email, is_verified) values ('Dup@Example.com', true)");
        legacyJdbc.update("insert into users (email, is_verified) values ('dup@example.com', true)");
        // IMP-08: races left a one-sided partner link and a user in two groups; V4 cleans them up.
        legacyJdbc.update("insert into users (id, email, is_verified) values (100, 'a@example.com', true), "
                + "(101, 'b@example.com', true), (102, 'c@example.com', true)");
        legacyJdbc.update("update users set partner_id = 101 where id in (100, 102)");
        legacyJdbc.update("update users set partner_id = 100 where id = 101");
        // IMP-14: V8 maps the old Pro flag to Solo, so paying users stay upgraded.
        legacyJdbc.update("update users set subscription_plan = 'PRO' where id = 101");
        legacyJdbc.update("update users set subscription_plan = 'FREE' where id = 102");
        legacyJdbc.update("insert into watch_group_members (id, group_id, user_id) values (1, 1, 100), (2, 2, 100)");
        // IMP-11 (F-15): V5 derives search columns from existing rows, including messy OMDb values.
        legacyJdbc.update("insert into movies (imdb_id, title, genre, imdb_votes, year_val, awards) values "
                + "('tt1', 'Amélie', 'Comedy, Romance', '800,000', '2001', 'Won 1 BAFTA'), "
                + "('tt2', 'Odd', 'N/A', 'N/A', '199x', null)");

        Flyway flyway = Flyway.configure()
                .dataSource(legacy)
                .baselineOnMigrate(true)
                .baselineVersion("1")
                .load();
        flyway.migrate();

        assertThat(legacyJdbc.queryForObject("select count(*) from users", Integer.class)).isEqualTo(6);
        assertThat(legacyJdbc.queryForObject("select partner_id from users where id = 102", Long.class)).isNull();
        assertThat(legacyJdbc.queryForObject("select partner_id from users where id = 100", Long.class)).isEqualTo(101L);
        assertThat(legacyJdbc.queryForList("select group_id from watch_group_members where user_id = 100", Long.class))
                .containsExactly(1L);
        // Later migrations still run on top of the baseline; V2 lower-cases emails (IMP-03, D-22).
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("27");
        assertThat(legacyJdbc.queryForObject("select subscription_plan from users where id = 101", String.class))
                .isEqualTo("SOLO");
        assertThat(legacyJdbc.queryForObject("select subscription_plan from users where id = 102", String.class))
                .isEqualTo("FREE");
        assertThat(legacyJdbc.queryForObject("select subscription_plan from users where id = 100", String.class))
                .isEqualTo("FREE");
        assertThat(legacyJdbc.queryForObject("select count(*) from users where subscription_plan not in "
                + "('FREE', 'SOLO', 'DUO')", Integer.class)).isZero();
        assertThat(legacyJdbc.queryForMap("select title_norm, imdb_votes_num, year_num, has_win_award, "
                + "array_to_string(genre_list, '|') as genres from movies where imdb_id = 'tt1'"))
                .containsEntry("title_norm", "amelie").containsEntry("imdb_votes_num", 800000L)
                .containsEntry("year_num", 2001).containsEntry("has_win_award", true)
                .containsEntry("genres", "comedy|romance");
        assertThat(legacyJdbc.queryForMap("select imdb_votes_num, year_num, has_win_award, "
                + "cardinality(genre_list) as genres from movies where imdb_id = 'tt2'"))
                .containsEntry("imdb_votes_num", 0L).containsEntry("year_num", 0)
                .containsEntry("has_win_award", false).containsEntry("genres", 0);
        assertThat(legacyJdbc.queryForList("select email from users", String.class))
                .containsExactlyInAnyOrder("Dup@Example.com", "dup@example.com", "kept@example.com",
                        "a@example.com", "b@example.com", "c@example.com");
        assertThat(legacyJdbc.queryForObject(
                "select type from flyway_schema_history where version = '1'", String.class)).isEqualTo("BASELINE");
    }

    @Test
    void healthIsPublicAndShowsNoDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("postgres"))));
    }

    @Test
    void livenessIsPublicAndDoesNotTouchTheDatabase() throws Exception {
        Instant before = activity.lastUse();
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}", JsonCompareMode.STRICT));
        assertThat(activity.lastUse()).isEqualTo(before);
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        assertThat(activity.lastUse()).as("the full health check does").isAfter(before);
    }

    @Test
    void otherActuatorEndpointsAreNotReachable() throws Exception {
        for (String path : new String[] {"/actuator/env", "/actuator/beans", "/actuator/heapdump", "/actuator/info"}) {
            int code = mockMvc.perform(get(path)).andReturn().getResponse().getStatus();
            assertThat(code).as(path).isNotEqualTo(200);
        }
    }
}
