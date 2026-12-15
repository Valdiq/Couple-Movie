package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** IMP-05 (D-21): only plausible genre names reach the (parameterised) search SQL; queries are bounded. */
class MovieSearchFilterTest {

    @Test
    void plainGenresAreTrimmedAndLowerCased() {
        assertThat(MovieSearchService.normaliseGenre(" Sci-Fi ")).isEqualTo("sci-fi");
        assertThat(MovieSearchService.normaliseGenre("Drama")).isEqualTo("drama");
    }

    @Test
    void implausibleGenresAreDropped() {
        assertThat(MovieSearchService.normaliseGenre("Drama' OR 1=1 --")).isNull();
        assertThat(MovieSearchService.normaliseGenre("a\\")).isNull();
        assertThat(MovieSearchService.normaliseGenre("x".repeat(51))).isNull();
        assertThat(MovieSearchService.normaliseGenre("")).isNull();
        assertThat(MovieSearchService.normaliseGenre(null)).isNull();
    }

    @Test
    void queriesAreTrimmedCollapsedAndCapped() {
        assertThat(MovieSearchService.normaliseQuery("  the   dark\tknight ")).isEqualTo("the dark knight");
        assertThat(MovieSearchService.normaliseQuery("   ")).isNull();
        assertThat(MovieSearchService.normaliseQuery(null)).isNull();
        assertThat(MovieSearchService.normaliseQuery("a".repeat(5000))).hasSize(200);
    }
}
