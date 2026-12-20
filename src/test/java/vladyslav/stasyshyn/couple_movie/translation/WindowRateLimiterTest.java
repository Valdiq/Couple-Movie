package vladyslav.stasyshyn.couple_movie.translation;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** F-13: the TMDB limiter never lets more than the configured calls into any sliding window. */
class WindowRateLimiterTest {

    private final AtomicLong now = new AtomicLong();
    private final List<Long> sleeps = new ArrayList<>();
    private final List<Long> grantedAt = new ArrayList<>();

    private WindowRateLimiter limiter(int max, Duration window) {
        return new WindowRateLimiter(max, window, now::get, millis -> {
            sleeps.add(millis);
            now.addAndGet(millis * 1_000_000);
        });
    }

    @Test
    void fortyCallsPassAtOnceAndTheFortyFirstWaitsForTheWindow() throws Exception {
        WindowRateLimiter limiter = limiter(40, Duration.ofSeconds(10));
        for (int i = 0; i < 40; i++) {
            limiter.acquire();
        }
        assertThat(sleeps).isEmpty();

        limiter.acquire();
        assertThat(sleeps).hasSize(1);
        assertThat(now.get()).isGreaterThanOrEqualTo(Duration.ofSeconds(10).toNanos());
    }

    @Test
    void noWindowEverHoldsMoreThanTheLimit() throws Exception {
        WindowRateLimiter limiter = limiter(3, Duration.ofSeconds(1));
        for (int i = 0; i < 20; i++) {
            limiter.acquire();
            grantedAt.add(now.get());
            now.addAndGet(100_000_000); // 100 ms of work per call
        }
        long window = Duration.ofSeconds(1).toNanos();
        for (int i = 3; i < grantedAt.size(); i++) {
            assertThat(grantedAt.get(i) - grantedAt.get(i - 3)).isGreaterThanOrEqualTo(window);
        }
    }

    @Test
    void rejectsNonsenseSettings() {
        assertThatThrownBy(() -> new WindowRateLimiter(0, Duration.ofSeconds(10))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WindowRateLimiter(1, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }
}
