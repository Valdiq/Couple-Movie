package vladyslav.stasyshyn.couple_movie.service;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vladyslav.stasyshyn.couple_movie.ai.embedding.EmbeddingProperties;
import vladyslav.stasyshyn.couple_movie.ai.embedding.FakeEmbeddingModel;
import vladyslav.stasyshyn.couple_movie.ai.embedding.ReembedResult;
import vladyslav.stasyshyn.couple_movie.entity.Movie;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phase 3 item 5: the catalogue re-embed is resumable, idempotent and never mixes models. Real Postgres + pgvector
 * (Flyway V1..V7) and Spring AI's PgVectorStore, with an offline fake embedder: no network, no model download.
 */
class AiVectorizationServiceIntegrationTest {

    private static final String MODEL = "multilingual@test";

    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg15").asCompatibleSubstituteFor("postgres"));

    static JdbcTemplate jdbc;

    FakeEmbeddingModel embedder;
    MutableClock clock;

    @BeforeAll
    static void start() {
        postgres.start();
        Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .load().migrate();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    }

    @AfterAll
    static void stop() {
        postgres.stop();
    }

    @BeforeEach
    void reset() {
        jdbc.execute("truncate table vector_store");
        jdbc.execute("delete from movies");
        embedder = new FakeEmbeddingModel(384);
        clock = new MutableClock();
        movie("tt0000001", "Before Sunrise", "Romance", "A love story in Paris between two strangers.");
        movie("tt0000002", "The Haunting", "Horror", "Ghosts haunt an old mansion at night.");
        movie("tt0000003", "Moneyball", "Drama", "A baseball manager builds a team with statistics.");
        movie("tt0000004", "Alien", "Sci-Fi", "A crew fights a creature aboard a spaceship.");
        movie("tt0000005", "Heat", "Crime", "A detective hunts a crew of bank robbers.");
    }

    @Test
    void embedsEveryFilmOnceAndASecondRunDoesNothing() {
        AiVectorizationService service = service(embedder, 2);
        assertThat(service.pendingCount()).isEqualTo(5);

        ReembedResult first = service.reembedCatalogue();
        assertThat(first).isEqualTo(new ReembedResult(MODEL, 5, 0, 0, true));
        assertThat(service.embeddedCount()).isEqualTo(5);
        assertThat(service.pendingCount()).isZero();
        assertThat(service.isReembedComplete()).isTrue();
        assertThat(jdbc.queryForList("select distinct metadata->>'embedding_model' from vector_store", String.class))
                .containsExactly(MODEL);

        int textsAfterFirst = embedder.embeddedTexts();
        ReembedResult second = service.reembedCatalogue();
        assertThat(second).isEqualTo(new ReembedResult(MODEL, 0, 0, 0, true));
        assertThat(embedder.embeddedTexts() - textsAfterFirst).as("no film embedded again").isZero();
    }

    @Test
    void oldModelVectorsAreNeverReturnedAndAreReplacedThenDeleted() {
        AiVectorizationService service = service(embedder, 2);
        String query = "love story in Paris";
        // Old all-MiniLM-L6-v2 rows: no model label. One for a catalogue film, one for a film no longer in the catalogue.
        // Both get exactly the query's vector, so an unfiltered search would rank them first.
        oldVector("tt0000002", embedder.vector(query));
        oldVector("tt9999999", embedder.vector(query));

        assertThat(service.similarImdbIds(query, 10)).as("old vectors are filtered out").isEmpty();
        assertThat(service.isReembedComplete()).isFalse();

        ReembedResult result = service.reembedCatalogue();
        assertThat(result.complete()).isTrue();
        assertThat(result.staleDeleted()).as("the orphan old vector").isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from vector_store", Long.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject(
                "select count(*) from vector_store where metadata->>'embedding_model' is distinct from ?", Long.class, MODEL))
                .isZero();
        assertThat(service.similarImdbIds(query, 10)).first().isEqualTo("tt0000001");
    }

    @Test
    void aStoppedRunResumesWhereItLeftOffWithoutRedoingWork() {
        AiVectorizationService service = service(embedder, 2);
        // Stop after the first batch (2 films), like a shutdown in the middle of the run.
        embedder.afterCall(n -> {
            if (n >= 2) {
                service.requestStop();
            }
        });
        ReembedResult partial = service.reembedCatalogue();
        assertThat(partial.complete()).isFalse();
        assertThat(partial.embedded()).isEqualTo(2);
        assertThat(service.pendingCount()).isEqualTo(3);
        assertThat(service.isReembedComplete()).isFalse();

        embedder.afterCall(n -> { });
        ReembedResult rest = service.reembedCatalogue();
        assertThat(rest.embedded()).isEqualTo(3);
        assertThat(rest.complete()).isTrue();
        assertThat(embedder.embeddedTexts()).as("each film embedded exactly once").isEqualTo(5);
    }

    @Test
    void oneFailingFilmDoesNotBlockTheOthersAndStaysPending() {
        movie("tt0000006", "Broken", "Drama", "Plot " + FakeEmbeddingModel.FAIL_MARKER);
        AiVectorizationService service = service(embedder, 4);

        ReembedResult result = service.reembedCatalogue();
        assertThat(result.embedded()).isEqualTo(5);
        assertThat(result.failed()).isEqualTo(1);
        assertThat(result.complete()).isFalse();
        assertThat(service.pendingCount()).isEqualTo(1);
    }

    @Test
    void refusesAModelWhoseVectorSizeDoesNotMatchTheColumn() {
        AiVectorizationService service = service(new FakeEmbeddingModel(768), 2);
        assertThatThrownBy(service::reembedCatalogue).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("768");
        assertThat(jdbc.queryForObject("select count(*) from vector_store", Long.class)).isZero();
    }

    @Test
    void aQueryInAnotherLanguageReachesTheEnglishFilmText() {
        AiVectorizationService service = service(embedder, 10);
        service.reembedCatalogue();
        assertThat(service.similarImdbIds("historia miłości w Paryżu", 3)).first().isEqualTo("tt0000001");
        assertThat(service.similarImdbIds("кохання, Париж", 3)).first().isEqualTo("tt0000001");
    }

    @Test
    void newFilmsEmbeddedOnDiscoveryCarryTheModelLabel() {
        AiVectorizationService service = service(embedder, 10);
        service.reembedCatalogue();
        movie("tt0000007", "Amélie", "Romance", "A shy waitress in Paris.");
        assertThat(service.isReembedComplete()).as("cached").isTrue();
        clock.advance(Duration.ofMinutes(6));
        assertThat(service.isReembedComplete()).as("cache expired, new film pending").isFalse();

        service.vectorizeMovie(Movie.builder()
                .imdbId("tt0000007").title("Amélie").year("2000").genre("Romance").plot("A shy waitress in Paris.").build());
        assertThat(service.pendingCount()).isZero();
        clock.advance(Duration.ofMinutes(6));
        assertThat(service.isReembedComplete()).isTrue();
    }

    /** Load test: recommendations look up neighbours by the film's stored vector, never embedding text again. */
    @Test
    void neighboursOfAFilmComeFromItsStoredVectorWithoutEmbedding() {
        AiVectorizationService service = service(embedder, 10);
        service.reembedCatalogue();
        oldVector("tt0000099", embedder.embed("A love story in Paris between two strangers."));
        int textsBefore = embedder.embeddedTexts();

        List<String> neighbours = service.similarToFilm("tt0000001", 4);

        assertThat(embedder.embeddedTexts()).as("no text embedded").isEqualTo(textsBefore);
        assertThat(neighbours).hasSize(4).first().isEqualTo("tt0000001");
        assertThat(neighbours).as("old-model vectors are never returned").doesNotContain("tt0000099");
        // Same ranking as embedding the film's own text, which is what the stored vector is.
        Movie film = Movie.builder().imdbId("tt0000001").title("Before Sunrise").year("2000").genre("Romance")
                .plot("A love story in Paris between two strangers.").build();
        assertThat(neighbours).isEqualTo(service.similarImdbIds(service.createDocumentFromMovie(film).getText(), 4));
    }

    @Test
    void aFilmWithoutACurrentModelVectorHasNoNeighbours() {
        AiVectorizationService service = service(embedder, 10);
        service.reembedCatalogue();
        oldVector("tt0000099", embedder.embed("Ghosts haunt an old mansion at night."));

        assertThat(service.similarToFilm("tt0000099", 5)).isEmpty();
        assertThat(service.similarToFilm("tt9999999", 5)).isEmpty();
    }

    private AiVectorizationService service(FakeEmbeddingModel model, int batchSize) {
        PgVectorStore store = PgVectorStore.builder(jdbc, model)
                .dimensions(384)
                .distanceType(PgVectorStore.PgDistanceType.COSINE_DISTANCE)
                .indexType(PgVectorStore.PgIndexType.HNSW)
                .initializeSchema(false)
                .build();
        return new AiVectorizationService(store, model, jdbc,
                new EmbeddingProperties(MODEL, false, batchSize, Duration.ofMinutes(5)), 384, clock);
    }

    private static void movie(String id, String title, String genre, String plot) {
        jdbc.update("insert into movies (imdb_id, title, year_val, genre, plot) values (?, ?, '2000', ?, ?)",
                id, title, genre, plot);
    }

    private static void oldVector(String imdbId, float[] embedding) {
        String vector = Arrays.toString(embedding).replace(" ", "");
        jdbc.update("insert into vector_store (id, content, metadata, embedding) values (?, 'old', ?::jsonb, ?::vector)",
                UUID.nameUUIDFromBytes(imdbId.getBytes()), "{\"imdb_id\":\"" + imdbId + "\"}", vector);
    }

    static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-15T00:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
