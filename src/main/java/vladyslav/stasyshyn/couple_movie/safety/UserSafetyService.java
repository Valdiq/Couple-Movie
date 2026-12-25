package vladyslav.stasyshyn.couple_movie.safety;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

/** The owner's user list with pause, ban and undo. */
@Service
@RequiredArgsConstructor
public class UserSafetyService {

    static final int PAGE_SIZE = 25;

    /**
     * @param aiQuestions AI chat messages in the current allowance period: this week on the free plan, else this month.
     *                    A couple on Duo counts on the person who pays. Stopped answers count too.
     * @param aiPeriod    WEEK or MONTH
     * @param status      ACTIVE, PAUSED or BANNED
     * @param until       when a pause ends, null = until undone
     * @param locked      the caller's own or another admin account, which can't be paused or banned
     */
    public record Row(long id, String email, String username, Instant joined, String plan, int aiQuestions,
                      String aiPeriod, String status, Instant until, boolean locked) {
    }

    public record Page(List<Row> users, int page, int pages, long total) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final UserRepository users;

    /** @param query part of an email or username, or a user number; blank = everyone, newest first */
    @Transactional(readOnly = true)
    public Page list(String query, int page) {
        String text = query == null ? "" : query.strip();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        MapSqlParameterSource p = new MapSqlParameterSource("text", text.toLowerCase())
                .addValue("id", text.matches("\\d{1,18}") ? Long.parseLong(text) : -1L)
                .addValue("week", today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
                .addValue("month", today.withDayOfMonth(1))
                .addValue("now", LocalDateTime.now(ZoneOffset.UTC))
                .addValue("limit", PAGE_SIZE).addValue("offset", (long) Math.max(0, page) * PAGE_SIZE);
        // strpos instead of LIKE: "_" and "%" in an email are plain characters.
        String where = " FROM users u WHERE (:text = '' OR u.id = :id OR strpos(lower(u.email), :text) > 0"
                + " OR strpos(lower(coalesce(u.username, '')), :text) > 0)";
        Long total = jdbc.queryForObject("SELECT count(*)" + where, p, Long.class);
        List<Row> rows = jdbc.query("""
                SELECT u.id, u.email, u.username, u.created_date, u.role, u.group_plan_slots,
                       CASE WHEN u.duo_trial_ends_at > :now THEN 'DUO' ELSE coalesce(u.subscription_plan, 'FREE') END AS plan,
                       CASE WHEN u.ai_chat_week_start = :week THEN u.ai_chat_messages_this_week ELSE 0 END AS week_count,
                       CASE WHEN u.ai_chat_month_start = :month THEN u.ai_chat_messages_this_month ELSE 0 END AS month_count,
                       CASE WHEN u.block_type IS NOT NULL AND (u.blocked_until IS NULL OR u.blocked_until > :now)
                            THEN u.block_type ELSE 'ACTIVE' END AS status,
                       u.blocked_until
                """ + where + " ORDER BY u.id DESC LIMIT :limit OFFSET :offset", p, (rs, i) -> {
            boolean free = "FREE".equals(rs.getString("plan"));
            String status = rs.getString("status");
            LocalDateTime joined = rs.getObject("created_date", LocalDateTime.class);
            LocalDateTime until = rs.getObject("blocked_until", LocalDateTime.class);
            return new Row(rs.getLong("id"), rs.getString("email"), rs.getString("username"),
                    joined == null ? null : joined.toInstant(ZoneOffset.UTC),
                    free && rs.getObject("group_plan_slots") != null ? "GROUP" : rs.getString("plan"),
                    rs.getInt(free ? "week_count" : "month_count"), free ? "WEEK" : "MONTH", status,
                    until == null || "ACTIVE".equals(status) ? null : until.toInstant(ZoneOffset.UTC),
                    Role.ADMIN.name().equals(rs.getString("role")));
        });
        long count = total == null ? 0 : total;
        return new Page(rows, Math.max(0, page), (int) Math.max(1, (count + PAGE_SIZE - 1) / PAGE_SIZE), count);
    }

    /** @param days null = until undone */
    @Transactional
    public void pause(User admin, long userId, Integer days) {
        block(admin, userId, BlockType.PAUSED,
                days == null ? null : LocalDateTime.now(ZoneOffset.UTC).plusDays(days));
    }

    @Transactional
    public void ban(User admin, long userId) {
        block(admin, userId, BlockType.BANNED, null);
    }

    @Transactional
    public void restore(User admin, long userId) {
        find(userId);
        users.setBlock(userId, null, null);
        SafetyLog.accountStatus(userId, "ACTIVE", admin.getId());
    }

    private void block(User admin, long userId, BlockType type, LocalDateTime until) {
        // Admins (the caller too) stay reachable, so nobody can lock the owner out of this page.
        if (find(userId).getRole() == Role.ADMIN) {
            throw new ConflictException("ADMIN_ACCOUNT", "An admin account can't be paused or banned.");
        }
        users.setBlock(userId, type.name(), until);
        SafetyLog.accountStatus(userId, type.name(), admin.getId());
    }

    private User find(long userId) {
        return users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
