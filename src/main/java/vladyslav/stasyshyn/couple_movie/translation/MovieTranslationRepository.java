package vladyslav.stasyshyn.couple_movie.translation;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** F-13: translated film data ({@code movie_translations}) and the backfill's progress ({@code movie_tmdb_sync}). */
@Repository
public class MovieTranslationRepository {

    /** A film whose plot still has to be machine-translated into a language. */
    public record AiGap(String imdbId, String title, String plot) {
    }

    /** Films that still need a TMDB lookup: never tried, or failed fewer than {@code maxAttempts} times. */
    private static final String PENDING_TMDB = """
            FROM movies m LEFT JOIN movie_tmdb_sync s ON s.imdb_id = m.imdb_id
            WHERE s.imdb_id IS NULL OR (s.status = 'FAILED' AND s.attempts < :maxAttempts)
            """;

    private static final String PENDING_TMDB_AMONG = """
            FROM movies m LEFT JOIN movie_tmdb_sync s ON s.imdb_id = m.imdb_id
            WHERE m.imdb_id IN (:ids) AND (s.imdb_id IS NULL OR (s.status = 'FAILED' AND s.attempts < :maxAttempts))
            """;

    /**
     * Films with a usable English plot and no plot in the language, whose TMDB lookup is finished (AI only fills what
     * TMDB, which is free, does not have).
     */
    private static final String AI_GAPS = """
            FROM movies m JOIN movie_tmdb_sync s ON s.imdb_id = m.imdb_id
            WHERE (s.status IN ('DONE', 'NOT_FOUND') OR s.attempts >= :maxAttempts)
              AND m.plot IS NOT NULL AND btrim(m.plot) NOT IN ('', 'N/A')
              AND NOT EXISTS (SELECT 1 FROM movie_translations t
                              WHERE t.imdb_id = m.imdb_id AND t.language = :lang AND t.overview IS NOT NULL)
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public MovieTranslationRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Translations of the given films in one language, by IMDb id. */
    public Map<String, MovieTranslation> find(Collection<String> imdbIds, String language) {
        if (imdbIds.isEmpty() || !ContentLanguage.isTranslated(language)) {
            return Map.of();
        }
        Map<String, MovieTranslation> out = new HashMap<>();
        jdbc.query("SELECT imdb_id, language, title, overview, tagline, source FROM movie_translations"
                        + " WHERE language = :lang AND imdb_id IN (:ids)",
                new MapSqlParameterSource("lang", language).addValue("ids", imdbIds),
                rs -> {
                    out.put(rs.getString(1), new MovieTranslation(rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), MovieTranslation.Source.valueOf(rs.getString(6))));
                });
        return out;
    }

    /**
     * Stores TMDB translations. TMDB replaces TMDB and AI data, but an AI plot stays when TMDB has none, and a
     * MANUAL row is never touched.
     */
    public void saveTmdb(List<MovieTranslation> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO movie_translations (imdb_id, language, title, overview, tagline, source, updated_at)
                VALUES (:id, :lang, :title, :overview, :tagline, 'TMDB', now())
                ON CONFLICT (imdb_id, language) DO UPDATE SET
                    title = excluded.title,
                    tagline = excluded.tagline,
                    overview = coalesce(excluded.overview, movie_translations.overview),
                    source = CASE WHEN excluded.overview IS NULL AND movie_translations.overview IS NOT NULL
                                  THEN movie_translations.source ELSE 'TMDB' END,
                    updated_at = now()
                WHERE movie_translations.source <> 'MANUAL'
                """, rows.stream().map(r -> new MapSqlParameterSource()
                .addValue("id", r.imdbId()).addValue("lang", r.language()).addValue("title", r.title())
                .addValue("overview", r.overview()).addValue("tagline", r.tagline()))
                .toArray(MapSqlParameterSource[]::new));
    }

    /** Stores a machine-translated plot where the film has none in that language yet. */
    public void saveAiOverview(String imdbId, String language, String overview) {
        jdbc.update("""
                INSERT INTO movie_translations (imdb_id, language, overview, source, updated_at)
                VALUES (:id, :lang, :overview, 'AI', now())
                ON CONFLICT (imdb_id, language) DO UPDATE SET overview = excluded.overview, source = 'AI', updated_at = now()
                WHERE movie_translations.overview IS NULL AND movie_translations.source <> 'MANUAL'
                """, new MapSqlParameterSource("id", imdbId).addValue("lang", language).addValue("overview", overview));
    }

    /** The next films for the TMDB phase, most voted first. */
    public List<String> pendingTmdb(int limit, int maxAttempts) {
        return jdbc.queryForList("SELECT m.imdb_id " + PENDING_TMDB
                        + " ORDER BY m.imdb_votes_num DESC, m.imdb_id LIMIT :limit",
                new MapSqlParameterSource("limit", limit).addValue("maxAttempts", maxAttempts), String.class);
    }

    /** Which of these films still need a TMDB lookup. */
    public List<String> pendingTmdbAmong(Collection<String> imdbIds, int maxAttempts) {
        return jdbc.queryForList("SELECT m.imdb_id " + PENDING_TMDB_AMONG,
                new MapSqlParameterSource("ids", imdbIds).addValue("maxAttempts", maxAttempts), String.class);
    }

    public long pendingTmdbCount(int maxAttempts) {
        Long n = jdbc.queryForObject("SELECT count(*) " + PENDING_TMDB,
                new MapSqlParameterSource("maxAttempts", maxAttempts), Long.class);
        return n == null ? 0 : n;
    }

    /** Records the outcome of one film's TMDB lookup; a failure adds an attempt. */
    public void markSync(String imdbId, Integer tmdbId, String tmdbType, String status, String error) {
        jdbc.update("""
                INSERT INTO movie_tmdb_sync (imdb_id, tmdb_id, tmdb_type, status, attempts, last_error, updated_at)
                VALUES (:id, :tmdbId, :type, :status, CASE WHEN :status = 'FAILED' THEN 1 ELSE 0 END, :error, now())
                ON CONFLICT (imdb_id) DO UPDATE SET
                    tmdb_id = coalesce(excluded.tmdb_id, movie_tmdb_sync.tmdb_id),
                    tmdb_type = coalesce(excluded.tmdb_type, movie_tmdb_sync.tmdb_type),
                    status = excluded.status,
                    attempts = movie_tmdb_sync.attempts + excluded.attempts,
                    last_error = excluded.last_error,
                    updated_at = now()
                """, new MapSqlParameterSource("id", imdbId).addValue("tmdbId", tmdbId).addValue("type", tmdbType)
                .addValue("status", status)
                .addValue("error", error == null ? null : error.substring(0, Math.min(error.length(), 200))));
    }

    /** The TMDB id already found for a film (from an earlier, failed attempt), or null. */
    public TmdbRef knownTmdbRef(String imdbId) {
        List<TmdbRef> refs = jdbc.query("SELECT tmdb_id, tmdb_type FROM movie_tmdb_sync WHERE imdb_id = :id"
                        + " AND tmdb_id IS NOT NULL AND tmdb_type IS NOT NULL",
                new MapSqlParameterSource("id", imdbId), (rs, i) -> new TmdbRef(rs.getInt(1), rs.getString(2)));
        return refs.isEmpty() ? null : refs.get(0);
    }

    /** The next plots to machine-translate into a language, most voted first, leaving out {@code skip}. */
    public List<AiGap> aiGaps(String language, int limit, int maxAttempts, Collection<String> skip) {
        return jdbc.query("SELECT m.imdb_id, m.title, m.plot " + AI_GAPS
                        + " AND NOT (m.imdb_id = ANY (CAST(:skip AS text[])))"
                        + " ORDER BY m.imdb_votes_num DESC, m.imdb_id LIMIT :limit",
                new MapSqlParameterSource("lang", language).addValue("limit", limit)
                        .addValue("maxAttempts", maxAttempts).addValue("skip", skip.toArray(String[]::new)),
                (rs, i) -> new AiGap(rs.getString(1), rs.getString(2), rs.getString(3)));
    }

    /** The plots still to machine-translate among these films. */
    public List<AiGap> aiGapsAmong(Collection<String> imdbIds, String language, int maxAttempts) {
        return jdbc.query("SELECT m.imdb_id, m.title, m.plot " + AI_GAPS + " AND m.imdb_id IN (:ids)",
                new MapSqlParameterSource("lang", language).addValue("ids", imdbIds).addValue("maxAttempts", maxAttempts),
                (rs, i) -> new AiGap(rs.getString(1), rs.getString(2), rs.getString(3)));
    }

    /** Number of AI gaps and their total English plot length in characters (for the cost estimate). */
    public long[] aiGapSize(String language, int maxAttempts) {
        return jdbc.queryForObject("SELECT count(*), coalesce(sum(length(m.plot)), 0) " + AI_GAPS,
                new MapSqlParameterSource("lang", language).addValue("maxAttempts", maxAttempts),
                (rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)});
    }

    public long movieCount() {
        Long n = jdbc.getJdbcTemplate().queryForObject("SELECT count(*) FROM movies", Long.class);
        return n == null ? 0 : n;
    }

    /** Films per backfill status (DONE, NOT_FOUND, FAILED). */
    public Map<String, Long> syncCounts() {
        Map<String, Long> out = new LinkedHashMap<>();
        jdbc.getJdbcTemplate().query("SELECT status, count(*) FROM movie_tmdb_sync GROUP BY status ORDER BY status",
                rs -> {
                    out.put(rs.getString(1), rs.getLong(2));
                });
        return out;
    }

    /** Per language: films with a translated title, with a translated plot, and rows by source. */
    public Map<String, Map<String, Long>> languageCounts() {
        Map<String, Map<String, Long>> out = new LinkedHashMap<>();
        jdbc.getJdbcTemplate().query("""
                SELECT language, count(title) AS titles, count(overview) AS overviews,
                       count(*) FILTER (WHERE source = 'TMDB') AS tmdb, count(*) FILTER (WHERE source = 'AI') AS ai,
                       count(*) FILTER (WHERE source = 'MANUAL') AS manual
                FROM movie_translations GROUP BY language ORDER BY language
                """, rs -> {
            Map<String, Long> c = new LinkedHashMap<>();
            for (String k : List.of("titles", "overviews", "tmdb", "ai", "manual")) {
                c.put(k, rs.getLong(k));
            }
            out.put(rs.getString("language"), c);
        });
        return out;
    }
}
