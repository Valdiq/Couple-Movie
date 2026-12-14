package vladyslav.stasyshyn.couple_movie.util;

import java.util.Locale;

/** Emails are stored and looked up trimmed and lower-case, so "Ann@X.com" and "ann@x.com" are one account (IMP-03, D-22). */
public final class EmailNormalizer {
    private EmailNormalizer() {
    }

    public static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
