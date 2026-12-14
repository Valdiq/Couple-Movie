package vladyslav.stasyshyn.couple_movie.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/**
 * Accepts an absolute https URL (at most {@value #MAX_URL_LENGTH} characters) or an inline base64
 * PNG/JPEG/WebP image (at most {@value #MAX_DATA_URL_LENGTH} characters). Everything else is rejected:
 * javascript:, http:, other data: types (SVG, HTML) and oversized values. Null and empty are allowed
 * (null = no change, empty = remove the avatar).
 * shortcut: inline images stay until avatars move to object storage (IMP-11); then allow https only.
 */
public class AvatarUrlValidator implements ConstraintValidator<ValidAvatarUrl, String> {

    public static final int MAX_URL_LENGTH = 2048;
    public static final int MAX_DATA_URL_LENGTH = 150_000;

    private static final Pattern DATA_IMAGE =
            Pattern.compile("^data:image/(png|jpeg|webp);base64,[A-Za-z0-9+/]+={0,2}$");

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isEmpty()) {
            return true;
        }
        if (value.startsWith("data:")) {
            return value.length() <= MAX_DATA_URL_LENGTH && DATA_IMAGE.matcher(value).matches();
        }
        if (value.length() > MAX_URL_LENGTH) {
            return false;
        }
        try {
            URI uri = new URI(value);
            return "https".equals(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
