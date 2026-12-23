package vladyslav.stasyshyn.couple_movie.interest;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.limits.PaidPlan;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimit;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Counts what people do around the plans, for the owner's statistics page: at most one small row per person, day and
 * action, never any text or film. Counting never breaks the request it belongs to.
 *
 * <p>Call it outside a transaction that locks the user's row: the insert checks the foreign key to that row.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UsageEvents {

    /** The Privacy page promises this. */
    static final int KEEP_DAYS = 180;

    private final JdbcTemplate jdbc;
    private final AtomicReference<LocalDate> cleaned = new AtomicReference<>();

    /** The user opened the app. */
    public void active(User user) {
        if (user != null) {
            add(user, "ACTIVE", "", "", user.getPartnerId());
        }
    }

    public void limit(User user, PlanLimit limit) {
        add(user, "LIMIT", limit.name(), "", null);
    }

    public void prices(User user, InterestSource source) {
        add(user, "PRICES", "", name(source), null);
    }

    public void press(User user, PaidPlan plan, BillingPeriod period, InterestSource source) {
        add(user, "PRESS", plan + ":" + period, name(source), null);
    }

    public void unlock(User user, PaidPlan plan) {
        add(user, "UNLOCK", plan.name(), "", null);
    }

    private void add(User user, String kind, String detail, String source, Long partnerId) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        try {
            jdbc.update("""
                    INSERT INTO usage_events (user_id, day, kind, detail, source, partner_id) VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT DO NOTHING""", user.getId(), today, kind, detail, source, partnerId);
            // Old rows go with the first action of a day, so no timer keeps the database awake.
            if (!today.equals(cleaned.getAndSet(today))) {
                jdbc.update("DELETE FROM usage_events WHERE day < ?", today.minusDays(KEEP_DAYS));
            }
        } catch (DataAccessException e) {
            log.warn("Could not count {}: {}", kind, e.getMostSpecificCause().getMessage());
        }
    }

    private static String name(InterestSource source) {
        return source == null ? "" : source.name();
    }
}
