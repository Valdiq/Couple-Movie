package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

public class BadRequestException extends ApiException {
    public BadRequestException(String message) {
        super(HttpStatus.BAD_REQUEST, message);
    }

    /** P5.2: {@code code} is a stable id the frontend translates; see {@link ApiException#getCode()}. */
    public BadRequestException(String code, String message) {
        super(HttpStatus.BAD_REQUEST, code, message);
    }
}
