package vladyslav.stasyshyn.couple_movie.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** IMP-05: D-09 / T-11 (ratings), T-14 (enums), D-07 (text caps). */
class InputBoundsTest {

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "-Infinity", "1e9", "-5", "-0.5", "5.5", "11", "abc", ""})
    void ratingRejectsNonFiniteAndOutOfRangeStrings(String raw) {
        assertThatThrownBy(() -> InputBounds.rating(raw)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void ratingRejectsNonFiniteNumbersNullAndOtherTypes() {
        for (Object raw : new Object[]{Double.NaN, Double.POSITIVE_INFINITY, 1e9, -3, null, true, java.util.List.of(1)}) {
            assertThatThrownBy(() -> InputBounds.rating(raw)).as(String.valueOf(raw)).isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void ratingAcceptsTheUiScale() {
        assertThat(InputBounds.rating(0)).isEqualTo(0.0);
        assertThat(InputBounds.rating(0.5)).isEqualTo(0.5);
        assertThat(InputBounds.rating(5)).isEqualTo(5.0);
        assertThat(InputBounds.rating("4.5")).isEqualTo(4.5);
    }

    @Test
    void watchStatusAcceptsOnlyKnownNames() {
        assertThat(InputBounds.watchStatus("WATCHED")).isEqualTo(WatchStatus.WATCHED);
        for (Object raw : new Object[]{"BOGUS", "watched", "", null, 1}) {
            assertThatThrownBy(() -> InputBounds.watchStatus(raw)).as(String.valueOf(raw))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("PLAN_TO_WATCH, WATCHLIST, WATCHED");
        }
    }

    @Test
    void boolAcceptsOnlyBooleans() {
        assertThat(InputBounds.bool(true, "x")).isTrue();
        assertThat(InputBounds.bool("false", "x")).isFalse();
        assertThatThrownBy(() -> InputBounds.bool("yes", "x")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> InputBounds.bool(null, "x")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void textCaps() {
        assertThat(InputBounds.requiredText("tt0111161", "imdb_id", 20)).isEqualTo("tt0111161");
        assertThatThrownBy(() -> InputBounds.requiredText(" ", "imdb_id", 20)).hasMessage("imdb_id is required");
        assertThatThrownBy(() -> InputBounds.requiredText(5, "imdb_id", 20)).hasMessage("imdb_id is required");
        assertThatThrownBy(() -> InputBounds.requiredText("x".repeat(21), "imdb_id", 20))
                .hasMessage("imdb_id must be at most 20 characters");
        assertThat(InputBounds.maxLength(null, "x", 1)).isNull();
    }
}
