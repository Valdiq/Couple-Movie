package vladyslav.stasyshyn.couple_movie.liveswipe;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.series.ContentType;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * F-02: builds the deck of a live swipe session from the catalogue, once, when the session starts.
 *
 * <ol>
 *   <li>Taste: each person's favourites (and the films they put on the shared list) are averaged into one vector per
 *   person from the stored catalogue embeddings (current model only), then the people's vectors are averaged, so
 *   each person counts equally however many favourites they have. No embedding model runs here, so this also works
 *   while the AI features are off; without vectors the deck comes from popular films only.</li>
 *   <li>Candidates: the films nearest that taste (pgvector HNSW), then filtered: films only, the session filters,
 *   and nothing anyone in the session has already watched or rated. F-09: films the person starting the session
 *   skipped recently are left out, and films near their skips or of genres they skip often are ranked lower.</li>
 *   <li>Order: picks are drawn from the best {@code 2 x size} candidates and shuffled by a hash of the session id, so
 *   two sessions of the same couple differ while everyone in one session sees the same cards in the same order
 *   (the deck is stored, the order never changes). Popular films fill a deck the taste could not fill.</li>
 * </ol>
 */
@Component
public class DeckBuilder {

    private final NamedParameterJdbcTemplate jdbc;
    private final String embeddingModel;
    private final SkipService skips;

    public DeckBuilder(NamedParameterJdbcTemplate jdbc,
                       @Value("${app.ai.embedding.model-id:}") String embeddingModel, SkipService skips) {
        this.jdbc = jdbc;
        this.embeddingModel = embeddingModel;
        this.skips = skips;
    }

    /**
     * Who the deck is for and what it may contain.
     *
     * @param people     user ids whose tastes count and whose watched films are left out
     * @param coupleKey  the couple's shared list (taste and watched films), or null
     * @param groupId    the group's list (taste and watched films), or null
     * @param genres     lower-case genres; a film needs at least one (empty = any)
     * @param moodGenres lower-case genres of the chosen mood; a film needs at least one (empty = any)
     * @param yearFrom   earliest year, or null
     * @param yearTo     latest year, or null
     * @param maxRuntime longest runtime in minutes (an episode for a series), or null
     * @param content    F-10: films (the default), series or both
     */
    public record Request(List<Long> people, String coupleKey, Long groupId, List<String> genres,
                          List<String> moodGenres, Integer yearFrom, Integer yearTo, Integer maxRuntime,
                          ContentType content) {
        public Request {
            content = content == null ? ContentType.MOVIE : content;
        }
    }

    /** @param learner the user starting the session, whose skips (F-09) hide and rank films; nobody else's count */
    public List<String> build(UUID sessionId, Request r, int size, long learner) {
        SkipService.Profile skipped = skips.profile(learner);
        Set<String> deck = new LinkedHashSet<>();
        String taste = tasteVector(r);
        if (taste != null) {
            deck.addAll(pick(sessionId, r, size, nearest(taste, size * 8), skipped));
        }
        if (deck.size() < size) {
            List<String> popular = pick(sessionId, r, size * 2, null, skipped);
            for (String id : popular) {
                if (deck.size() >= size) {
                    break;
                }
                deck.add(id);
            }
        }
        return new ArrayList<>(deck);
    }

    /**
     * F-14: the deck with {@code seed} on the first card, still at most {@code size} cards. The seed must be a film in
     * the catalogue (404 otherwise); it is shown even if the filters would have left it out, because it was chosen.
     */
    public List<String> seedFirst(List<String> deck, String seed, int size) {
        Boolean film = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM movies m WHERE m.imdb_id = :id
                               AND coalesce(lower(m.type), 'movie') IN ('movie', 'series'))
                """, new MapSqlParameterSource("id", seed), Boolean.class);
        if (!Boolean.TRUE.equals(film)) {
            throw new ResourceNotFoundException("Film not found");
        }
        List<String> out = new ArrayList<>();
        out.add(seed);
        deck.stream().filter(id -> !id.equals(seed)).limit(Math.max(0, size - 1)).forEach(out::add);
        return out;
    }

    /** The people's average taste as pgvector text, or null when nobody has a film with a current vector. */
    String tasteVector(Request r) {
        if (embeddingModel.isBlank()) {
            return null;
        }
        return jdbc.queryForObject("""
                WITH seeds AS (
                    SELECT f.user_id AS who, f.imdb_id FROM user_favorites f
                     WHERE f.user_id = ANY(CAST(:people AS bigint[]))
                       AND (f.user_rating IS NULL OR f.user_rating >= 3)
                    UNION
                    SELECT c.added_by_user_id, c.imdb_id FROM couple_movies c WHERE c.couple_key = :coupleKey
                    UNION
                    SELECT g.added_by_user_id, g.imdb_id FROM watch_group_movies g WHERE g.group_id = :groupId
                ), per_person AS (
                    SELECT avg(v.embedding) AS taste FROM seeds s
                      JOIN vector_store v ON v.metadata ->> 'imdb_id' = s.imdb_id
                                         AND v.metadata ->> 'embedding_model' = :model
                     WHERE s.who = ANY(CAST(:people AS bigint[]))
                     GROUP BY s.who
                )
                SELECT CAST(avg(taste) AS text) FROM per_person
                """, base(r).addValue("model", embeddingModel), String.class);
    }

    /** Catalogue ids nearest the taste, closest first. */
    private List<String> nearest(String taste, int limit) {
        // The HNSW scan returns at most ef_search rows; raise it for this transaction so LIMIT can be met.
        jdbc.queryForObject("SELECT set_config('hnsw.ef_search', :ef, true)",
                new MapSqlParameterSource("ef", String.valueOf(Math.min(1000, Math.max(40, limit)))), String.class);
        return jdbc.queryForList("""
                SELECT v.metadata ->> 'imdb_id' FROM vector_store v
                WHERE v.metadata ->> 'embedding_model' = :model
                ORDER BY v.embedding <=> CAST(:taste AS vector)
                LIMIT :limit
                """, new MapSqlParameterSource("model", embeddingModel).addValue("taste", taste)
                .addValue("limit", limit), String.class);
    }

    /**
     * Up to {@code size} films that pass the filters: from {@code ranked} (best first) when given, else from the most
     * voted films; without the learner's hidden films, reranked by their skips (F-09), drawn from the best
     * {@code 2 x size} and put in the session's hash order.
     */
    private List<String> pick(UUID sessionId, Request r, int size, List<String> ranked, SkipService.Profile skipped) {
        MapSqlParameterSource p = base(r).addValue("candidates", size * 4)
                .addValue("ranked", ranked == null ? null : ranked.toArray(String[]::new))
                .addValue("hidden", skipped.hidden().toArray(String[]::new));
        String type = r.content().sqlCondition();
        StringBuilder where = new StringBuilder(" WHERE " + (type == null
                ? ContentType.SQL_TYPE + " IN ('movie', 'series')" : type));
        if (ranked != null) {
            where.append(" AND m.imdb_id = ANY(CAST(:ranked AS text[]))");
        }
        if (!r.genres().isEmpty()) {
            where.append(" AND m.genre_list && CAST(:genres AS text[])");
            p.addValue("genres", r.genres().toArray(String[]::new));
        }
        if (!r.moodGenres().isEmpty()) {
            where.append(" AND m.genre_list && CAST(:moodGenres AS text[])");
            p.addValue("moodGenres", r.moodGenres().toArray(String[]::new));
        }
        if (r.yearFrom() != null) {
            where.append(" AND m.year_num >= :yearFrom");
            p.addValue("yearFrom", r.yearFrom());
        }
        if (r.yearTo() != null) {
            where.append(" AND m.year_num BETWEEN 1 AND :yearTo");
            p.addValue("yearTo", r.yearTo());
        }
        if (r.maxRuntime() != null) {
            where.append(" AND m.runtime ~ '^[0-9]{1,4} min' AND split_part(m.runtime, ' ', 1)::int <= :maxRuntime");
            p.addValue("maxRuntime", r.maxRuntime());
        }
        where.append("""
                 AND NOT EXISTS (SELECT 1 FROM user_favorites f WHERE f.imdb_id = m.imdb_id
                                 AND f.user_id = ANY(CAST(:people AS bigint[]))
                                 AND (f.watch_status = 'WATCHED' OR f.user_rating IS NOT NULL))
                 AND NOT EXISTS (SELECT 1 FROM couple_movies c WHERE c.imdb_id = m.imdb_id
                                 AND c.couple_key = :coupleKey AND c.watch_status = 'WATCHED')
                 AND NOT EXISTS (SELECT 1 FROM watch_group_movies g WHERE g.imdb_id = m.imdb_id
                                 AND g.group_id = :groupId AND g.watch_status = 'WATCHED')
                """);
        where.append(" AND NOT (m.imdb_id = ANY(CAST(:hidden AS text[])))");
        String order = ranked != null
                ? "array_position(CAST(:ranked AS text[]), m.imdb_id)"
                : "m.imdb_votes_num DESC, m.imdb_rating DESC NULLS LAST, m.imdb_id";
        List<String> candidates = jdbc.queryForList("SELECT m.imdb_id FROM movies m" + where
                + " ORDER BY " + order + " LIMIT :candidates", p, String.class);
        String seed = sessionId.toString();
        return skips.rerank(skipped, candidates).stream().limit(size * 2L)
                .sorted(Comparator.comparing((String id) -> DigestUtils.md5DigestAsHex((seed + id).getBytes(UTF_8))))
                .limit(size).toList();
    }

    private static MapSqlParameterSource base(Request r) {
        return new MapSqlParameterSource("people", r.people().toArray(Long[]::new))
                .addValue("coupleKey", r.coupleKey())
                .addValue("groupId", r.groupId());
    }
}
