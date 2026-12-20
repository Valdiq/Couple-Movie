package vladyslav.stasyshyn.couple_movie.translation;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.function.LongSupplier;

/**
 * F-13: at most {@code maxRequests} calls in any sliding {@code window} (TMDB allows about 40 per 10 s). Callers
 * block in {@link #acquire()} until a call is allowed. Time and sleeping are injectable for tests.
 */
public class WindowRateLimiter {

    /** Sleeps for the given number of milliseconds. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final int maxRequests;
    private final long windowNanos;
    private final LongSupplier nanoTime;
    private final Sleeper sleeper;
    private final ArrayDeque<Long> sent = new ArrayDeque<>();

    public WindowRateLimiter(int maxRequests, Duration window) {
        this(maxRequests, window, System::nanoTime, Thread::sleep);
    }

    public WindowRateLimiter(int maxRequests, Duration window, LongSupplier nanoTime, Sleeper sleeper) {
        if (maxRequests < 1 || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("maxRequests must be >= 1 and window > 0");
        }
        this.maxRequests = maxRequests;
        this.windowNanos = window.toNanos();
        this.nanoTime = nanoTime;
        this.sleeper = sleeper;
    }

    /** Waits until one more call fits in the window, then counts it. */
    public synchronized void acquire() throws InterruptedException {
        while (true) {
            long now = nanoTime.getAsLong();
            while (!sent.isEmpty() && now - sent.peekFirst() >= windowNanos) {
                sent.pollFirst();
            }
            if (sent.size() < maxRequests) {
                sent.addLast(now);
                return;
            }
            long waitNanos = windowNanos - (now - sent.peekFirst());
            sleeper.sleep(Math.max(1, waitNanos / 1_000_000 + 1));
        }
    }
}
