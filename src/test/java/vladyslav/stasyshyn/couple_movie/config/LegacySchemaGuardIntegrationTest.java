package vladyslav.stasyshyn.couple_movie.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The check that runs before Flyway baselines a database that has tables but no history. */
class LegacySchemaGuardIntegrationTest {

    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"));
    private static final AtomicInteger DBS = new AtomicInteger();

    @BeforeAll
    static void start() {
        POSTGRES.start();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void shapeFileMatchesWhatV1Creates() throws IOException {
        DataSource ds = newDatabase();
        new JdbcTemplate(ds).execute(sql("db/migration/V1__baseline.sql"));
        String actual = LegacySchemaGuard.Shape.read(new JdbcTemplate(ds)).format();
        String file = sql(LegacySchemaGuard.SHAPE_RESOURCE).replaceAll("(?m)^#.*\n", "");
        if (!actual.equals(file)) {
            Files.writeString(Path.of("target/v1-shape.txt"), actual);
        }
        assertThat(file).as("regenerate from target/v1-shape.txt").isEqualTo(actual);
    }

    @Test
    void oldAppSchemaPasses() {
        DataSource ds = legacyDatabase();
        LegacySchemaGuard.checkBeforeBaseline(ds);
        assertThat(LegacySchemaGuard.problems(LegacySchemaGuard.expected(),
                LegacySchemaGuard.Shape.read(new JdbcTemplate(ds)), new JdbcTemplate(ds))).isEmpty();
    }

    /** Leftovers of earlier ddl-auto=update runs (found by replaying every entity version since March 2026). */
    @Test
    void knownHarmlessDriftPassesAndMigrates() {
        DataSource ds = legacyDatabase();
        new JdbcTemplate(ds).execute("""
                alter table movies add column year varchar(255);
                create table user_movie_status (id bigint primary key, user_id bigint not null references users,
                    imdb_id varchar(255) not null, status varchar(255) not null);
                alter table watch_group_requests alter column invited_by_owner set not null;
                alter table couple_movies drop constraint couple_movies_watch_status_check;
                alter table user_favorites drop constraint user_favorites_watch_status_check;
                """);
        migrateLikeTheApp(ds);
        assertThat(new JdbcTemplate(ds).queryForObject(
                "select count(*) from flyway_schema_history where success", Integer.class)).isGreaterThan(10);
    }

    @Test
    void wrongVectorTableStopsBeforeAnyMigration() {
        DataSource ds = legacyDatabase();
        // What Spring AI initialize-schema made in April 2026, before the 384-dimension rebuild.
        new JdbcTemplate(ds).execute("""
                drop table vector_store;
                create table vector_store (id uuid primary key, content text, metadata json, embedding vector(768));
                """);
        assertRefused(ds, "vector_store.embedding is vector(768), V1 has vector(384)",
                "vector_store.metadata is json, V1 has jsonb");
    }

    @Test
    void missingTablesColumnsAndBadValuesStopBeforeAnyMigration() {
        DataSource ds = legacyDatabase();
        new JdbcTemplate(ds).execute("""
                drop table emotion_genres;
                alter table users drop column google_id;
                alter table couple_movies drop constraint couple_movies_watch_status_check;
                insert into couple_movies (couple_key, imdb_id, watch_status) values ('1_2', 'tt1', 'DROPPED');
                alter table auth_tokens add column legacy_flag boolean not null;
                """);
        assertRefused(ds, "missing table emotion_genres", "missing column users.google_id",
                "couple_movies.watch_status has 1 rows with a value outside [PLAN_TO_WATCH, WATCHED, WATCHLIST]",
                "extra column auth_tokens.legacy_flag is not null without a default");
    }

    @Test
    void emptyAndAlreadyMigratedDatabasesAreNotChecked() {
        DataSource empty = newDatabase();
        LegacySchemaGuard.checkBeforeBaseline(empty);
        migrateLikeTheApp(empty);
        // Now it has history: the check is skipped even though the schema has moved past V1.
        LegacySchemaGuard.checkBeforeBaseline(empty);
    }

    private static void assertRefused(DataSource ds, String... messages) {
        assertThatThrownBy(() -> migrateLikeTheApp(ds))
                .isInstanceOf(IllegalStateException.class)
                .message().contains(messages);
        assertThat(new JdbcTemplate(ds).queryForObject(
                "select to_regclass('flyway_schema_history') is null", Boolean.class)).isTrue();
    }

    /** The app's settings (application.yml) and its migration strategy. */
    private static void migrateLikeTheApp(DataSource ds) {
        Flyway flyway = Flyway.configure().dataSource(ds).baselineOnMigrate(true).baselineVersion("1")
                .group(true).load();
        new FlywayConfiguration().legacyCheckingMigrationStrategy().migrate(flyway);
    }

    private static DataSource legacyDatabase() {
        DataSource ds = newDatabase();
        new JdbcTemplate(ds).execute(sql("db/legacy/pre-flyway-schema.sql"));
        return ds;
    }

    private static DataSource newDatabase() {
        String name = "guard_" + DBS.incrementAndGet();
        DriverManagerDataSource admin = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        new JdbcTemplate(admin).execute("create database " + name);
        return new DriverManagerDataSource(POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + name),
                POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static String sql(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
