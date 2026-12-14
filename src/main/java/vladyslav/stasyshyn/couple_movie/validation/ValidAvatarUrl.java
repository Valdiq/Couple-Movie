package vladyslav.stasyshyn.couple_movie.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/** IMP-03 (D-22, T-10): see {@link AvatarUrlValidator}. */
@Target({FIELD})
@Retention(RUNTIME)
@Constraint(validatedBy = AvatarUrlValidator.class)
@Documented
public @interface ValidAvatarUrl {

    String message() default "Avatar must be an https image link or a small PNG, JPEG or WebP image";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
