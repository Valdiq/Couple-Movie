package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;

/** Password sign-in of an account whose email is not confirmed yet (IMP-04, D-05). Code: EMAIL_NOT_VERIFIED. */
public class EmailNotVerifiedException extends ApiException {
    public static final String CODE = "EMAIL_NOT_VERIFIED";

    public EmailNotVerifiedException() {
        super(HttpStatus.FORBIDDEN, CODE,
                "Please confirm your email first. Use the link we sent you, or ask for a new one.");
    }
}
