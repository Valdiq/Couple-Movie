package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Base class for errors whose message is written for the end user and is safe to return.
 * The global handler maps it to an RFC 7807 problem with {@link #getStatus()}.
 * P5.2: every problem carries a stable {@code code}. Exceptions without their own code get the generic code of their
 * status ({@link GlobalExceptionHandler#statusCode}); the English {@code detail} stays for logs and English users.
 */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String message) {
        this(status, null, message);
    }

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** Extra problem properties the frontend reads next to {@code code}; none by default. */
    public Map<String, Object> getProperties() {
        return Map.of();
    }

    /** A stable, specific error id (for example {@code USERNAME_TAKEN}), or null for the status's generic code. */
    public String getCode() {
        return code;
    }
}
