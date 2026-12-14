package vladyslav.stasyshyn.couple_movie.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Rate-limit settings (IMP-05), bound from {@code app.rate-limit}.
 *
 * @param enabled        switch all limits off (never in production)
 * @param forwardedHops  how the client IP is found: 0 = the TCP peer address; n = the n-th entry from the right
 *                       of {@code X-Forwarded-For} (1 on Cloud Run, which appends the real client address last;
 *                       entries further left are client-controlled and ignored)
 * @param maxKeys        upper bound of tracked keys per policy, so random keys cannot exhaust memory
 * @param policies       policy name to its limits; every limit must allow the request
 */
@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        int forwardedHops,
        long maxKeys,
        Map<String, List<Limit>> policies) {

    public RateLimitProperties {
        policies = policies == null ? Map.of() : Map.copyOf(policies);
        maxKeys = maxKeys <= 0 ? 100_000 : maxKeys;
    }

    /** {@code capacity} requests per {@code period}, refilled gradually. */
    public record Limit(long capacity, Duration period) {
    }
}
