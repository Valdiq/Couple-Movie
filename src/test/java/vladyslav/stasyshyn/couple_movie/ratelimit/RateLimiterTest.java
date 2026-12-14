package vladyslav.stasyshyn.couple_movie.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import vladyslav.stasyshyn.couple_movie.exception.RateLimitExceededException;

import jakarta.servlet.http.HttpServletRequestWrapper;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** IMP-05 (D-07, T-05, P-09): token buckets per policy and key, and a client IP the client cannot choose. */
class RateLimiterTest {

    private static RateLimiter limiter(boolean enabled, RateLimitProperties.Limit... limits) {
        return new RateLimiter(new RateLimitProperties(enabled, 1, 0, Map.of("p", List.of(limits))));
    }

    @Test
    void blocksAfterCapacityWithRetryAfter() {
        RateLimiter limiter = limiter(true, new RateLimitProperties.Limit(2, Duration.ofMinutes(1)));
        limiter.consume("p", "a");
        limiter.consume("p", "a");
        assertThatThrownBy(() -> limiter.consume("p", "a"))
                .isInstanceOfSatisfying(RateLimitExceededException.class, ex ->
                        assertThat(ex.getRetryAfterSeconds()).isBetween(1L, 60L));
        // Other keys and unknown policies are unaffected.
        assertThatCode(() -> limiter.consume("p", "b")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.consume("other", "a")).doesNotThrowAnyException();
    }

    @Test
    void everyLimitOfAPolicyMustAllowTheRequest() {
        RateLimiter limiter = limiter(true,
                new RateLimitProperties.Limit(100, Duration.ofMinutes(1)),
                new RateLimitProperties.Limit(1, Duration.ofDays(1)));
        limiter.consume("p", "a");
        assertThatThrownBy(() -> limiter.consume("p", "a"))
                .isInstanceOfSatisfying(RateLimitExceededException.class, ex ->
                        assertThat(ex.getRetryAfterSeconds()).isGreaterThan(3600));
    }

    @Test
    void disabledLimiterNeverBlocks() {
        RateLimiter limiter = limiter(false, new RateLimitProperties.Limit(1, Duration.ofMinutes(1)));
        for (int i = 0; i < 5; i++) {
            limiter.consume("p", "a");
        }
    }

    @Test
    void clientIpIgnoresClientControlledForwardedEntries() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Forwarded-For", "6.6.6.6, 203.0.113.7");
        // Wrapped like ForwardedHeaderFilter does, which hides the header and rewrites the remote address.
        HttpServletRequestWrapper wrapped = new HttpServletRequestWrapper(request) {
            @Override
            public String getRemoteAddr() {
                return "6.6.6.6";
            }

            @Override
            public String getHeader(String name) {
                return null;
            }
        };
        assertThat(RateLimitFilter.clientIp(wrapped, 1)).isEqualTo("203.0.113.7");
        assertThat(RateLimitFilter.clientIp(wrapped, 2)).isEqualTo("6.6.6.6");
        assertThat(RateLimitFilter.clientIp(wrapped, 3)).isEqualTo("10.0.0.1");
        assertThat(RateLimitFilter.clientIp(wrapped, 0)).isEqualTo("10.0.0.1");
    }
}
