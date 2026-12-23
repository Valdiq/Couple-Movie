package vladyslav.stasyshyn.couple_movie.night;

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

/** F-12: movie nights and their RSVPs (V17). */
@Repository
public class MovieNightRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public MovieNightRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Night(long id, String coupleKey, Long groupId, Long createdBy, LocalDateTime startsAt,
                        LocalDateTime localStart, String timeZone, Film film, Long voteId, boolean repeatWeekly,
                        long seriesId, String status, LocalDateTime watchedAt) {
        public boolean planned() {
            return "PLANNED".equals(status);
        }
    }

    /** A film as the night stores it. */
    public record Film(String imdbId, String title, String poster, String year) {
    }

    /** A night to insert; {@code seriesId} null starts a new series. */
    public record NewNight(String coupleKey, Long groupId, Long createdBy, LocalDateTime startsAt,
                           LocalDateTime localStart, String timeZone, Film film, Long voteId, boolean repeatWeekly,
                           Long seriesId, LocalDateTime remindedDay, LocalDateTime remindedHour) {
    }

    public record Rsvp(long nightId, long userId, String answer) {
    }

    /** Where a vote stands, for linking it and for the night it fills in. */
    public record VoteInfo(long groupId, boolean open, Long startedBy) {
    }

    private static final String COLUMNS = """
            id, couple_key, group_id, created_by, starts_at, local_start, time_zone, imdb_id, title, poster, year_val,
            vote_id, repeat_weekly, series_id, status, watched_at
            """;
    private static final String SELECT = "SELECT " + COLUMNS + " FROM movie_nights";

    /** Inserts a night; empty when its series already has a night at that local start (a repeat made twice). */
    public Optional<Long> insert(NewNight n, LocalDateTime now) {
        MapSqlParameterSource p = new MapSqlParameterSource("couple", n.coupleKey()).addValue("group", n.groupId())
                .addValue("by", n.createdBy()).addValue("now", now).addValue("starts", n.startsAt())
                .addValue("local", n.localStart()).addValue("zone", n.timeZone()).addValue("vote", n.voteId())
                .addValue("repeat", n.repeatWeekly()).addValue("series", n.seriesId())
                .addValue("day", n.remindedDay()).addValue("hour", n.remindedHour());
        film(p, n.film());
        List<Long> ids = jdbc.queryForList("""
                INSERT INTO movie_nights (couple_key, group_id, created_by, created_at, updated_at, starts_at,
                    local_start, time_zone, imdb_id, title, poster, year_val, vote_id, repeat_weekly, series_id,
                    reminded_day_at, reminded_hour_at)
                VALUES (:couple, :group, :by, :now, :now, :starts, :local, :zone, :imdb, :title, :poster, :year,
                    :vote, :repeat, :series, :day, :hour)
                ON CONFLICT DO NOTHING RETURNING id
                """, p, Long.class);
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        long id = ids.get(0);
        if (n.seriesId() == null) {
            jdbc.update("UPDATE movie_nights SET series_id = id WHERE id = :id", new MapSqlParameterSource("id", id));
        }
        return Optional.of(id);
    }

    public Optional<Night> find(long id) {
        return jdbc.query(SELECT + " WHERE id = :id", new MapSqlParameterSource("id", id), this::night)
                .stream().findFirst();
    }

    /** Locks the night row (RSVPs, edits and "watched" queue behind each other). */
    public Optional<Night> lock(long id) {
        return jdbc.query(SELECT + " WHERE id = :id FOR UPDATE", new MapSqlParameterSource("id", id), this::night)
                .stream().findFirst();
    }

    /** Planned nights from {@code since} on (a night that started recently still asks "how was it"). */
    public List<Night> upcoming(String coupleKey, Long groupId, LocalDateTime since, int limit) {
        return jdbc.query(SELECT + " WHERE " + scope(coupleKey) + """
                 AND status = 'PLANNED' AND starts_at >= :since ORDER BY starts_at, id LIMIT :limit
                """, scopeParams(coupleKey, groupId).addValue("since", since).addValue("limit", limit), this::night);
    }

    public List<Night> watched(String coupleKey, Long groupId, int limit) {
        return jdbc.query(SELECT + " WHERE " + scope(coupleKey) + """
                 AND status = 'WATCHED' ORDER BY watched_at DESC, id DESC LIMIT :limit
                """, scopeParams(coupleKey, groupId).addValue("limit", limit), this::night);
    }

    public int countFuture(String coupleKey, Long groupId, LocalDateTime now) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM movie_nights WHERE " + scope(coupleKey)
                        + " AND status = 'PLANNED' AND starts_at > :now",
                scopeParams(coupleKey, groupId).addValue("now", now), Integer.class);
        return n == null ? 0 : n;
    }

    /** Saves an edit; when the start {@code moved}, the reminder markers start over for the new time. */
    public void update(long id, LocalDateTime startsAt, LocalDateTime localStart, String timeZone, Film film,
                       boolean repeatWeekly, boolean moved, LocalDateTime remindedDay, LocalDateTime remindedHour,
                       LocalDateTime now) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", id).addValue("moved", moved).addValue("starts", startsAt)
                .addValue("local", localStart).addValue("zone", timeZone).addValue("repeat", repeatWeekly)
                .addValue("day", remindedDay).addValue("hour", remindedHour).addValue("now", now);
        film(p, film);
        jdbc.update("""
                UPDATE movie_nights SET starts_at = :starts, local_start = :local, time_zone = :zone, imdb_id = :imdb,
                    title = :title, poster = :poster, year_val = :year, repeat_weekly = :repeat,
                    reminded_day_at = CASE WHEN :moved THEN :day ELSE reminded_day_at END,
                    reminded_hour_at = CASE WHEN :moved THEN :hour ELSE reminded_hour_at END,
                    after_sent_at = CASE WHEN :moved THEN NULL ELSE after_sent_at END, updated_at = :now
                WHERE id = :id
                """, p);
    }

    public void setStatus(long id, String status, LocalDateTime watchedAt, LocalDateTime now) {
        jdbc.update("UPDATE movie_nights SET status = :status, watched_at = :watched, updated_at = :now WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("status", status).addValue("watched", watchedAt)
                        .addValue("now", now));
    }

    /** Links a vote; DuplicateKeyException when another night has it. */
    public void linkVote(long id, long voteId, LocalDateTime now) {
        jdbc.update("UPDATE movie_nights SET vote_id = :vote, updated_at = :now WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("vote", voteId).addValue("now", now));
    }

    public Optional<VoteInfo> vote(long voteId) {
        return jdbc.query("SELECT group_id, closed_at IS NULL, started_by FROM group_votes WHERE id = :id",
                new MapSqlParameterSource("id", voteId), (rs, i) -> {
                    long by = rs.getLong(3);
                    return new VoteInfo(rs.getLong(1), rs.getBoolean(2), rs.wasNull() ? null : by);
                }).stream().findFirst();
    }

    /** The ids of the open votes among these. */
    public List<Long> openVotes(Collection<Long> voteIds) {
        if (voteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.queryForList("SELECT id FROM group_votes WHERE id IN (:ids) AND closed_at IS NULL",
                new MapSqlParameterSource("ids", voteIds), Long.class);
    }

    /** Fills the vote's winner into the planned night it was started for; returns that night's id. */
    public List<Long> fillFromVote(long voteId, String imdbId, LocalDateTime now) {
        return jdbc.queryForList("""
                UPDATE movie_nights n SET imdb_id = c.imdb_id, title = c.title, poster = c.poster, year_val = c.year_val,
                    updated_at = :now
                  FROM group_vote_candidates c
                 WHERE n.vote_id = :vote AND n.status = 'PLANNED' AND c.vote_id = :vote AND c.imdb_id = :imdb
                RETURNING n.id
                """, new MapSqlParameterSource("vote", voteId).addValue("imdb", imdbId).addValue("now", now), Long.class);
    }

    public boolean hasNightForVote(long voteId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM movie_nights WHERE vote_id = :vote)",
                new MapSqlParameterSource("vote", voteId), Boolean.class));
    }

    public Optional<Film> voteCandidate(long voteId, String imdbId) {
        return jdbc.query("""
                SELECT imdb_id, title, poster, year_val FROM group_vote_candidates WHERE vote_id = :vote AND imdb_id = :imdb
                """, new MapSqlParameterSource("vote", voteId).addValue("imdb", imdbId),
                (rs, i) -> new Film(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .stream().findFirst();
    }

    /** The zone of the group's latest night, used for a night made from a vote. */
    public Optional<String> latestZone(long groupId) {
        return jdbc.queryForList("""
                SELECT time_zone FROM movie_nights WHERE group_id = :group ORDER BY created_at DESC, id DESC LIMIT 1
                """, new MapSqlParameterSource("group", groupId), String.class).stream().findFirst();
    }

    // ------------------------------------------------------------------ RSVPs

    public List<Rsvp> rsvps(Collection<Long> nightIds) {
        if (nightIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("SELECT night_id, user_id, answer FROM movie_night_rsvps WHERE night_id IN (:ids)",
                new MapSqlParameterSource("ids", nightIds),
                (rs, i) -> new Rsvp(rs.getLong(1), rs.getLong(2), rs.getString(3)));
    }

    public void upsertRsvp(long nightId, long userId, String answer, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO movie_night_rsvps (night_id, user_id, answer, answered_at) VALUES (:night, :user, :answer, :now)
                ON CONFLICT (night_id, user_id) DO UPDATE SET answer = EXCLUDED.answer, answered_at = EXCLUDED.answered_at
                """, new MapSqlParameterSource("night", nightId).addValue("user", userId).addValue("answer", answer)
                .addValue("now", now));
    }

    // ------------------------------------------------------------------ reminder claims (each night exactly once)

    /** 24 hours before; a night already inside the last hour gets the 1-hour reminder instead. */
    public List<Night> claimDayReminders(LocalDateTime now, int limit) {
        return claim("reminded_day_at", """
                reminded_day_at IS NULL AND starts_at <= :now + interval '24 hours' AND starts_at > :now + interval '1 hour'
                """, "", now, limit);
    }

    /** 1 hour before (also settles the 24-hour one, so a late scheduler never sends both). */
    public List<Night> claimHourReminders(LocalDateTime now, int limit) {
        return claim("reminded_hour_at", """
                reminded_hour_at IS NULL AND starts_at <= :now + interval '1 hour' AND starts_at > :now
                """, ", reminded_day_at = COALESCE(reminded_day_at, :now)", now, limit);
    }

    /** 3 hours after the start, for 2 days (a scheduler back from a long outage does not prompt for old nights). */
    public List<Night> claimAfterPrompts(LocalDateTime now, int limit) {
        return claim("after_sent_at", """
                after_sent_at IS NULL AND starts_at <= :now - interval '3 hours' AND starts_at > :now - interval '2 days'
                """, "", now, limit);
    }

    /** When one of the three claims above will next find something. */
    public Optional<LocalDateTime> nextDue(LocalDateTime now) {
        return Optional.ofNullable(jdbc.queryForObject("""
                SELECT min(LEAST(
                    CASE WHEN reminded_day_at IS NULL AND starts_at > :now + interval '1 hour'
                         THEN starts_at - interval '24 hours' END,
                    CASE WHEN reminded_hour_at IS NULL AND starts_at > :now THEN starts_at - interval '1 hour' END,
                    CASE WHEN after_sent_at IS NULL AND starts_at > :now - interval '2 days'
                         THEN starts_at + interval '3 hours' END))
                FROM movie_nights WHERE status = 'PLANNED'
                """, new MapSqlParameterSource("now", now), LocalDateTime.class));
    }

    private List<Night> claim(String column, String due, String alsoSet, LocalDateTime now, int limit) {
        String sql = "UPDATE movie_nights SET " + column + " = :now" + alsoSet
                + " WHERE id IN (SELECT id FROM movie_nights WHERE status = 'PLANNED' AND " + due
                + " ORDER BY starts_at LIMIT :limit FOR UPDATE SKIP LOCKED)"
                + " AND " + column + " IS NULL RETURNING " + COLUMNS;
        return jdbc.query(sql, new MapSqlParameterSource("now", now).addValue("limit", limit), this::night);
    }

    // ------------------------------------------------------------------ films and lists

    /** A film from the catalogue, else from the couple's or the group's list. */
    public Optional<Film> film(String imdbId, String coupleKey, Long groupId) {
        String list = coupleKey != null
                ? "SELECT imdb_id, title, poster, year_val FROM couple_movies WHERE couple_key = :couple AND imdb_id = :imdb AND title IS NOT NULL AND title <> ''"
                : "SELECT imdb_id, title, poster, year_val FROM watch_group_movies WHERE group_id = :group AND imdb_id = :imdb AND title IS NOT NULL";
        return jdbc.query("SELECT imdb_id, title, poster, year_val FROM movies WHERE imdb_id = :imdb UNION ALL " + list,
                new MapSqlParameterSource("imdb", imdbId).addValue("couple", coupleKey).addValue("group", groupId),
                (rs, i) -> new Film(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .stream().findFirst();
    }

    /** Marks the film watched on the couple's list; adds it when {@code mayAdd} (the list has room). */
    public void watchedOnCoupleList(String coupleKey, long userId, Film film, boolean mayAdd, LocalDateTime now) {
        MapSqlParameterSource p = new MapSqlParameterSource("couple", coupleKey).addValue("user", userId)
                .addValue("now", now);
        film(p, film);
        int updated = jdbc.update("""
                UPDATE couple_movies SET watch_status = 'WATCHED' WHERE couple_key = :couple AND imdb_id = :imdb
                """, p);
        if (updated == 0 && mayAdd) {
            jdbc.update("""
                    INSERT INTO couple_movies (couple_key, imdb_id, title, poster, year_val, added_by_user_id,
                        user_you_added, partner_added, user1_id, watch_status, created_at)
                    VALUES (:couple, :imdb, :title, left(:poster, 1000), :year, :user, true, false, :user, 'WATCHED', :now)
                    ON CONFLICT (couple_key, imdb_id) DO UPDATE SET watch_status = 'WATCHED'
                    """, p);
        }
    }

    /** Marks the film watched on the group's list; adds it when {@code mayAdd}. The caller holds the night lock. */
    public void watchedOnGroupList(long groupId, long userId, Film film, boolean mayAdd, LocalDateTime now) {
        MapSqlParameterSource p = new MapSqlParameterSource("group", groupId).addValue("user", userId)
                .addValue("now", now);
        film(p, film);
        int updated = jdbc.update("""
                UPDATE watch_group_movies SET watch_status = 'WATCHED' WHERE group_id = :group AND imdb_id = :imdb
                """, p);
        if (updated == 0 && mayAdd) {
            jdbc.update("""
                    INSERT INTO watch_group_movies (group_id, imdb_id, title, poster, year_val, added_by_user_id,
                        watch_status, created_at)
                    VALUES (:group, :imdb, :title, left(:poster, 255), :year, :user, 'WATCHED', :now)
                    """, p);
        }
    }

    // ------------------------------------------------------------------ internals

    private static String scope(String coupleKey) {
        return coupleKey != null ? "couple_key = :couple" : "group_id = :group";
    }

    private static MapSqlParameterSource scopeParams(String coupleKey, Long groupId) {
        return new MapSqlParameterSource("couple", coupleKey).addValue("group", groupId);
    }

    private static void film(MapSqlParameterSource p, Film film) {
        p.addValue("imdb", film == null ? null : film.imdbId()).addValue("title", film == null ? null : film.title())
                .addValue("poster", film == null ? null : film.poster())
                .addValue("year", film == null ? null : film.year());
    }

    private Night night(ResultSet rs, int i) throws SQLException {
        long by = rs.getLong("created_by");
        Long createdBy = rs.wasNull() ? null : by;
        long group = rs.getLong("group_id");
        Long groupId = rs.wasNull() ? null : group;
        long vote = rs.getLong("vote_id");
        Long voteId = rs.wasNull() ? null : vote;
        String imdb = rs.getString("imdb_id");
        Film film = imdb == null ? null : new Film(imdb, rs.getString("title"), rs.getString("poster"),
                rs.getString("year_val"));
        long series = rs.getLong("series_id");
        long seriesId = rs.wasNull() ? rs.getLong("id") : series;
        return new Night(rs.getLong("id"), rs.getString("couple_key"), groupId, createdBy,
                time(rs.getTimestamp("starts_at")), time(rs.getTimestamp("local_start")), rs.getString("time_zone"),
                film, voteId, rs.getBoolean("repeat_weekly"), seriesId,
                rs.getString("status"), time(rs.getTimestamp("watched_at")));
    }

    private static LocalDateTime time(Timestamp t) {
        return t == null ? null : t.toLocalDateTime();
    }
}
