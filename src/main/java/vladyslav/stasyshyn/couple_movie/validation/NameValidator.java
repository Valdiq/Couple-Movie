package vladyslav.stasyshyn.couple_movie.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class NameValidator implements ConstraintValidator<ValidName, String> {

    // Letters of any alphabet (Олена, José, Łukasz), and what joins two names: a space, a hyphen, an apostrophe.
    // Nothing that could form a link, because names appear in emails.
    private static final String NAME_PATTERN = "^\\p{L}[\\p{L}\\p{M}'’ -]*$";

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.trim().isEmpty()) {
            return false;
        }
        return value.trim().matches(NAME_PATTERN);
    }
}
