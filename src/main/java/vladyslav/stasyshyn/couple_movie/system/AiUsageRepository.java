package vladyslav.stasyshyn.couple_movie.system;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.ai.AiChatProperties;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** AI use of this environment, counted by the app itself, so it is live. Costs are estimates at list prices. */
@Repository
@RequiredArgsConstructor
public class AiUsageRepository {

    static final int CHART_DAYS = 30;

    /** @param usd null when a model has no price in the settings */
    public record ModelUse(String model, long calls, long inputTokens, long outputTokens, Double usd) {
    }

    public record DayUse(LocalDate day, long calls, double usd) {
    }

    /**
     * @param tokensToday  what the daily limit counts; can be above the sum of {@code today} on the day this started
     * @param dailyLimit   tokens per UTC day after which AI pauses until midnight UTC
     */
    public record AiUse(long tokensToday, long dailyLimit, List<ModelUse> today, List<ModelUse> month, List<DayUse> days) {
    }

    private final JdbcTemplate jdbc;
    private final AiChatProperties chat;
    private final SystemProperties props;

    public AiUse read() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate chartStart = today.minusDays(CHART_DAYS - 1L);
        Map<LocalDate, DayUse> days = new TreeMap<>();
        for (LocalDate d = chartStart; !d.isAfter(today); d = d.plusDays(1)) {
            days.put(d, new DayUse(d, 0, 0));
        }
        jdbc.query("select day, model, calls, input_tokens, output_tokens from ai_usage where day >= ?", rs -> {
            Double usd = usd(rs.getString("model"), rs.getLong("input_tokens"), rs.getLong("output_tokens"));
            long calls = rs.getLong("calls");
            days.computeIfPresent(rs.getObject("day", LocalDate.class),
                    (d, u) -> new DayUse(d, u.calls() + calls, u.usd() + (usd == null ? 0 : usd)));
        }, chartStart);
        Long tokens = jdbc.query("select tokens from ai_daily_spend where day = ?",
                rs -> rs.next() ? rs.getLong(1) : 0L, today);
        return new AiUse(tokens == null ? 0 : tokens, chat.dailyTokenBudget(), since(today),
                since(today.withDayOfMonth(1)), new ArrayList<>(days.values()));
    }

    private List<ModelUse> since(LocalDate from) {
        return jdbc.query("select model, sum(calls) c, sum(input_tokens) i, sum(output_tokens) o from ai_usage "
                + "where day >= ? group by model order by model", (rs, n) -> new ModelUse(rs.getString("model"),
                rs.getLong("c"), rs.getLong("i"), rs.getLong("o"),
                usd(rs.getString("model"), rs.getLong("i"), rs.getLong("o"))), from);
    }

    private Double usd(String model, long input, long output) {
        SystemProperties.AiPrice price = props.aiPrices().get(model);
        return price == null ? null : (input * price.input() + output * price.output()) / 1_000_000;
    }
}
