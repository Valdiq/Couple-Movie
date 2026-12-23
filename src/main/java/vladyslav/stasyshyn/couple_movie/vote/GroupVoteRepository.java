package vladyslav.stasyshyn.couple_movie.vote;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** F-11: group votes, their candidates and the secret ballots (V16). */
@Repository
public class GroupVoteRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public GroupVoteRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** {@code outcome} is null while the vote is open. */
    public record Vote(long id, long groupId, Long startedBy, LocalDateTime createdAt, LocalDateTime deadlineAt,
                       LocalDateTime closedAt, String outcome, long seed, String winner) {
        public boolean open() {
            return closedAt == null;
        }
    }

    public record Candidate(long voteId, int position, String imdbId, String title, String poster, String year,
                            String genre, String source, Double tasteFit) {
    }

    public record Ballot(long voteId, long userId, List<String> ranking) {
    }

    /** A film as the vote stores it. */
    public record Film(String imdbId, String title, String poster, String year, String genre) {
    }

    private static final String SELECT_VOTE = """
            SELECT id, group_id, started_by, created_at, deadline_at, closed_at, outcome, seed, winner_imdb_id
              FROM group_votes
            """;

    /** Inserts an open vote; the partial unique index throws DuplicateKeyException when the group has one. */
    public long insert(long groupId, long startedBy, LocalDateTime now, LocalDateTime deadline, LocalDateTime remindAt,
                       long seed) {
        MapSqlParameterSource p = new MapSqlParameterSource("group", groupId).addValue("by", startedBy)
                .addValue("now", now).addValue("deadline", deadline).addValue("remind", remindAt)
                .addValue("seed", seed)
                // A vote shorter than the reminder window gets no reminder.
                .addValue("reminded", remindAt.isAfter(now) ? null : now);
        return jdbc.queryForObject("""
                INSERT INTO group_votes (group_id, started_by, created_at, deadline_at, remind_at, reminded_at, seed)
                VALUES (:group, :by, :now, :deadline, :remind, :reminded, :seed) RETURNING id
                """, p, Long.class);
    }

    public void insertCandidate(long voteId, int position, Film film, String source) {
        jdbc.update("""
                INSERT INTO group_vote_candidates (vote_id, position, imdb_id, title, poster, year_val, genre, source)
                VALUES (:vote, :pos, :imdb, :title, :poster, :year, :genre, :source)
                """, new MapSqlParameterSource("vote", voteId).addValue("pos", position)
                .addValue("imdb", film.imdbId()).addValue("title", film.title()).addValue("poster", film.poster())
                .addValue("year", film.year()).addValue("genre", film.genre()).addValue("source", source));
    }

    public Optional<Vote> find(long voteId) {
        return jdbc.query(SELECT_VOTE + " WHERE id = :id", new MapSqlParameterSource("id", voteId), this::vote)
                .stream().findFirst();
    }

    /** Locks the vote row (ballots and the close queue behind each other). */
    public Optional<Vote> lock(long voteId) {
        return jdbc.query(SELECT_VOTE + " WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", voteId),
                this::vote).stream().findFirst();
    }

    /** Locks an open vote unless another instance holds it (the deadline sweep). */
    public Optional<Vote> lockOpen(long voteId) {
        return jdbc.query(SELECT_VOTE + " WHERE id = :id AND closed_at IS NULL FOR UPDATE SKIP LOCKED",
                new MapSqlParameterSource("id", voteId), this::vote).stream().findFirst();
    }

    /** The open vote (if any) first, then the latest closed ones. */
    public List<Vote> forGroup(long groupId, int limit) {
        return jdbc.query(SELECT_VOTE + """
                 WHERE group_id = :group AND (outcome IS NULL OR outcome <> 'CANCELLED')
                 ORDER BY closed_at IS NULL DESC, created_at DESC, id DESC LIMIT :limit
                """, new MapSqlParameterSource("group", groupId).addValue("limit", limit), this::vote);
    }

    public List<Candidate> candidates(Collection<Long> voteIds) {
        if (voteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT vote_id, position, imdb_id, title, poster, year_val, genre, source, taste_fit
                  FROM group_vote_candidates WHERE vote_id IN (:ids) ORDER BY vote_id, position
                """, new MapSqlParameterSource("ids", voteIds), (rs, i) -> new Candidate(rs.getLong(1), rs.getInt(2),
                rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8),
                (Double) rs.getObject(9)));
    }

    public List<Ballot> ballots(Collection<Long> voteIds) {
        if (voteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("SELECT vote_id, user_id, ranking FROM group_vote_ballots WHERE vote_id IN (:ids)",
                new MapSqlParameterSource("ids", voteIds), (rs, i) -> new Ballot(rs.getLong(1), rs.getLong(2),
                        Arrays.asList(rs.getString(3).split(","))));
    }

    public void upsertBallot(long voteId, long userId, List<String> ranking, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO group_vote_ballots (vote_id, user_id, ranking, cast_at) VALUES (:vote, :user, :ranking, :now)
                ON CONFLICT (vote_id, user_id) DO UPDATE SET ranking = EXCLUDED.ranking, cast_at = EXCLUDED.cast_at
                """, new MapSqlParameterSource("vote", voteId).addValue("user", userId)
                .addValue("ranking", String.join(",", ranking)).addValue("now", now));
    }

    public void deleteBallotsExcept(long voteId, Collection<Long> userIds) {
        jdbc.update("DELETE FROM group_vote_ballots WHERE vote_id = :vote AND NOT (user_id = ANY (:users))",
                new MapSqlParameterSource("vote", voteId).addValue("users", userIds.toArray(new Long[0])));
    }

    public void setTasteFit(long voteId, String imdbId, double fit) {
        jdbc.update("UPDATE group_vote_candidates SET taste_fit = :fit WHERE vote_id = :vote AND imdb_id = :imdb",
                new MapSqlParameterSource("vote", voteId).addValue("imdb", imdbId).addValue("fit", fit));
    }

    /** Closes the vote once; false when it was already closed. */
    public boolean close(long voteId, LocalDateTime now, String outcome, String winner) {
        return jdbc.update("""
                UPDATE group_votes SET closed_at = :now, outcome = :outcome, winner_imdb_id = :winner
                WHERE id = :id AND closed_at IS NULL
                """, new MapSqlParameterSource("id", voteId).addValue("now", now).addValue("outcome", outcome)
                .addValue("winner", winner)) == 1;
    }

    public List<Long> overdue(LocalDateTime now, int limit) {
        return jdbc.queryForList("""
                SELECT id FROM group_votes WHERE closed_at IS NULL AND deadline_at <= :now ORDER BY deadline_at LIMIT :limit
                """, new MapSqlParameterSource("now", now).addValue("limit", limit), Long.class);
    }

    /** When {@link #overdue} or {@link #claimReminders} will next find something. */
    public Optional<LocalDateTime> nextDue(LocalDateTime now) {
        return Optional.ofNullable(jdbc.queryForObject("""
                SELECT min(LEAST(deadline_at, CASE WHEN reminded_at IS NULL AND deadline_at > :now THEN remind_at END))
                FROM group_votes WHERE closed_at IS NULL
                """, new MapSqlParameterSource("now", now), LocalDateTime.class));
    }

    /** Claims the open votes whose reminder is due (each exactly once, even with several instances). */
    public List<Vote> claimReminders(LocalDateTime now, int limit) {
        return jdbc.query("""
                UPDATE group_votes SET reminded_at = :now
                WHERE id IN (SELECT id FROM group_votes WHERE closed_at IS NULL AND reminded_at IS NULL
                             AND remind_at <= :now AND deadline_at > :now ORDER BY remind_at LIMIT :limit
                             FOR UPDATE SKIP LOCKED)
                RETURNING id, group_id, started_by, created_at, deadline_at, closed_at, outcome, seed, winner_imdb_id
                """, new MapSqlParameterSource("now", now).addValue("limit", limit), this::vote);
    }

    /** Films by IMDb id from the catalogue, else from this group's list (a film saved there before the import). */
    public Map<String, Film> films(Collection<String> imdbIds, long groupId) {
        if (imdbIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.query("""
                SELECT m.imdb_id, m.title, m.poster, m.year_val, m.genre FROM movies m WHERE m.imdb_id IN (:ids)
                UNION ALL
                SELECT g.imdb_id, g.title, g.poster, g.year_val, g.genre FROM watch_group_movies g
                 WHERE g.group_id = :group AND g.imdb_id IN (:ids) AND g.title IS NOT NULL
                   AND NOT EXISTS (SELECT 1 FROM movies m WHERE m.imdb_id = g.imdb_id)
                """, new MapSqlParameterSource("ids", imdbIds).addValue("group", groupId),
                (rs, i) -> new Film(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5))).stream()
                .collect(Collectors.toMap(Film::imdbId, Function.identity(), (a, b) -> a));
    }

    private Vote vote(ResultSet rs, int i) throws SQLException {
        long by = rs.getLong("started_by");
        Long startedBy = rs.wasNull() ? null : by;
        return new Vote(rs.getLong("id"), rs.getLong("group_id"), startedBy,
                time(rs.getTimestamp("created_at")), time(rs.getTimestamp("deadline_at")),
                time(rs.getTimestamp("closed_at")), rs.getString("outcome"), rs.getLong("seed"),
                rs.getString("winner_imdb_id"));
    }

    private static LocalDateTime time(Timestamp t) {
        return t == null ? null : t.toLocalDateTime();
    }
}
