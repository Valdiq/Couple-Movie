package vladyslav.stasyshyn.couple_movie.service;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.ai.embedding.EmbeddingProperties;
import vladyslav.stasyshyn.couple_movie.ai.embedding.ReembedResult;
import vladyslav.stasyshyn.couple_movie.entity.Movie;

import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The catalogue's vector index (pgvector {@code vector_store}).
 * <p>
 * Phase 3 item 5: every vector carries the label of the model that produced it ({@code metadata.embedding_model},
 * {@link EmbeddingProperties#modelId()}). Searches only read vectors of the current model, so vectors of an older
 * model are never compared with a query embedded by the new one. {@link #reembedCatalogue()} embeds every film that
 * has no current-model vector yet, in batches ordered by imdb_id: it is resumable (stop at any point, the next run
 * continues), idempotent (a finished catalogue gives an empty run) and overwrites old vectors in place (same id).
 * Once nothing is left, vectors of other models are deleted.
 */
@Service
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@Slf4j
public class AiVectorizationService {

    static final String MODEL_KEY = "embedding_model";

    private static final String MOVIE_COLUMNS = "m.imdb_id, m.title, m.year_val, m.type, m.genre, m.director, m.actors, m.plot, m.seasons, m.networks";
    private static final String NO_CURRENT_VECTOR = """
            not exists (select 1 from vector_store v
                        where v.metadata->>'imdb_id' = m.imdb_id and v.metadata->>'embedding_model' = ?)""";
    private static final String NEXT_BATCH_SQL = "select " + MOVIE_COLUMNS + " from movies m where m.imdb_id > ? and "
            + NO_CURRENT_VECTOR + " order by m.imdb_id limit ?";
    private static final String PENDING_SQL = "select count(*) from movies m where " + NO_CURRENT_VECTOR;
    private static final String EMBEDDED_SQL = "select count(*) from vector_store where metadata->>'embedding_model' = ?";
    private static final String DELETE_STALE_SQL =
            "delete from vector_store where metadata->>'embedding_model' is distinct from ?";

    private static final int MAX_NEIGHBOURS = 500;
    /** Neighbours of one film by its stored vector (HNSW index scan per seed row); no vector gives no rows. */
    private static final String SIMILAR_TO_FILM_SQL = """
            select n.id from (select s.embedding from vector_store s
                               where s.metadata ->> 'imdb_id' = ? and s.metadata ->> 'embedding_model' = ?
                               limit 1) seed
            cross join lateral (select v.metadata ->> 'imdb_id' as id, v.embedding <=> seed.embedding as d
                                  from vector_store v where v.metadata ->> 'embedding_model' = ?
                                 order by v.embedding <=> seed.embedding limit ?) n
             where n.id is not null
             order by n.d""";

    private static final RowMapper<Movie> MOVIE_ROW = (rs, i) -> Movie.builder()
            .imdbId(rs.getString("imdb_id"))
            .title(rs.getString("title"))
            .year(rs.getString("year_val"))
            .type(rs.getString("type"))
            .seasons((Integer) rs.getObject("seasons"))
            .networks(rs.getString("networks"))
            .genre(rs.getString("genre"))
            .director(rs.getString("director"))
            .actors(rs.getString("actors"))
            .plot(rs.getString("plot"))
            .build();

    private final VectorStore vectorStore;
    private final EmbeddingModel embeddingModel;
    private final JdbcTemplate jdbcTemplate;
    private final EmbeddingProperties properties;
    private final int dimensions;
    private final Clock clock;
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);

    private volatile Boolean complete;
    private volatile Instant completeCheckedAt = Instant.EPOCH;

    @Autowired
    public AiVectorizationService(VectorStore vectorStore, EmbeddingModel embeddingModel, JdbcTemplate jdbcTemplate,
                                  EmbeddingProperties properties,
                                  @Value("${spring.ai.vectorstore.pgvector.dimensions:384}") int dimensions) {
        this(vectorStore, embeddingModel, jdbcTemplate, properties, dimensions, Clock.systemUTC());
    }

    AiVectorizationService(VectorStore vectorStore, EmbeddingModel embeddingModel, JdbcTemplate jdbcTemplate,
                           EmbeddingProperties properties, int dimensions, Clock clock) {
        this.vectorStore = vectorStore;
        this.embeddingModel = embeddingModel;
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
        this.dimensions = dimensions;
        this.clock = clock;
    }

    public String modelId() {
        return properties.modelId();
    }

    /**
     * Embeds every catalogue film that has no vector from the current model. Safe to run again at any time.
     *
     * @throws IllegalStateException if the model's vector size differs from the {@code vector_store} column
     */
    public ReembedResult reembedCatalogue() {
        int modelDimensions = embeddingModel.dimensions();
        if (modelDimensions != dimensions) {
            throw new IllegalStateException("Embedding model '" + modelId() + "' returns " + modelDimensions
                    + " dimensions but vector_store.embedding has " + dimensions + "; refusing to re-embed.");
        }
        stopRequested.set(false);
        log.info("Re-embed: model {}, {} films pending.", modelId(), pendingCount());

        String lastId = "";
        int embedded = 0;
        int failed = 0;
        while (!stopRequested.get()) {
            List<Movie> batch = jdbcTemplate.query(NEXT_BATCH_SQL, MOVIE_ROW, lastId, modelId(), properties.batchSize());
            if (batch.isEmpty()) {
                break;
            }
            lastId = batch.get(batch.size() - 1).getImdbId();
            int stored = store(batch);
            embedded += stored;
            failed += batch.size() - stored;
            log.info("Re-embed: {} films embedded, {} failed so far (last {}).", embedded, failed, lastId);
        }

        boolean done = !stopRequested.get() && pendingCount() == 0;
        int stale = done ? jdbcTemplate.update(DELETE_STALE_SQL, modelId()) : 0;
        complete = done;
        completeCheckedAt = clock.instant();
        log.info("Re-embed {}: {} embedded, {} failed, {} stale vectors deleted.",
                done ? "complete" : "stopped early (run it again to continue)", embedded, failed, stale);
        return new ReembedResult(modelId(), embedded, failed, stale, done);
    }

    /** Asks a running {@link #reembedCatalogue()} to stop after its current batch (it resumes on the next run). */
    @PreDestroy
    public void requestStop() {
        stopRequested.set(true);
    }

    /** Catalogue films without a current-model vector. */
    public long pendingCount() {
        Long n = jdbcTemplate.queryForObject(PENDING_SQL, Long.class, modelId());
        return n == null ? 0 : n;
    }

    /** Vectors from the current model. */
    public long embeddedCount() {
        Long n = jdbcTemplate.queryForObject(EMBEDDED_SQL, Long.class, modelId());
        return n == null ? 0 : n;
    }

    /**
     * True once every catalogue film has a current-model vector (cached for {@code coverage-cache-ttl}). While it is
     * false, callers add plain text-search results so films not yet re-embedded can still be found.
     */
    public boolean isReembedComplete() {
        Instant now = clock.instant();
        Boolean cached = complete;
        if (cached == null || now.isAfter(completeCheckedAt.plus(properties.coverageCacheTtl()))) {
            cached = pendingCount() == 0;
            complete = cached;
            completeCheckedAt = now;
        }
        return cached;
    }

    /** imdb_ids of the films closest to {@code query}, best first, using only current-model vectors. */
    public List<String> similarImdbIds(String query, int topK) {
        List<Document> documents = vectorStore.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(topK)
                .filterExpression(new FilterExpressionBuilder().eq(MODEL_KEY, modelId()).build())
                .build());
        if (documents == null) {
            return List.of();
        }
        return documents.stream()
                .map(doc -> (String) doc.getMetadata().get("imdb_id"))
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * imdb_ids of the films closest to the catalogue film {@code imdbId}, best first (the film itself included),
     * using its stored current-model vector; empty when the film has no such vector yet.
     * <p>
     * Load test: recommendations used to embed a text for every seed film on the request thread (the ONNX model)
     * and fetch whole rows (text and vector) through {@link #similarImdbIds}. The film's own vector is already in
     * the index, so this is a single query that returns ids only. hnsw.ef_search is raised to {@code topK} for this
     * transaction, because an HNSW scan returns at most ef_search rows (default 40).
     */
    public List<String> similarToFilm(String imdbId, int topK) {
        int limit = Math.max(1, Math.min(topK, MAX_NEIGHBOURS));
        return jdbcTemplate.execute((ConnectionCallback<List<String>>) con -> {
            boolean autoCommit = con.getAutoCommit();
            if (autoCommit) {
                con.setAutoCommit(false);
            }
            try {
                try (Statement st = con.createStatement()) {
                    st.execute("SET LOCAL hnsw.ef_search = " + Math.max(limit, 40));
                }
                List<String> ids = new ArrayList<>(limit);
                try (PreparedStatement ps = con.prepareStatement(SIMILAR_TO_FILM_SQL)) {
                    ps.setString(1, imdbId);
                    ps.setString(2, modelId());
                    ps.setString(3, modelId());
                    ps.setInt(4, limit);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            ids.add(rs.getString(1));
                        }
                    }
                }
                if (autoCommit) {
                    con.commit();
                }
                return ids;
            } catch (SQLException | RuntimeException e) {
                if (autoCommit) {
                    con.rollback();
                }
                throw e;
            } finally {
                if (autoCommit) {
                    con.setAutoCommit(true);
                }
            }
        });
    }

    /**
     * Vectorizes a single movie and adds it to the vector store.
     * This is used during JIT synchronization when a new movie is discovered.
     */
    public void vectorizeMovie(Movie movie) {
        try {
            vectorStore.add(List.of(createDocumentFromMovie(movie)));
        } catch (Exception e) {
            log.error("AI: Failed to vectorize movie '{}'.", movie.getTitle(), e);
        }
    }

    /** Stores one batch; if the batch fails, retries film by film so one bad film does not block the rest. */
    private int store(List<Movie> batch) {
        try {
            vectorStore.add(batch.stream().map(this::createDocumentFromMovie).toList());
            return batch.size();
        } catch (RuntimeException batchError) {
            log.warn("Re-embed: batch failed ({}); retrying film by film.", batchError.getMessage());
        }
        int stored = 0;
        for (Movie movie : batch) {
            try {
                vectorStore.add(List.of(createDocumentFromMovie(movie)));
                stored++;
            } catch (RuntimeException e) {
                log.warn("Re-embed: film {} failed: {}", movie.getImdbId(), e.getMessage());
            }
        }
        return stored;
    }

    Document createDocumentFromMovie(Movie movie) {
        String aiContent = String.format(
                "Title: %s\nYear: %s\nGenres: %s\nDirector: %s\nActors: %s\nPlot: %s",
                movie.getTitle(),
                movie.getYear(),
                movie.getGenre(),
                movie.getDirector(),
                movie.getActors(),
                movie.getPlot()
        ) + seriesText(movie);

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("imdb_id", movie.getImdbId());
        metadata.put("title", movie.getTitle());
        metadata.put("year_val", movie.getYear() != null ? movie.getYear() : "N/A");
        metadata.put(MODEL_KEY, modelId());

        return new Document(
                UUID.nameUUIDFromBytes(movie.getImdbId().getBytes(StandardCharsets.UTF_8)).toString(),
                aiContent,
                metadata
        );
    }

    /**
     * F-10: series say so in their embedded text ("a TV series about ..." queries then find them); films keep the
     * exact text they had, so their vectors stay valid.
     */
    public static String seriesText(Movie movie) {
        if (!"series".equalsIgnoreCase(movie.getType())) {
            return "";
        }
        StringBuilder out = new StringBuilder("\nType: TV series");
        if (movie.getSeasons() != null) {
            out.append(", ").append(movie.getSeasons()).append(movie.getSeasons() == 1 ? " season" : " seasons");
        }
        if (movie.getNetworks() != null && !movie.getNetworks().isBlank()) {
            out.append("\nNetworks: ").append(movie.getNetworks());
        }
        return out.toString();
    }
}
