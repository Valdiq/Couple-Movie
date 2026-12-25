package vladyslav.stasyshyn.couple_movie.safety;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * One line per event that the monitoring page outside the app counts and alerts on: {@code EVENT <name> key=value ...}.
 * The names and keys are read there, so changing one breaks a chart or an alert (docs/factory/deploy.md,
 * "Monitoring page"). Never put emails, names or anything a person typed in a line; users appear by number.
 */
public final class SafetyLog {

    private static final Logger log = LoggerFactory.getLogger("safety");

    private SafetyLog() {
    }

    public static void loginFailed() {
        log.info("EVENT login_failed");
    }

    public static void loginBlocked(Long userId) {
        log.info("EVENT login_blocked user={}", userId);
    }

    public static void newAccount(Long userId, String via) {
        log.info("EVENT new_account user={} via={}", userId, via);
    }

    /** @param key the limiter's own key; only addresses and user numbers are logged, never the email some limits use */
    public static void limitReached(String policy, String key) {
        boolean safe = key.startsWith("ip:") || key.startsWith("user:");
        log.info("EVENT limit_reached policy={} by={}", policy, safe ? key : "account");
    }

    public static void aiChat(Long userId, String result, long tokens) {
        log.info("EVENT ai_chat user={} result={} tokens={}", userId, result, tokens);
    }

    public static void aiTokens(String model, long input, long output, long today, long limit) {
        log.info("EVENT ai_tokens model={} input={} output={} today={} limit={}", model, input, output, today, limit);
        measure("ai_tokens_today", "own", today);
    }

    public static void accountStatus(Long userId, String status, Long byUserId) {
        log.info("EVENT account_status user={} status={} by={}", userId, status, byUserId);
    }

    public static void aiSwitch(boolean on, Long byUserId) {
        log.info("EVENT ai_switch on={} by={}", on, byUserId);
    }

    /** A second subscription was paid for and ended at once: its payment needs a refund in Stripe. */
    public static void duplicateSubscription(Long userId) {
        log.error("EVENT duplicate_subscription user={}", userId);
    }

    /** This month so far, per database. */
    public static void database(String environment, double computeHours, double storageMb, double transferMb) {
        measure("db_hours", environment, computeHours);
        measure("db_storage_mb", environment, storageMb);
        measure("db_transfer_mb", environment, transferMb);
    }

    /** This month so far, after credits, for both environments together. */
    public static void cost(String currency, double backend, double ai, double total) {
        String unit = "_" + currency.toLowerCase(Locale.ROOT);
        measure("cost_backend" + unit, "all", backend);
        measure("cost_ai" + unit, "all", ai);
        measure("cost_total" + unit, "all", total);
    }

    /** A number to draw as a line, one per log line so that a single metric in Google Cloud can read them all. */
    private static void measure(String name, String environment, double value) {
        log.info("EVENT measure name={} env={} value={}", name, environment, BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP).toPlainString());
    }
}
