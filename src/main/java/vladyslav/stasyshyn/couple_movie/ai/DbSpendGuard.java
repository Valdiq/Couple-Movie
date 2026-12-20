package vladyslav.stasyshyn.couple_movie.ai;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * IMP-16: the global daily AI spend cap in the database, shared by every app instance. A turn checks before each
 * model call and adds its tokens after it, so the day can end at most one call over the budget.
 */
@Component
@RequiredArgsConstructor
public class DbSpendGuard implements SpendGuard {

    private final JdbcTemplate jdbc;
    private final AiChatProperties props;

    @Override
    public boolean hasBudget() {
        if (props.dailyTokenBudget() <= 0) {
            return false;
        }
        return tokensToday() < props.dailyTokenBudget();
    }

    @Override
    public boolean hasBudget(double share) {
        if (props.dailyTokenBudget() <= 0 || share <= 0) {
            return false;
        }
        return tokensToday() < props.dailyTokenBudget() * Math.min(share, 1.0);
    }

    @Override
    public void record(long tokens) {
        if (tokens <= 0) {
            return;
        }
        jdbc.update("insert into ai_daily_spend (day, tokens) values (?, ?) "
                + "on conflict (day) do update set tokens = ai_daily_spend.tokens + excluded.tokens", today(), tokens);
    }

    public long tokensToday() {
        Long tokens = jdbc.query("select tokens from ai_daily_spend where day = ?",
                rs -> rs.next() ? rs.getLong(1) : 0L, today());
        return tokens == null ? 0L : tokens;
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }
}
