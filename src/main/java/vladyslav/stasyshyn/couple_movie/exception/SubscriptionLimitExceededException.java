package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

public class SubscriptionLimitExceededException extends ApiException {
    /** Generic on purpose: the English detail names the limit and reset time; translations say it in general. */
    public static final String CODE = "LIMIT_EXCEEDED";

    public SubscriptionLimitExceededException(String message) {
        super(HttpStatus.FORBIDDEN, CODE, message);
    }
}
