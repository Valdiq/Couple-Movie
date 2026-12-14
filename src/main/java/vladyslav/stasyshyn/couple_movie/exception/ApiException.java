package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

/**
 * Base class for errors whose message is written for the end user and is safe to return.
 * The global handler maps it to an RFC 7807 problem with {@link #getStatus()}.
 */
public class ApiException extends RuntimeException {
    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
