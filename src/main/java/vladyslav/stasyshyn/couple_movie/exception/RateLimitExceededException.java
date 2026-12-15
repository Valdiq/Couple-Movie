package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

/** Too many requests for one rate-limit key (IMP-05). The handler adds a {@code Retry-After} header. */
public class RateLimitExceededException extends ApiException {

    public static final String MESSAGE = "Too many requests. Please wait a moment and try again.";

    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", MESSAGE);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
