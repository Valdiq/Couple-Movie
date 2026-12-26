package vladyslav.stasyshyn.couple_movie.validation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class NameValidatorTest {

    private final NameValidator validator = new NameValidator();

    @ParameterizedTest
    @ValueSource(strings = {"Vlad", "Олена", "Łucja", "José", "Françoise", "Anna Maria", "O'Neil", "O’Neil", "Nowak-Kowalska"})
    void acceptsRealNames(String name) {
        assertThat(validator.isValid(name, null)).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "R2D2", "evil.com", "http://x", "<b>", "-", "a@b"})
    void refusesEverythingElse(String name) {
        assertThat(validator.isValid(name, null)).isFalse();
    }
}
