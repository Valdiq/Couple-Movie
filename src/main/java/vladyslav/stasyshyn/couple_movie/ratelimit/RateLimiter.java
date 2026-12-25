package vladyslav.stasyshyn.couple_movie.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.stereotype.Component;
import vladyslav.stasyshyn.couple_movie.exception.RateLimitExceededException;
import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Token-bucket limits per policy and key (IMP-05, findings D-07, T-05, P-09).
 *
 * <p>shortcut: buckets live in this JVM's memory, so each instance counts on its own and a restart resets them.
 * That is enough for one Cloud Run instance; with more instances (max-instances > 1) move the buckets to a
 * shared store (Bucket4j's JDBC/Postgres or Redis proxy manager) so the limits hold across instances.
 */
@Component
public class RateLimiter {

    private final RateLimitProperties properties;
    private final Map<String, Cache<String, Bucket>> buckets = new ConcurrentHashMap<>();

    public RateLimiter(RateLimitProperties properties) {
        this.properties = properties;
    }

    /**
     * Takes one token for {@code key} under {@code policy}.
     *
     * @throws RateLimitExceededException when the key has no tokens left
     */
    public void consume(String policy, String key) {
        if (!properties.enabled() || key == null || key.isBlank()) {
            return;
        }
        List<RateLimitProperties.Limit> limits = properties.policies().get(policy);
        if (limits == null || limits.isEmpty()) {
            return;
        }
        Bucket bucket = buckets.computeIfAbsent(policy, p -> newCache(limits)).get(key, k -> newBucket(limits));
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            SafetyLog.limitReached(policy, key);
            throw new RateLimitExceededException(
                    TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill() + 999_999_999L));
        }
    }

    private Cache<String, Bucket> newCache(List<RateLimitProperties.Limit> limits) {
        // A bucket idle for its longest period is full again, so dropping it changes nothing.
        Duration longest = limits.stream().map(RateLimitProperties.Limit::period)
                .max(Duration::compareTo).orElse(Duration.ofHours(1));
        return Caffeine.newBuilder()
                .expireAfterAccess(longest)
                .maximumSize(properties.maxKeys())
                .build();
    }

    private static Bucket newBucket(List<RateLimitProperties.Limit> limits) {
        var builder = Bucket.builder();
        for (RateLimitProperties.Limit limit : limits) {
            builder.addLimit(Bandwidth.builder()
                    .capacity(limit.capacity())
                    .refillGreedy(limit.capacity(), limit.period())
                    .build());
        }
        return builder.build();
    }
}
