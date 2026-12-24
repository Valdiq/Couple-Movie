package vladyslav.stasyshyn.couple_movie.taste;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * F-06: reads the taste signals (favourites, ratings on the shared or group list), the stored catalogue vectors and
 * the score history. No embedding model runs here, so the score also works while the AI features are off.
 */
@Repository
public class TasteRepository {

    private final NamedParameterJdbcTemplate jdbc;
    private final String embeddingModel;

    public TasteRepository(NamedParameterJdbcTemplate jdbc,
                           @Value("${app.ai.embedding.model-id:}") String embeddingModel) {
        this.jdbc = jdbc;
        this.embeddingModel = embeddingModel;
    }

    /** One row of {@link #signals}: who, which film, the rating (null = unrated favourite). */
    public record Row(long userId, TasteMath.Film film, Double rating) {
    }

    /**
     * Every film each person has a signal for, in a stable order. A film can appear on several lists; the highest
     * rating wins. A rating of 0 means "no rating" (the UI clears with 0).
     *
     * @param coupleKey the couple's shared list, or null
     * @param groupId   the group's list, or null
     */
    public List<Row> signals(Collection<Long> people, String coupleKey, Long groupId) {
        MapSqlParameterSource p = new MapSqlParameterSource("people", people.toArray(Long[]::new))
                .addValue("coupleKey", coupleKey).addValue("groupId", groupId);
        return jdbc.query("""
                SELECT s.user_id, s.imdb_id, max(s.rating) AS rating,
                       coalesce(m.title, max(s.title)) AS title, m.poster AS poster,
                       coalesce(m.year_val, max(s.year_val)) AS year_val, coalesce(m.genre, max(s.genre)) AS genre,
                       m.director AS director, m.actors AS actors
                  FROM (
                    SELECT f.user_id, f.imdb_id, nullif(f.user_rating, 0) AS rating, f.title, f.year_val, f.genre
                      FROM user_favorites f WHERE f.user_id = ANY(CAST(:people AS bigint[]))
                    UNION ALL
                    SELECT c.user1_id, c.imdb_id, nullif(c.user1_rating, 0), c.title, c.year_val, c.genre
                      FROM couple_movies c WHERE c.couple_key = :coupleKey AND c.user1_rating > 0
                       AND c.user1_id = ANY(CAST(:people AS bigint[]))
                    UNION ALL
                    SELECT c.user2_id, c.imdb_id, nullif(c.user2_rating, 0), c.title, c.year_val, c.genre
                      FROM couple_movies c WHERE c.couple_key = :coupleKey AND c.user2_rating > 0
                       AND c.user2_id = ANY(CAST(:people AS bigint[]))
                    UNION ALL
                    SELECT r.user_id, g.imdb_id, nullif(r.rating, 0), g.title, g.year_val, g.genre
                      FROM watch_group_movie_ratings r JOIN watch_group_movies g ON g.id = r.group_movie_id
                     WHERE g.group_id = :groupId AND r.rating > 0 AND r.user_id = ANY(CAST(:people AS bigint[]))
                  ) s
                  LEFT JOIN movies m ON m.imdb_id = s.imdb_id
                 GROUP BY s.user_id, s.imdb_id, m.title, m.poster, m.year_val, m.genre, m.director, m.actors
                 ORDER BY s.user_id, s.imdb_id
                """, p, (rs, i) -> {
            Number rating = (Number) rs.getObject("rating");
            return new Row(rs.getLong("user_id"), new TasteMath.Film(rs.getString("imdb_id"), rs.getString("title"),
                    rs.getString("poster"), rs.getString("year_val"), split(rs.getString("genre"), 6),
                    split(rs.getString("director"), 2), split(rs.getString("actors"), 4)),
                    rating == null ? null : rating.doubleValue());
        });
    }

    /** A person's favourites with the time they were saved, oldest first. */
    public Map<String, LocalDateTime> savedAt(long userId) {
        Map<String, LocalDateTime> out = new LinkedHashMap<>();
        jdbc.query("SELECT imdb_id, created_at FROM user_favorites WHERE user_id = :user AND created_at IS NOT NULL"
                + " ORDER BY created_at, id", new MapSqlParameterSource("user", userId), rs -> {
            out.putIfAbsent(rs.getString("imdb_id"), rs.getTimestamp("created_at").toLocalDateTime());
        });
        return out;
    }

    /** Whether vectors can be used at all (a model id is configured). */
    public boolean vectorsEnabled() {
        return !embeddingModel.isBlank();
    }

    /** Average current-model vector of these films, or null when none of them has one. */
    public float[] averageVector(Collection<String> imdbIds) {
        if (!vectorsEnabled() || imdbIds.isEmpty()) {
            return null;
        }
        String text = jdbc.queryForObject("""
                SELECT CAST(avg(embedding) AS text) FROM vector_store
                 WHERE metadata ->> 'imdb_id' = ANY(CAST(:ids AS text[])) AND metadata ->> 'embedding_model' = :model
                """, new MapSqlParameterSource("ids", imdbIds.toArray(String[]::new)).addValue("model", embeddingModel),
                String.class);
        return parse(text);
    }

    /**
     * An estimate of the catalogue's average vector (from up to 5000 vectors), used to centre taste vectors. Null
     * when there are no vectors.
     */
    public float[] catalogueCentroid() {
        if (!vectorsEnabled()) {
            return null;
        }
        return parse(jdbc.queryForObject("""
                SELECT CAST(avg(embedding) AS text) FROM (
                    SELECT embedding FROM vector_store WHERE metadata ->> 'embedding_model' = :model LIMIT 5000) s
                """, new MapSqlParameterSource("model", embeddingModel), String.class));
    }

    /** The mood to genre map (emotion_genre_maps), mood names lower case. */
    public Map<String, List<String>> moods() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        jdbc.query("""
                SELECT lower(m.emotion) AS emotion, g.genre FROM emotion_genre_maps m
                  JOIN emotion_genres g ON g.emotion_genre_map_id = m.id
                 WHERE m.emotion IS NOT NULL AND g.genre IS NOT NULL ORDER BY 1, 2
                """, rs -> {
            out.computeIfAbsent(rs.getString("emotion"), k -> new ArrayList<>()).add(rs.getString("genre"));
        });
        return out;
    }

    /**
     * This week's pick: among the 10 unseen films nearest the shared taste vector (or, without vectors, the 10 most
     * voted unseen films of the shared top genre), the one a hash of the week and the couple or group chooses, so it
     * stays the same all week and differs between couples.
     */
    public Optional<TasteMath.Film> matchOfTheWeek(float[] taste, String genre, Collection<String> seen, String seed) {
        MapSqlParameterSource p = new MapSqlParameterSource("seen", seen.toArray(String[]::new)).addValue("seed", seed);
        String candidates;
        if (taste != null && vectorsEnabled()) {
            List<String> nearest = jdbc.queryForList("""
                    SELECT v.metadata ->> 'imdb_id' FROM vector_store v WHERE v.metadata ->> 'embedding_model' = :model
                     ORDER BY v.embedding <=> CAST(:taste AS vector) LIMIT 40
                    """, new MapSqlParameterSource("model", embeddingModel).addValue("taste", format(taste)),
                    String.class);
            p.addValue("ranked", nearest.toArray(String[]::new));
            candidates = "m.imdb_id = ANY(CAST(:ranked AS text[])) ORDER BY array_position(CAST(:ranked AS text[]), m.imdb_id)";
        } else if (genre != null) {
            p.addValue("genre", genre.toLowerCase());
            candidates = ":genre = ANY(m.genre_list) ORDER BY m.imdb_votes_num DESC, m.imdb_id";
        } else {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT * FROM (
                    SELECT m.imdb_id, m.title, m.poster, m.year_val, m.genre FROM movies m
                     WHERE coalesce(lower(m.type), 'movie') = 'movie' AND NOT (m.imdb_id = ANY(CAST(:seen AS text[])))
                       AND\s""" + candidates + """
                     LIMIT 10) c
                 ORDER BY md5(:seed || c.imdb_id) LIMIT 1
                """, p, (rs, i) -> new TasteMath.Film(rs.getString("imdb_id"), rs.getString("title"),
                rs.getString("poster"), rs.getString("year_val"), split(rs.getString("genre"), 6), List.of(), List.of()))
                .stream().findFirst();
    }

    // ------------------------------------------------------------------ history

    /** Records today's score (the latest computation of the day wins). */
    public void recordScore(String subjectKey, LocalDate day, int score, Long userLow, Long userHigh, Long groupId) {
        jdbc.update("""
                INSERT INTO taste_score_history (subject_key, day, score, user_low, user_high, group_id)
                VALUES (:key, :day, :score, :low, :high, :group)
                ON CONFLICT (subject_key, day) DO UPDATE SET score = EXCLUDED.score
                """, new MapSqlParameterSource("key", subjectKey).addValue("day", day).addValue("score", score)
                .addValue("low", userLow).addValue("high", userHigh).addValue("group", groupId));
    }

    /** One stored day of the score. */
    public record Point(LocalDate day, int score) {
    }

    /** The last {@code limit} days with a score, oldest first. */
    public List<Point> history(String subjectKey, int limit) {
        List<Point> newestFirst = jdbc.query("""
                SELECT day, score FROM taste_score_history WHERE subject_key = :key ORDER BY day DESC LIMIT :limit
                """, new MapSqlParameterSource("key", subjectKey).addValue("limit", limit),
                (rs, i) -> new Point(rs.getObject("day", LocalDate.class), rs.getInt("score")));
        List<Point> out = new ArrayList<>(newestFirst);
        java.util.Collections.reverse(out);
        return out;
    }

    // ------------------------------------------------------------------ helpers

    /** "Drama, Sci-Fi" -> [Drama, Sci-Fi]; N/A and blanks dropped; at most {@code max} entries. */
    public static List<String> split(String csv, int max) {
        if (csv == null) {
            return List.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && !s.equalsIgnoreCase("N/A"))
                .distinct()
                .limit(max)
                .toList();
    }

    static float[] parse(String vector) {
        if (vector == null || vector.length() < 3) {
            return null;
        }
        String[] parts = vector.substring(1, vector.length() - 1).split(",");
        float[] out = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = Float.parseFloat(parts[i].trim());
        }
        return out;
    }

    public static String format(float[] v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) {
            sb.append(i > 0 ? "," : "").append(v[i]);
        }
        return sb.append(']').toString();
    }

    /** Groups rows by person, keeping the given order of people. */
    static Map<Long, Map<String, TasteMath.Signal>> byPerson(List<Long> people, List<Row> rows) {
        Map<Long, Map<String, TasteMath.Signal>> out = new LinkedHashMap<>();
        people.forEach(id -> out.put(id, new LinkedHashMap<>()));
        Map<Long, Map<String, TasteMath.Signal>> view = new HashMap<>(out);
        for (Row r : rows) {
            Map<String, TasteMath.Signal> films = view.get(r.userId());
            if (films != null) {
                films.put(r.film().imdbId(), new TasteMath.Signal(r.film(), r.rating()));
            }
        }
        return out;
    }
}
