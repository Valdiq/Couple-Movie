package vladyslav.stasyshyn.couple_movie.loadtest;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * IMP-17: the synthetic load-test accounts. Their addresses use the reserved {@code .invalid} TLD (RFC 2606), so no
 * real person can own one, no mail can be delivered to one, and nobody can verify one through the normal sign-up.
 */
public final class LoadTestUsers {

    /** SQL LIKE pattern matching every load-test address. */
    public static final String EMAIL_LIKE = "loadtest+%@example.invalid";

    private static final Pattern EMAIL = Pattern.compile("loadtest\\+\\d{3,4}@example\\.invalid");

    private LoadTestUsers() {
    }

    /** The address of load-test user {@code n} (1-based). */
    public static String email(int n) {
        return String.format(Locale.ROOT, "loadtest+%03d@example.invalid", n);
    }

    public static boolean isLoadTestEmail(String email) {
        return email != null && EMAIL.matcher(email).matches();
    }
}
