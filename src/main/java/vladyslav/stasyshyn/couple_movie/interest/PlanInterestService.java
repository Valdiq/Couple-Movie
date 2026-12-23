package vladyslav.stasyshyn.couple_movie.interest;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.limits.Entitlements;
import vladyslav.stasyshyn.couple_movie.limits.PaidPlan;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** People asking for a paid plan while payments are closed: nothing is charged, we note what they want. */
@Service
@RequiredArgsConstructor
public class PlanInterestService {

    private final JdbcTemplate jdbc;
    private final UsageEvents events;
    private final EntitlementService entitlements;
    private final PlanLimitsProperties limits;

    /**
     * @param emailMe         the person asked for an email when paid plans open
     * @param answer          what they would like to see in this plan, or null
     * @param unlockAvailable they can still use this plan free for {@code unlockDays}
     */
    public record Interest(boolean emailMe, String answer, boolean unlockAvailable, int unlockDays) {
    }

    public Interest press(User user, PaidPlan plan, BillingPeriod period, InterestSource source) {
        events.press(user, plan, period, source);
        touch(user, plan);
        return interest(user, plan);
    }

    /** The consent is one per person: switching it off clears it for every plan they asked for. */
    public Interest setNotify(User user, PaidPlan plan, boolean on) {
        if (on) {
            touch(user, plan);
            jdbc.update("UPDATE plan_interest SET notify_at = COALESCE(notify_at, ?) WHERE user_id = ? AND plan = ?",
                    now(), user.getId(), plan.name());
        } else {
            jdbc.update("UPDATE plan_interest SET notify_at = NULL WHERE user_id = ?", user.getId());
        }
        return interest(user, plan);
    }

    /** An empty answer removes the earlier one. */
    public Interest setAnswer(User user, PaidPlan plan, String answer) {
        String text = answer == null || answer.isBlank() ? null : answer.strip();
        touch(user, plan);
        jdbc.update("UPDATE plan_interest SET answer = ?, answered_at = ? WHERE user_id = ? AND plan = ?",
                text, text == null ? null : now(), user.getId(), plan.name());
        return interest(user, plan);
    }

    public Entitlements unlock(User user, PaidPlan plan) {
        Entitlements result = entitlements.startUnlock(user, plan);
        events.unlock(user, plan);
        return result;
    }

    private void touch(User user, PaidPlan plan) {
        jdbc.update("INSERT INTO plan_interest (user_id, plan, pressed_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                user.getId(), plan.name(), now());
    }

    private Interest interest(User user, PaidPlan plan) {
        List<String> answers = jdbc.queryForList("SELECT answer FROM plan_interest WHERE user_id = ? AND plan = ?",
                String.class, user.getId(), plan.name());
        boolean notify = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT count(*) > 0 FROM plan_interest WHERE user_id = ? AND notify_at IS NOT NULL", Boolean.class, user.getId()));
        return new Interest(notify, answers.isEmpty() ? null : answers.get(0), entitlements.unlockAvailable(user, plan),
                limits.unlockDays());
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
