package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

public class ConflictException extends ApiException {
    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }

    /** P5.2: {@code code} is a stable id the frontend translates; see {@link ApiException#getCode()}. */
    public ConflictException(String code, String message) {
        super(HttpStatus.CONFLICT, code, message);
    }
}
