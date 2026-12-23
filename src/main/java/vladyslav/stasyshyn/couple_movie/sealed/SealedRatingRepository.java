package vladyslav.stasyshyn.couple_movie.sealed;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** F-07: sealed rating rounds and the ratings in them (V14). */
@Repository
public class SealedRatingRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public SealedRatingRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * One film of one couple or group. {@code coupleKey} is set for a couple round, {@code groupId} and
     * {@code groupMovieId} for a group round.
     */
    public record Round(long id, Long coupleMovieId, Long groupMovieId, String coupleKey, Long groupId, String imdbId,
                        String title, LocalDateTime openedAt, LocalDateTime revealDueAt, LocalDateTime revealedAt,
                        boolean timedOut) {
        public boolean revealed() {
            return revealedAt != null;
        }
    }

    public record Sealed(long roundId, long userId, double rating, String note, LocalDateTime sealedAt) {
    }

    private static final String SELECT_ROUND = """
            SELECT r.id, r.couple_movie_id, r.group_movie_id, cm.couple_key, gm.group_id,
                   coalesce(cm.imdb_id, gm.imdb_id) AS imdb_id, coalesce(cm.title, gm.title) AS title,
                   r.opened_at, r.reveal_due_at, r.revealed_at, r.timed_out
              FROM sealed_rating_rounds r
              LEFT JOIN couple_movies cm ON cm.id = r.couple_movie_id
              LEFT JOIN watch_group_movies gm ON gm.id = r.group_movie_id
            """;

    /** Opens the round of a couple film if there is none yet, then locks it (both partners sealing at once queue). */
    public Round openAndLockCoupleRound(long coupleMovieId, LocalDateTime now, LocalDateTime due) {
        MapSqlParameterSource p = new MapSqlParameterSource("movie", coupleMovieId).addValue("now", now)
                .addValue("due", due);
        jdbc.update("""
                INSERT INTO sealed_rating_rounds (couple_movie_id, opened_at, reveal_due_at) VALUES (:movie, :now, :due)
                ON CONFLICT (couple_movie_id) DO NOTHING
                """, p);
        return jdbc.query(SELECT_ROUND + " WHERE r.couple_movie_id = :movie FOR UPDATE OF r", p, this::round).get(0);
    }

    /** As {@link #openAndLockCoupleRound} for a film on a group's list. */
    public Round openAndLockGroupRound(long groupMovieId, LocalDateTime now, LocalDateTime due) {
        MapSqlParameterSource p = new MapSqlParameterSource("movie", groupMovieId).addValue("now", now)
                .addValue("due", due);
        jdbc.update("""
                INSERT INTO sealed_rating_rounds (group_movie_id, opened_at, reveal_due_at) VALUES (:movie, :now, :due)
                ON CONFLICT (group_movie_id) DO NOTHING
                """, p);
        return jdbc.query(SELECT_ROUND + " WHERE r.group_movie_id = :movie FOR UPDATE OF r", p, this::round).get(0);
    }

    /** Locks an unrevealed round for the timeout sweep; a round another instance is revealing is skipped. */
    public Optional<Round> lockOpen(long roundId) {
        return jdbc.query(SELECT_ROUND + " WHERE r.id = :id AND r.revealed_at IS NULL FOR UPDATE OF r SKIP LOCKED",
                new MapSqlParameterSource("id", roundId), this::round).stream().findFirst();
    }

    public List<Round> forCouple(String coupleKey) {
        return jdbc.query(SELECT_ROUND + " WHERE cm.couple_key = :key ORDER BY r.opened_at DESC, r.id DESC",
                new MapSqlParameterSource("key", coupleKey), this::round);
    }

    public List<Round> forGroup(long groupId) {
        return jdbc.query(SELECT_ROUND + " WHERE gm.group_id = :group ORDER BY r.opened_at DESC, r.id DESC",
                new MapSqlParameterSource("group", groupId), this::round);
    }

    /** Unrevealed rounds whose 7 days are over, oldest first. */
    public List<Long> overdue(LocalDateTime now, int limit) {
        return jdbc.queryForList("""
                SELECT id FROM sealed_rating_rounds WHERE revealed_at IS NULL AND reveal_due_at <= :now
                ORDER BY reveal_due_at LIMIT :limit
                """, new MapSqlParameterSource("now", now).addValue("limit", limit), Long.class);
    }

    /** When {@link #overdue} will next find something. */
    public Optional<LocalDateTime> nextDue() {
        return Optional.ofNullable(jdbc.queryForObject(
                "SELECT min(reveal_due_at) FROM sealed_rating_rounds WHERE revealed_at IS NULL",
                new MapSqlParameterSource(), LocalDateTime.class));
    }

    /** Seals (or re-seals) the user's rating; true when this is the user's first rating in the round. */
    public boolean upsertRating(long roundId, long userId, double rating, String note, LocalDateTime now) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                INSERT INTO sealed_ratings (round_id, user_id, rating, note, sealed_at)
                VALUES (:round, :user, :rating, :note, :now)
                ON CONFLICT (round_id, user_id) DO UPDATE SET rating = EXCLUDED.rating, note = EXCLUDED.note,
                    sealed_at = EXCLUDED.sealed_at
                RETURNING (xmax = 0)
                """, new MapSqlParameterSource("round", roundId).addValue("user", userId).addValue("rating", rating)
                .addValue("note", note).addValue("now", now), Boolean.class));
    }

    public List<Sealed> ratings(Collection<Long> roundIds) {
        if (roundIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT round_id, user_id, rating, note, sealed_at FROM sealed_ratings WHERE round_id IN (:ids)
                ORDER BY sealed_at, user_id
                """, new MapSqlParameterSource("ids", roundIds), (rs, i) -> new Sealed(rs.getLong(1), rs.getLong(2),
                rs.getDouble(3), rs.getString(4), toTime(rs.getTimestamp(5))));
    }

    /** Marks the round revealed; false when it already was (only one caller ever reveals a round). */
    public boolean markRevealed(long roundId, LocalDateTime now, boolean timedOut) {
        return jdbc.update("""
                UPDATE sealed_rating_rounds SET revealed_at = :now, timed_out = :timedOut
                WHERE id = :id AND revealed_at IS NULL
                """, new MapSqlParameterSource("id", roundId).addValue("now", now).addValue("timedOut", timedOut)) == 1;
    }

    public void markCoupleFilmWatched(long coupleMovieId) {
        jdbc.update("UPDATE couple_movies SET watch_status = 'WATCHED' WHERE id = :id",
                new MapSqlParameterSource("id", coupleMovieId));
    }

    public void markGroupFilmWatched(long groupMovieId) {
        jdbc.update("UPDATE watch_group_movies SET watch_status = 'WATCHED' WHERE id = :id",
                new MapSqlParameterSource("id", groupMovieId));
    }

    /**
     * Copies a revealed rating into the group's open ratings. The table has no unique key on (film, user), so the
     * existing row is updated and a new one inserted only when there is none.
     */
    public void writeGroupRating(long groupMovieId, long userId, double rating) {
        MapSqlParameterSource p = new MapSqlParameterSource("movie", groupMovieId).addValue("user", userId)
                .addValue("rating", rating);
        if (jdbc.update("UPDATE watch_group_movie_ratings SET rating = :rating WHERE group_movie_id = :movie "
                + "AND user_id = :user", p) == 0) {
            jdbc.update("INSERT INTO watch_group_movie_ratings (group_movie_id, user_id, rating, wants_to_watch) "
                    + "VALUES (:movie, :user, :rating, true)", p);
        }
    }

    private Round round(ResultSet rs, int i) throws SQLException {
        return new Round(rs.getLong("id"), (Long) rs.getObject("couple_movie_id", Long.class),
                rs.getObject("group_movie_id", Long.class), rs.getString("couple_key"),
                rs.getObject("group_id", Long.class), rs.getString("imdb_id"), rs.getString("title"),
                toTime(rs.getTimestamp("opened_at")), toTime(rs.getTimestamp("reveal_due_at")),
                toTime(rs.getTimestamp("revealed_at")), rs.getBoolean("timed_out"));
    }

    private static LocalDateTime toTime(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }
}
