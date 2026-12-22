package vladyslav.stasyshyn.couple_movie.surprise;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * F-14: candidate films for Surprise Me. Both queries apply the same filters: films only, the quick constraints, and
 * nothing anyone in the scope already has: saved or rated favourites, the couple's shared list, the group's list,
 * films rated on any group list, and films they swiped left in a live swipe session.
 */
@Repository
public class SurpriseRepository {

    private final NamedParameterJdbcTemplate jdbc;
    private final String embeddingModel;

    public SurpriseRepository(NamedParameterJdbcTemplate jdbc,
                              @Value("${app.ai.embedding.model-id:}") String embeddingModel) {
        this.jdbc = jdbc;
        this.embeddingModel = embeddingModel;
    }

    /** Whose films are left out: the people, the couple's shared list (or null), the group's list (or null). */
    public record Scope(List<Long> people, String coupleKey, Long groupId) {
    }

    /**
     * Quick constraints; null or empty means "any".
     *
     * @param moodGenres lower-case genres of the chosen mood; a film needs at least one
     * @param exclude    films already shown in this run of "another one"
     */
    public record Constraints(List<String> moodGenres, Integer maxRuntime, Integer yearFrom, Integer yearTo,
                              List<String> exclude) {
    }

    public boolean vectorsEnabled() {
        return !embeddingModel.isBlank();
    }

    /**
     * Up to {@code limit} films near the blended taste, best first. The 400 films nearest the average of everyone's
     * taste vector are ranked by their distance to the person they suit least, so a film one person would dislike
     * sinks even if it suits the other perfectly.
     */
    public List<String> nearest(Scope scope, Constraints c, List<String> tastes, String average, int limit) {
        MapSqlParameterSource p = params(scope, c).addValue("model", embeddingModel).addValue("average", average)
                .addValue("limit", limit);
        StringBuilder worst = new StringBuilder("GREATEST(");
        for (int i = 0; i < tastes.size(); i++) {
            worst.append(i > 0 ? ", " : "").append("v.embedding <=> CAST(:t").append(i).append(" AS vector)");
            p.addValue("t" + i, tastes.get(i));
        }
        worst.append(')');
        // The HNSW scan returns at most ef_search rows; raise it for this transaction so the LIMIT can be met.
        jdbc.queryForObject("SELECT set_config('hnsw.ef_search', '400', true)", new MapSqlParameterSource(), String.class);
        customPlans();
        // MATERIALIZED: the 400 nearest are found once. Inlined, a plan that starts from the films re-ran the HNSW
        // scan once per matching film (R-08: minutes for a broad mood with "classic").
        return jdbc.queryForList("""
                WITH near AS MATERIALIZED (
                    SELECT v.metadata ->> 'imdb_id' AS imdb_id,\s""" + worst + """
                 AS worst
                      FROM vector_store v WHERE v.metadata ->> 'embedding_model' = :model
                     ORDER BY v.embedding <=> CAST(:average AS vector) LIMIT 400)
                SELECT m.imdb_id FROM near n JOIN movies m ON m.imdb_id = n.imdb_id
                """ + where(c, p) + """
                 GROUP BY m.imdb_id ORDER BY min(n.worst), m.imdb_id LIMIT :limit
                """, p, String.class);
    }

    /** Up to {@code limit} well-liked films, those in {@code preferGenres} (lower case) first. */
    public List<String> popular(Scope scope, Constraints c, List<String> preferGenres, int limit) {
        MapSqlParameterSource p = params(scope, c).addValue("prefer", preferGenres.toArray(String[]::new))
                .addValue("limit", limit);
        customPlans();
        return jdbc.queryForList("SELECT m.imdb_id FROM movies m" + where(c, p) + """
                 ORDER BY (m.genre_list && CAST(:prefer AS text[])) DESC, m.imdb_votes_num DESC,
                          m.imdb_rating DESC NULLS LAST, m.imdb_id
                 LIMIT :limit
                """, p, String.class);
    }

    /**
     * R-08: plan every candidate query for its own values, for this transaction only. After a few runs on one
     * connection the JDBC driver prepares the statement and Postgres may switch to a generic plan; without the values
     * it guesses one matching film and picks nested loops that took minutes on the real catalogue. Planning costs about
     * a millisecond.
     */
    private void customPlans() {
        jdbc.queryForObject("SELECT set_config('plan_cache_mode', 'force_custom_plan', true)",
                new MapSqlParameterSource(), String.class);
    }

    private static MapSqlParameterSource params(Scope s, Constraints c) {
        return new MapSqlParameterSource("people", s.people().toArray(Long[]::new))
                .addValue("coupleKey", s.coupleKey())
                .addValue("groupId", s.groupId())
                .addValue("exclude", c.exclude().toArray(String[]::new));
    }

    private static String where(Constraints c, MapSqlParameterSource p) {
        StringBuilder w = new StringBuilder("""
                 WHERE coalesce(lower(m.type), 'movie') = 'movie'
                   AND NOT (m.imdb_id = ANY(CAST(:exclude AS text[])))
                """);
        if (!c.moodGenres().isEmpty()) {
            w.append(" AND m.genre_list && CAST(:moodGenres AS text[])");
            p.addValue("moodGenres", c.moodGenres().toArray(String[]::new));
        }
        if (c.maxRuntime() != null) {
            w.append(" AND m.runtime ~ '^[0-9]{1,4} min' AND split_part(m.runtime, ' ', 1)::int <= :maxRuntime");
            p.addValue("maxRuntime", c.maxRuntime());
        }
        if (c.yearFrom() != null) {
            w.append(" AND m.year_num >= :yearFrom");
            p.addValue("yearFrom", c.yearFrom());
        }
        if (c.yearTo() != null) {
            w.append(" AND m.year_num BETWEEN 1 AND :yearTo");
            p.addValue("yearTo", c.yearTo());
        }
        // F-03 adds no SQL here: availability is filtered on the ranked pool by WatchAvailability.
        return w.append("""
                 AND NOT EXISTS (SELECT 1 FROM user_favorites f WHERE f.imdb_id = m.imdb_id
                                 AND f.user_id = ANY(CAST(:people AS bigint[])))
                 AND NOT EXISTS (SELECT 1 FROM couple_movies c WHERE c.imdb_id = m.imdb_id
                                 AND (c.couple_key = :coupleKey
                                      OR (c.user1_id = ANY(CAST(:people AS bigint[])) AND c.user1_rating > 0)
                                      OR (c.user2_id = ANY(CAST(:people AS bigint[])) AND c.user2_rating > 0)))
                 AND NOT EXISTS (SELECT 1 FROM watch_group_movies g WHERE g.imdb_id = m.imdb_id AND g.group_id = :groupId)
                 AND NOT EXISTS (SELECT 1 FROM watch_group_movie_ratings r JOIN watch_group_movies g ON g.id = r.group_movie_id
                                 WHERE g.imdb_id = m.imdb_id AND r.rating > 0
                                   AND r.user_id = ANY(CAST(:people AS bigint[])))
                 AND NOT EXISTS (SELECT 1 FROM live_swipe_swipes s
                                   JOIN live_swipe_participants lp ON lp.id = s.participant_id
                                 WHERE s.imdb_id = m.imdb_id AND NOT s.liked
                                   AND lp.user_id = ANY(CAST(:people AS bigint[])))
                """).toString();
    }
}
