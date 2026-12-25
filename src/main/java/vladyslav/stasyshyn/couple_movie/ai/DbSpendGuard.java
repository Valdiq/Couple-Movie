package vladyslav.stasyshyn.couple_movie.ai;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;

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
    public void record(String model, long inputTokens, long outputTokens) {
        long tokens = inputTokens + outputTokens;
        if (tokens <= 0) {
            return;
        }
        Long total = jdbc.queryForObject("insert into ai_daily_spend (day, tokens) values (?, ?) "
                + "on conflict (day) do update set tokens = ai_daily_spend.tokens + excluded.tokens returning tokens",
                Long.class, today(), tokens);
        jdbc.update("insert into ai_usage (day, model, calls, input_tokens, output_tokens) values (?, ?, 1, ?, ?) "
                + "on conflict (day, model) do update set calls = ai_usage.calls + 1, "
                + "input_tokens = ai_usage.input_tokens + excluded.input_tokens, "
                + "output_tokens = ai_usage.output_tokens + excluded.output_tokens", today(), model, inputTokens, outputTokens);
        SafetyLog.aiTokens(model, inputTokens, outputTokens, total == null ? 0 : total, props.dailyTokenBudget());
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
