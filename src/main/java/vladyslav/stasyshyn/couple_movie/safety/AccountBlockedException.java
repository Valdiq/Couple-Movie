package vladyslav.stasyshyn.couple_movie.safety;

import org.springframework.http.HttpStatus;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ApiException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

/** Sign-in of a paused or banned account. Thrown only after the password or Google proved who is asking. */
public class AccountBlockedException extends ApiException {
    public static final String PAUSED = "ACCOUNT_PAUSED";
    public static final String BANNED = "ACCOUNT_BANNED";

    private final LocalDateTime until;

    public AccountBlockedException(User user) {
        super(HttpStatus.FORBIDDEN, code(user), user.getBlockType() == BlockType.BANNED
                ? "Your account is closed. If this is a mistake, write to us."
                : "Your account is paused. If this is a mistake, write to us.");
        this.until = user.getBlockedUntil();
    }

    public static String code(User user) {
        return user.getBlockType() == BlockType.BANNED ? BANNED : PAUSED;
    }

    /** {@code until}: when the pause ends (UTC), left out when it has no end. */
    @Override
    public Map<String, Object> getProperties() {
        return until == null ? Map.of() : Map.of("until", until.toInstant(ZoneOffset.UTC).toString());
    }
}
