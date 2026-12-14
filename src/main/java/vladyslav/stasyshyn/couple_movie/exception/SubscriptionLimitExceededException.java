package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

public class SubscriptionLimitExceededException extends ApiException {
    public SubscriptionLimitExceededException(String message) {
        super(HttpStatus.FORBIDDEN, message);
    }
}
