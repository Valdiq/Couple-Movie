package vladyslav.stasyshyn.couple_movie.wrapped;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * F-08: reads what a Wrapped is built from, all from existing tables: films watched on the shared or group list and
 * at movie nights, live swipe matches, revealed sealed ratings (or open ratings), the compatibility score history,
 * group vote winners. Every query is limited to one couple or one group and a half-open time range.
 */
@Repository
public class WrappedRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public WrappedRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Whose Wrapped: a couple (coupleKey "low:high", group null), a group (groupId, coupleKey null) or one person
     * (userId, and the coupleKey while they are linked to a partner).
     *
     * @param key the subject key: "c:" + coupleKey, "g:" + groupId (as in the taste history) or "u:" + userId
     */
    public record Subject(String key, String coupleKey, Long groupId, Long userLow, Long userHigh, Long userId) {
        public static Subject couple(long a, long b) {
            long low = Math.min(a, b);
            long high = Math.max(a, b);
            String coupleKey = low + ":" + high;
            return new Subject("c:" + coupleKey, coupleKey, null, low, high, null);
        }

        public static Subject group(long groupId) {
            return new Subject("g:" + groupId, null, groupId, null, null, null);
        }

        /** @param coupleKey the key of the current couple, or null */
        public static Subject person(long userId, String coupleKey) {
            return new Subject("u:" + userId, coupleKey, null, null, null, userId);
        }

        boolean isCouple() {
            return groupId == null;
        }
    }

    public record Film(String imdbId, String title, String poster, String year, String genre, String runtime,
                       LocalDateTime watchedAt) {
    }

    public record Match(String imdbId, String title, String poster, String year, int times) {
    }

    /** One person's rating of one film (sealed and revealed, or open). */
    public record Rating(String imdbId, String title, String poster, String year, long userId, double rating,
                         LocalDateTime at) {
    }

    public record Point(LocalDate day, int score) {
    }

    public record Winner(String imdbId, String title, String poster, String year, LocalDateTime decidedAt) {
    }

    private static MapSqlParameterSource params(Subject s, LocalDateTime from, LocalDateTime to) {
        return new MapSqlParameterSource("coupleKey", s.coupleKey()).addValue("groupId", s.groupId())
                .addValue("user", s.userId()).addValue("low", s.userLow()).addValue("high", s.userHigh())
                .addValue("from", from).addValue("to", to);
    }

    /**
     * Distinct films watched in [from, to): the shared or group list, plus films of watched movie nights. For a person:
     * their own list, the couple's list and nights, and what their groups watched since they joined, except nights
     * they said no to.
     */
    public List<Film> watchedFilms(Subject s, LocalDateTime from, LocalDateTime to) {
        String own = s.userId() == null ? "" : """
                    UNION ALL
                    SELECT f.imdb_id, f.watched_at, f.title, f.poster, f.year_val, f.genre
                      FROM user_favorites f
                     WHERE f.user_id = :user AND f.watched_at >= :from AND f.watched_at < :to
                    UNION ALL
                    SELECT g.imdb_id, g.watched_at, g.title, CAST(g.poster AS text), g.year_val, g.genre
                      FROM watch_group_movies g
                      JOIN watch_group_members gm ON gm.group_id = g.group_id AND gm.user_id = :user
                     WHERE g.watched_at >= :from AND g.watched_at < :to
                       AND (gm.joined_at IS NULL OR g.watched_at >= gm.joined_at)
                    UNION ALL
                    SELECT n.imdb_id, coalesce(n.watched_at, n.starts_at), n.title, n.poster, n.year_val, NULL
                      FROM movie_nights n
                      JOIN watch_group_members gm ON gm.group_id = n.group_id AND gm.user_id = :user
                     WHERE n.status = 'WATCHED' AND n.imdb_id IS NOT NULL
                       AND coalesce(n.watched_at, n.starts_at) >= :from AND coalesce(n.watched_at, n.starts_at) < :to
                       AND (gm.joined_at IS NULL OR coalesce(n.watched_at, n.starts_at) >= gm.joined_at)
                       AND NOT EXISTS (SELECT 1 FROM movie_night_rsvps r
                                        WHERE r.night_id = n.id AND r.user_id = :user AND r.answer = 'NO')
                """;
        return jdbc.query("""
                SELECT w.imdb_id, min(w.at) AS watched_at,
                       coalesce(m.title, max(w.title)) AS title, coalesce(m.poster, max(w.poster)) AS poster,
                       coalesce(m.year_val, max(w.year_val)) AS year_val, coalesce(m.genre, max(w.genre)) AS genre,
                       m.runtime AS runtime
                  FROM (
                    SELECT c.imdb_id, c.watched_at AS at, c.title, CAST(c.poster AS text) AS poster, c.year_val, c.genre
                      FROM couple_movies c
                     WHERE c.couple_key = :coupleKey AND c.watched_at >= :from AND c.watched_at < :to
                    UNION ALL
                    SELECT g.imdb_id, g.watched_at, g.title, CAST(g.poster AS text), g.year_val, g.genre
                      FROM watch_group_movies g
                     WHERE g.group_id = :groupId AND g.watched_at >= :from AND g.watched_at < :to
                    UNION ALL
                    SELECT n.imdb_id, coalesce(n.watched_at, n.starts_at), n.title, n.poster, n.year_val, NULL
                      FROM movie_nights n
                     WHERE n.status = 'WATCHED' AND n.imdb_id IS NOT NULL
                       AND (n.couple_key = :coupleKey OR n.group_id = :groupId)
                       AND coalesce(n.watched_at, n.starts_at) >= :from AND coalesce(n.watched_at, n.starts_at) < :to
                """ + own + """
                  ) w
                  LEFT JOIN movies m ON m.imdb_id = w.imdb_id
                 GROUP BY w.imdb_id, m.title, m.poster, m.year_val, m.genre, m.runtime
                 ORDER BY min(w.at), w.imdb_id
                """, params(s, from, to), (rs, i) -> new Film(rs.getString("imdb_id"), rs.getString("title"),
                rs.getString("poster"), rs.getString("year_val"), rs.getString("genre"), rs.getString("runtime"),
                time(rs, "watched_at")));
    }

    private static String sessionsOf(Subject s) {
        return s.isCouple()
                ? "s.kind = 'COUPLE' AND least(s.created_by, s.partner_id) = :low AND greatest(s.created_by, s.partner_id) = :high"
                : "s.kind = 'GROUP' AND s.group_id = :groupId";
    }

    /** Live swipe matches in [from, to), per film, most often matched first. */
    public List<Match> matches(Subject s, LocalDateTime from, LocalDateTime to) {
        return jdbc.query("""
                SELECT lm.imdb_id, count(*) AS times, min(lm.matched_at) AS first_at, m.title, m.poster, m.year_val
                  FROM live_swipe_matches lm
                  JOIN live_swipe_sessions s ON s.id = lm.session_id
                  LEFT JOIN movies m ON m.imdb_id = lm.imdb_id
                 WHERE lm.matched_at >= :from AND lm.matched_at < :to AND\s""" + sessionsOf(s) + """
                 GROUP BY lm.imdb_id, m.title, m.poster, m.year_val
                 ORDER BY times DESC, first_at, lm.imdb_id
                """, params(s, from, to), (rs, i) -> new Match(rs.getString("imdb_id"),
                rs.getString("title"), rs.getString("poster"), rs.getString("year_val"), rs.getInt("times")));
    }

    /** Live swipe sessions started in [from, to). */
    public int sessions(Subject s, LocalDateTime from, LocalDateTime to) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM live_swipe_sessions s WHERE s.created_at >= :from "
                + "AND s.created_at < :to AND " + sessionsOf(s), params(s, from, to), Integer.class);
        return n == null ? 0 : n;
    }

    /** Ratings of sealed rounds revealed in [from, to), by these people only. Notes are never read. */
    public List<Rating> sealedRatings(Subject s, Collection<Long> people, LocalDateTime from, LocalDateTime to) {
        return jdbc.query("""
                SELECT coalesce(cm.imdb_id, gm.imdb_id) AS imdb_id, coalesce(cm.title, gm.title) AS title,
                       CAST(coalesce(cm.poster, gm.poster) AS text) AS poster,
                       coalesce(cm.year_val, gm.year_val) AS year_val, sr.user_id, sr.rating, r.revealed_at AS at
                  FROM sealed_rating_rounds r
                  JOIN sealed_ratings sr ON sr.round_id = r.id
                  LEFT JOIN couple_movies cm ON cm.id = r.couple_movie_id
                  LEFT JOIN watch_group_movies gm ON gm.id = r.group_movie_id
                 WHERE r.revealed_at >= :from AND r.revealed_at < :to
                   AND (cm.couple_key = :coupleKey OR gm.group_id = :groupId)
                   AND sr.user_id = ANY(CAST(:people AS bigint[]))
                 ORDER BY r.revealed_at, sr.user_id
                """, params(s, from, to).addValue("people", people.toArray(Long[]::new)), WrappedRepository::rating);
    }

    /** Open (not sealed) ratings of films watched in [from, to), by these people only. */
    public List<Rating> openRatings(Subject s, Collection<Long> people, LocalDateTime from, LocalDateTime to) {
        String sql = s.isCouple() ? """
                SELECT c.imdb_id, c.title, CAST(c.poster AS text) AS poster, c.year_val, x.user_id, x.rating,
                       c.watched_at AS at
                  FROM couple_movies c
                  CROSS JOIN LATERAL (VALUES (c.user1_id, c.user1_rating), (c.user2_id, c.user2_rating)) x(user_id, rating)
                 WHERE c.couple_key = :coupleKey AND c.watched_at >= :from AND c.watched_at < :to
                   AND x.rating > 0 AND x.user_id = ANY(CAST(:people AS bigint[]))
                 ORDER BY c.watched_at, x.user_id
                """ : """
                SELECT g.imdb_id, g.title, CAST(g.poster AS text) AS poster, g.year_val, r.user_id, r.rating,
                       g.watched_at AS at
                  FROM watch_group_movies g JOIN watch_group_movie_ratings r ON r.group_movie_id = g.id
                 WHERE g.group_id = :groupId AND g.watched_at >= :from AND g.watched_at < :to
                   AND r.rating > 0 AND r.user_id = ANY(CAST(:people AS bigint[]))
                 ORDER BY g.watched_at, r.user_id
                """;
        return jdbc.query(sql, params(s, from, to).addValue("people", people.toArray(Long[]::new)),
                WrappedRepository::rating);
    }

    /** A person's highest rating of each film they rated anywhere (own, couple's or group list), for these films. */
    public List<Rating> ownRatings(Subject s, Collection<String> imdbIds) {
        return jdbc.query("""
                SELECT x.imdb_id, max(x.title) AS title, max(x.poster) AS poster, max(x.year_val) AS year_val,
                       CAST(:user AS bigint) AS user_id, max(x.rating) AS rating, CAST(NULL AS timestamp) AS at
                  FROM (
                    SELECT f.imdb_id, f.title, f.poster, f.year_val, f.user_rating AS rating
                      FROM user_favorites f WHERE f.user_id = :user
                    UNION ALL
                    SELECT c.imdb_id, c.title, CAST(c.poster AS text), c.year_val,
                           CASE WHEN c.user1_id = :user THEN c.user1_rating ELSE c.user2_rating END
                      FROM couple_movies c WHERE c.couple_key = :coupleKey
                    UNION ALL
                    SELECT g.imdb_id, g.title, CAST(g.poster AS text), g.year_val, r.rating
                      FROM watch_group_movie_ratings r JOIN watch_group_movies g ON g.id = r.group_movie_id
                     WHERE r.user_id = :user
                  ) x
                 WHERE x.rating > 0 AND x.imdb_id = ANY(CAST(:films AS text[]))
                 GROUP BY x.imdb_id
                 ORDER BY x.imdb_id
                """, new MapSqlParameterSource("user", s.userId()).addValue("coupleKey", s.coupleKey())
                .addValue("films", imdbIds.toArray(String[]::new)), WrappedRepository::rating);
    }

    /** Who made a film: the comma-separated directors and actors as stored. */
    public record Credits(String director, String actors) {
    }

    public List<Credits> credits(Collection<String> imdbIds) {
        return jdbc.query("SELECT director, actors FROM movies WHERE imdb_id = ANY(CAST(:films AS text[])) ORDER BY imdb_id",
                new MapSqlParameterSource("films", imdbIds.toArray(String[]::new)),
                (rs, i) -> new Credits(rs.getString("director"), rs.getString("actors")));
    }

    /** Stored compatibility scores (F-06) for days in [from, to), oldest first. */
    public List<Point> scores(Subject s, LocalDate from, LocalDate toExclusive) {
        return jdbc.query("""
                SELECT day, score FROM taste_score_history
                 WHERE subject_key = :key AND day >= :from AND day < :to ORDER BY day
                """, new MapSqlParameterSource("key", s.key()).addValue("from", from).addValue("to", toExclusive),
                (rs, i) -> new Point(rs.getObject("day", LocalDate.class), rs.getInt("score")));
    }

    /** Winners of the group's votes (F-11) decided in [from, to), oldest first. */
    public List<Winner> voteWinners(Subject s, LocalDateTime from, LocalDateTime to) {
        if (s.isCouple()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT c.imdb_id, c.title, c.poster, c.year_val, v.closed_at
                  FROM group_votes v
                  JOIN group_vote_candidates c ON c.vote_id = v.id AND c.imdb_id = v.winner_imdb_id
                 WHERE v.group_id = :groupId AND v.winner_imdb_id IS NOT NULL
                   AND v.closed_at >= :from AND v.closed_at < :to
                 ORDER BY v.closed_at, v.id
                """, params(s, from, to), (rs, i) -> new Winner(rs.getString("imdb_id"), rs.getString("title"),
                rs.getString("poster"), rs.getString("year_val"), time(rs, "closed_at")));
    }

    /** Movie nights (F-12) marked watched in [from, to). */
    public int nightsHeld(Subject s, LocalDateTime from, LocalDateTime to) {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM movie_nights n
                 WHERE n.status = 'WATCHED' AND (n.couple_key = :coupleKey OR n.group_id = :groupId)
                   AND coalesce(n.watched_at, n.starts_at) >= :from AND coalesce(n.watched_at, n.starts_at) < :to
                """, params(s, from, to), Integer.class);
        return n == null ? 0 : n;
    }

    /** The year of the first film on the person's, shared or group list (or of the group), null without any. */
    public Integer firstYear(Subject s) {
        LocalDateTime first = jdbc.queryForObject("""
                SELECT min(t) FROM (
                    SELECT min(created_at) AS t FROM couple_movies WHERE couple_key = :coupleKey
                    UNION ALL SELECT min(created_at) FROM watch_group_movies WHERE group_id = :groupId
                    UNION ALL SELECT min(created_at) FROM watch_groups WHERE id = :groupId
                    UNION ALL SELECT least(min(created_at), min(watched_at)) FROM user_favorites WHERE user_id = :user) x
                """, params(s, null, null), LocalDateTime.class);
        return first == null ? null : first.getYear();
    }

    // ------------------------------------------------------------------ "Your Wrapped is ready"

    /**
     * Claims up to {@code limit} couples (subject key "c:low:high") that watched a film in [from, to) and were not
     * told yet for this year. The insert is the claim: a parallel instance that picked the same couple loses the
     * conflict and gets nothing back.
     */
    public List<String> claimCouples(int year, LocalDateTime from, LocalDateTime to, LocalDateTime now, int limit) {
        return jdbc.queryForList("""
                INSERT INTO wrapped_notices (year, subject_key, notified_at)
                SELECT :year, k.subject_key, :now FROM (
                    SELECT DISTINCT 'c:' || x.couple_key AS subject_key FROM (
                        SELECT c.couple_key FROM couple_movies c WHERE c.watched_at >= :from AND c.watched_at < :to
                        UNION
                        SELECT n.couple_key FROM movie_nights n WHERE n.couple_key IS NOT NULL AND n.status = 'WATCHED'
                           AND coalesce(n.watched_at, n.starts_at) >= :from AND coalesce(n.watched_at, n.starts_at) < :to
                    ) x
                ) k
                 WHERE NOT EXISTS (SELECT 1 FROM wrapped_notices w WHERE w.year = :year AND w.subject_key = k.subject_key)
                 LIMIT :limit
                ON CONFLICT DO NOTHING
                RETURNING subject_key
                """, claimParams(year, from, to, now, limit), String.class);
    }

    /** As {@link #claimCouples}, for groups (subject key "g:id"). */
    public List<String> claimGroups(int year, LocalDateTime from, LocalDateTime to, LocalDateTime now, int limit) {
        return jdbc.queryForList("""
                INSERT INTO wrapped_notices (year, subject_key, notified_at)
                SELECT :year, k.subject_key, :now FROM (
                    SELECT DISTINCT 'g:' || x.group_id AS subject_key FROM (
                        SELECT g.group_id FROM watch_group_movies g WHERE g.watched_at >= :from AND g.watched_at < :to
                        UNION
                        SELECT n.group_id FROM movie_nights n WHERE n.group_id IS NOT NULL AND n.status = 'WATCHED'
                           AND coalesce(n.watched_at, n.starts_at) >= :from AND coalesce(n.watched_at, n.starts_at) < :to
                    ) x
                ) k
                 WHERE NOT EXISTS (SELECT 1 FROM wrapped_notices w WHERE w.year = :year AND w.subject_key = k.subject_key)
                 LIMIT :limit
                ON CONFLICT DO NOTHING
                RETURNING subject_key
                """, claimParams(year, from, to, now, limit), String.class);
    }

    /**
     * As {@link #claimCouples}, for people (subject key "u:id") with no partner and no group, who would otherwise hear
     * nothing; everyone else is already told about the couple's or the group's.
     */
    public List<String> claimPeople(int year, LocalDateTime from, LocalDateTime to, LocalDateTime now, int limit) {
        return jdbc.queryForList("""
                INSERT INTO wrapped_notices (year, subject_key, notified_at)
                SELECT :year, k.subject_key, :now FROM (
                    SELECT DISTINCT 'u:' || f.user_id AS subject_key
                      FROM user_favorites f JOIN users u ON u.id = f.user_id
                     WHERE f.watched_at >= :from AND f.watched_at < :to AND u.partner_id IS NULL
                       AND NOT EXISTS (SELECT 1 FROM watch_group_members m WHERE m.user_id = f.user_id)
                ) k
                 WHERE NOT EXISTS (SELECT 1 FROM wrapped_notices w WHERE w.year = :year AND w.subject_key = k.subject_key)
                 LIMIT :limit
                ON CONFLICT DO NOTHING
                RETURNING subject_key
                """, claimParams(year, from, to, now, limit), String.class);
    }

    private static MapSqlParameterSource claimParams(int year, LocalDateTime from, LocalDateTime to, LocalDateTime now,
                                                     int limit) {
        return new MapSqlParameterSource("year", year).addValue("from", from).addValue("to", to).addValue("now", now)
                .addValue("limit", limit);
    }

    /** The person, the group's member ids, or the two partners when they still link to each other (else empty). */
    public List<Long> recipients(String subjectKey) {
        if (subjectKey.startsWith("u:")) {
            return List.of(Long.parseLong(subjectKey.substring(2)));
        }
        if (subjectKey.startsWith("g:")) {
            return jdbc.queryForList("SELECT user_id FROM watch_group_members WHERE group_id = :g ORDER BY user_id",
                    new MapSqlParameterSource("g", Long.parseLong(subjectKey.substring(2))), Long.class);
        }
        String[] ids = subjectKey.substring(2).split(":");
        return jdbc.queryForList("""
                SELECT a.id FROM users a JOIN users b ON b.id = a.partner_id AND b.partner_id = a.id
                 WHERE a.id IN (:low, :high) AND b.id IN (:low, :high) ORDER BY a.id
                """, new MapSqlParameterSource("low", Long.parseLong(ids[0])).addValue("high", Long.parseLong(ids[1])),
                Long.class);
    }

    private static Rating rating(ResultSet rs, int i) throws SQLException {
        return new Rating(rs.getString("imdb_id"), rs.getString("title"), rs.getString("poster"),
                rs.getString("year_val"), rs.getLong("user_id"), rs.getDouble("rating"), time(rs, "at"));
    }

    private static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toLocalDateTime();
    }
}
