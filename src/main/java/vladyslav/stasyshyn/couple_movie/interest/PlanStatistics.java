package vladyslav.stasyshyn.couple_movie.interest;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The owner's statistics page. Every number counts people (or couples), not clicks; weeks start on Monday, UTC. */
@Repository
@RequiredArgsConstructor
public class PlanStatistics {

    static final int WEEKS = 12;

    private final NamedParameterJdbcTemplate jdbc;

    /**
     * @param couples          couples where at least one partner opened the app that week
     * @param returningCouples those of them who were also there the week before
     * @param presses          people per plan and period, for example {@code DUO:MONTH}
     */
    public record Week(LocalDate start, long newUsers, long activePeople, long couples, long returningCouples,
                       long reachedLimit, long sawPrices, long pressed, Map<String, Long> presses, long unlocked,
                       long leftEmail) {
    }

    /** @param reached people who hit the free limit; null for locked features, which have no counter */
    public record SourceRow(String source, Long reached, long pressed) {
    }

    public record Answer(String plan, String text, LocalDateTime at) {
    }

    public record Subscriber(String email, List<String> plans, LocalDateTime since) {
    }

    /** @param countingSince first counted day, null before anything was counted */
    public record Report(LocalDate countingSince, List<Week> weeks, List<SourceRow> sources, List<Answer> answers,
                         List<Subscriber> emails) {
    }

    /** @param withoutUser leaves this account out (the owner's own clicks), or null */
    @Transactional(readOnly = true)
    public Report report(Long withoutUser) {
        LocalDate thisWeek = LocalDate.now(ZoneOffset.UTC).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate from = thisWeek.minusWeeks(WEEKS - 1L);
        MapSqlParameterSource p = new MapSqlParameterSource("skip", withoutUser == null ? -1L : withoutUser)
                .addValue("from", from).addValue("before", from.minusWeeks(1));
        LocalDate since = jdbc.queryForObject("SELECT min(day) FROM usage_events WHERE user_id <> :skip", p, LocalDate.class);

        Map<LocalDate, Long> users = byWeek("""
                SELECT date_trunc('week', created_date)::date AS week, count(*) AS n FROM users
                 WHERE created_date >= :from AND is_verified AND id <> :skip GROUP BY 1""", p);
        Map<LocalDate, Long> active = people("kind = 'ACTIVE'", p);
        Map<LocalDate, Long> limit = people("kind = 'LIMIT'", p);
        Map<LocalDate, Long> prices = people("kind = 'PRICES'", p);
        Map<LocalDate, Long> pressed = people("kind = 'PRESS'", p);
        Map<LocalDate, Long> unlocked = people("kind = 'UNLOCK'", p);
        Map<LocalDate, Long> emails = byWeek("""
                SELECT date_trunc('week', notify_at)::date AS week, count(DISTINCT user_id) AS n FROM plan_interest
                 WHERE notify_at >= :from AND user_id <> :skip GROUP BY 1""", p);
        String couples = """
                WITH couples AS (
                    SELECT DISTINCT date_trunc('week', day)::date AS week, least(user_id, partner_id) AS a, greatest(user_id, partner_id) AS b
                      FROM usage_events
                     WHERE kind = 'ACTIVE' AND partner_id IS NOT NULL AND day >= :before AND user_id <> :skip)
                """;
        Map<LocalDate, Long> together = byWeek(couples + "SELECT week, count(*) AS n FROM couples GROUP BY week", p);
        Map<LocalDate, Long> returning = byWeek(couples + """
                SELECT c.week, count(*) AS n FROM couples c
                  JOIN couples l ON l.a = c.a AND l.b = c.b AND l.week = c.week - 7 GROUP BY c.week""", p);
        Map<LocalDate, Map<String, Long>> presses = new HashMap<>();
        jdbc.query("""
                SELECT date_trunc('week', day)::date AS week, detail, count(DISTINCT user_id) AS n FROM usage_events
                 WHERE kind = 'PRESS' AND day >= :from AND user_id <> :skip GROUP BY 1, 2""", p, rs -> {
            presses.computeIfAbsent(rs.getObject("week", LocalDate.class), w -> new HashMap<>())
                    .put(rs.getString("detail"), rs.getLong("n"));
        });

        // Weeks before counting began would read as "nobody came", so they are left out.
        List<Week> weeks = new ArrayList<>();
        for (LocalDate w = thisWeek; since != null && !w.isBefore(from) && !w.plusDays(6).isBefore(since); w = w.minusWeeks(1)) {
            weeks.add(new Week(w, n(users, w), n(active, w), n(together, w), n(returning, w), n(limit, w), n(prices, w),
                    n(pressed, w), presses.getOrDefault(w, Map.of()), n(unlocked, w), n(emails, w)));
        }
        return new Report(since, weeks, sources(p), answers(p), subscribers(p));
    }

    private List<SourceRow> sources(MapSqlParameterSource p) {
        return jdbc.query("""
                SELECT name, count(DISTINCT user_id) FILTER (WHERE kind = 'LIMIT') AS reached,
                       count(DISTINCT user_id) FILTER (WHERE kind = 'PRESS') AS pressed
                  FROM (SELECT user_id, kind, CASE kind WHEN 'LIMIT' THEN detail ELSE source END AS name FROM usage_events
                         WHERE kind IN ('LIMIT', 'PRESS') AND day >= :from AND user_id <> :skip) e
                 GROUP BY name ORDER BY pressed DESC, reached DESC, name""", p, (rs, i) -> {
            long reached = rs.getLong("reached");
            return new SourceRow(rs.getString("name"), reached == 0 ? null : reached, rs.getLong("pressed"));
        });
    }

    private List<Answer> answers(MapSqlParameterSource p) {
        return jdbc.query("""
                SELECT plan, answer, answered_at FROM plan_interest
                 WHERE answer IS NOT NULL AND user_id <> :skip ORDER BY answered_at DESC LIMIT 200""", p,
                (rs, i) -> new Answer(rs.getString("plan"), rs.getString("answer"), rs.getObject("answered_at", LocalDateTime.class)));
    }

    private List<Subscriber> subscribers(MapSqlParameterSource p) {
        return jdbc.query("""
                SELECT u.email, string_agg(i.plan, ',' ORDER BY i.pressed_at) AS plans, min(i.notify_at) AS since
                  FROM plan_interest i JOIN users u ON u.id = i.user_id
                 WHERE i.notify_at IS NOT NULL AND u.is_verified AND u.id <> :skip GROUP BY u.id, u.email ORDER BY since DESC""", p,
                (rs, i) -> new Subscriber(rs.getString("email"), List.of(rs.getString("plans").split(",")),
                        rs.getObject("since", LocalDateTime.class)));
    }

    /** @param where a fixed condition from this class, never user input */
    private Map<LocalDate, Long> people(String where, MapSqlParameterSource p) {
        return byWeek("SELECT date_trunc('week', day)::date AS week, count(DISTINCT user_id) AS n FROM usage_events WHERE "
                + where + " AND day >= :from AND user_id <> :skip GROUP BY 1", p);
    }

    private Map<LocalDate, Long> byWeek(String sql, MapSqlParameterSource p) {
        Map<LocalDate, Long> out = new HashMap<>();
        jdbc.query(sql, p, rs -> {
            out.put(rs.getObject("week", LocalDate.class), rs.getLong("n"));
        });
        return out;
    }

    private static long n(Map<LocalDate, Long> counts, LocalDate week) {
        return counts.getOrDefault(week, 0L);
    }
}
