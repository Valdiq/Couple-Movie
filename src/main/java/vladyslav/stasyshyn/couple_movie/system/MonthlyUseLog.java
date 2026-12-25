package vladyslav.stasyshyn.couple_movie.system;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Writes this month's database use and Google costs to the log for the monitoring page outside the app, once an hour
 * while the server is up. It asks Neon's API and BigQuery, never the database, so the database can keep sleeping.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MonthlyUseLog {

    private final NeonClient neon;
    private final CostClient costs;

    @Scheduled(initialDelay = 5, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
    public void write() {
        for (String environment : neon.environments()) {
            try {
                NeonClient.DatabaseUse use = neon.fetch(environment);
                SafetyLog.database(environment, use.computeHours().used(), use.storageBytes().used() / 1e6,
                        use.transferBytes().used() / 1e6);
            } catch (RuntimeException e) {
                log.warn("Neon use of {} not read: {}", environment, e.getClass().getSimpleName());
            }
        }
        if (costs.enabled()) {
            try {
                costs.fetch().ifPresent(c -> SafetyLog.cost(c.currency(), paid(c, CostClient.Part.BACKEND), paid(c, CostClient.Part.AI),
                        c.month().keySet().stream().mapToDouble(part -> paid(c, part)).sum()));
            } catch (IOException | RuntimeException e) {
                log.warn("Costs not read: {}", e.getClass().getSimpleName());
            }
        }
    }

    private static double paid(CostClient.Costs costs, CostClient.Part part) {
        CostClient.Amount amount = costs.month().get(part);
        return amount.cost() + amount.credits();
    }
}
