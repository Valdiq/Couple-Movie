package vladyslav.stasyshyn.couple_movie.skips;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** F-09: skip events. Every query is scoped to one user id; nothing here reads another user's skips. */
@Repository
public class SkipRepository {

    private final NamedParameterJdbcTemplate jdbc;
    private final String embeddingModel;

    public SkipRepository(NamedParameterJdbcTemplate jdbc,
                          @Value("${app.ai.embedding.model-id:}") String embeddingModel) {
        this.jdbc = jdbc;
        this.embeddingModel = embeddingModel;
    }

    /** One skip, with the genres of the film (lower case, empty when the film is not in the catalogue). */
    public record Event(String imdbId, Instant at, Set<String> genres) {
    }

    public void insert(long userId, String imdbId, SkipSource source, Instant at) {
        jdbc.update("INSERT INTO skip_events (user_id, imdb_id, source, created_at) VALUES (:u, :i, :s, :at)",
                params(userId).addValue("i", imdbId).addValue("s", source.name()).addValue("at", Timestamp.from(at)));
    }

    /** Imported low ratings: once per film, however often the same history is imported. */
    public void insertOnce(long userId, Collection<String> imdbIds, SkipSource source, Instant at) {
        if (imdbIds.isEmpty()) {
            return;
        }
        jdbc.update("""
                INSERT INTO skip_events (user_id, imdb_id, source, created_at)
                SELECT :u, i, :s, :at FROM unnest(CAST(:ids AS text[])) i
                 WHERE NOT EXISTS (SELECT 1 FROM skip_events k WHERE k.user_id = :u AND k.imdb_id = i AND k.source = :s)
                """, params(userId).addValue("ids", imdbIds.toArray(String[]::new)).addValue("s", source.name())
                .addValue("at", Timestamp.from(at)));
    }

    public int delete(long userId, String imdbId, SkipSource source) {
        return jdbc.update("DELETE FROM skip_events WHERE user_id = :u AND imdb_id = :i AND source = :s",
                params(userId).addValue("i", imdbId).addValue("s", source.name()));
    }

    public int deleteAll(long userId) {
        return jdbc.update("DELETE FROM skip_events WHERE user_id = :u", params(userId));
    }

    public int deleteOlderThan(Instant cutoff) {
        return jdbc.update("DELETE FROM skip_events WHERE created_at < :c",
                new MapSqlParameterSource("c", Timestamp.from(cutoff)));
    }

    /** Skip counts per source since {@code since}. */
    public Map<String, Integer> countsBySource(long userId, Instant since) {
        Map<String, Integer> out = new LinkedHashMap<>();
        jdbc.query("SELECT source, count(*) AS n FROM skip_events WHERE user_id = :u AND created_at >= :since "
                        + "GROUP BY source", params(userId).addValue("since", Timestamp.from(since)),
                rs -> {
                    out.put(rs.getString("source"), rs.getInt("n"));
                });
        return out;
    }

    public int hideDays(long userId) {
        Integer days = jdbc.queryForObject("SELECT skip_hide_days FROM users WHERE id = :u", params(userId), Integer.class);
        return days == null ? 0 : days;
    }

    public void setHideDays(long userId, int days) {
        jdbc.update("UPDATE users SET skip_hide_days = :d WHERE id = :u", params(userId).addValue("d", days));
    }

    /** The most recent skips since {@code since}, newest first. */
    public List<Event> recent(long userId, Instant since, int limit) {
        return jdbc.query("""
                SELECT k.imdb_id, k.created_at, m.genre_list FROM skip_events k
                  LEFT JOIN movies m ON m.imdb_id = k.imdb_id
                 WHERE k.user_id = :u AND k.created_at >= :since
                 ORDER BY k.created_at DESC, k.id DESC LIMIT :limit
                """, params(userId).addValue("since", Timestamp.from(since)).addValue("limit", limit),
                (rs, i) -> new Event(rs.getString(1), rs.getTimestamp(2).toInstant(), genres(rs.getArray(3))));
    }

    /** Lower-case genres per catalogue film. */
    public Map<String, Set<String>> genres(Collection<String> imdbIds) {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        if (imdbIds.isEmpty()) {
            return out;
        }
        jdbc.query("SELECT imdb_id, genre_list FROM movies WHERE imdb_id = ANY(CAST(:ids AS text[]))",
                new MapSqlParameterSource("ids", imdbIds.toArray(String[]::new)),
                rs -> {
                    out.put(rs.getString(1), genres(rs.getArray(2)));
                });
        return out;
    }

    public boolean vectorsEnabled() {
        return !embeddingModel.isBlank();
    }

    /** Cosine similarity of each candidate to each skipped film, current embedding model only: candidate to skip to sim. */
    public Map<String, Map<String, Double>> similarities(Collection<String> candidates, Collection<String> skipped) {
        Map<String, Map<String, Double>> out = new LinkedHashMap<>();
        if (candidates.isEmpty() || skipped.isEmpty() || !vectorsEnabled()) {
            return out;
        }
        jdbc.query("""
                WITH c AS (SELECT DISTINCT ON (metadata ->> 'imdb_id') metadata ->> 'imdb_id' AS id, embedding
                             FROM vector_store WHERE metadata ->> 'embedding_model' = :model
                              AND metadata ->> 'imdb_id' = ANY(CAST(:candidates AS text[]))),
                     s AS (SELECT DISTINCT ON (metadata ->> 'imdb_id') metadata ->> 'imdb_id' AS id, embedding
                             FROM vector_store WHERE metadata ->> 'embedding_model' = :model
                              AND metadata ->> 'imdb_id' = ANY(CAST(:skipped AS text[])))
                SELECT c.id, s.id, 1 - (c.embedding <=> s.embedding) FROM c CROSS JOIN s
                """, new MapSqlParameterSource("model", embeddingModel)
                        .addValue("candidates", candidates.toArray(String[]::new))
                        .addValue("skipped", skipped.toArray(String[]::new)),
                rs -> {
                    out.computeIfAbsent(rs.getString(1), k -> new LinkedHashMap<>()).put(rs.getString(2), rs.getDouble(3));
                });
        return out;
    }

    private static Set<String> genres(Array array) throws java.sql.SQLException {
        if (array == null) {
            return Set.of();
        }
        return Arrays.stream((String[]) array.getArray()).filter(g -> g != null && !g.isBlank())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static MapSqlParameterSource params(long userId) {
        return new MapSqlParameterSource("u", userId);
    }
}
