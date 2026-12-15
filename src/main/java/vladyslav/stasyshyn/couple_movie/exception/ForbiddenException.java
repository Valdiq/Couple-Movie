package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

public class ForbiddenException extends ApiException {
    public ForbiddenException(String message) {
        super(HttpStatus.FORBIDDEN, message);
    }

    /** P5.2: {@code code} is a stable id the frontend translates; see {@link ApiException#getCode()}. */
    public ForbiddenException(String code, String message) {
        super(HttpStatus.FORBIDDEN, code, message);
    }
}
