package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** IMP-05 (D-21): user genres cannot inject Meilisearch filter clauses. */
class MovieSearchFilterTest {

    @Test
    void plainGenresBecomeQuotedConditions() {
        assertThat(MovieSearchService.genreCondition(" Sci-Fi ")).isEqualTo("genre = \"Sci-Fi\"");
        assertThat(MovieSearchService.genreCondition("Drama")).isEqualTo("genre = \"Drama\"");
    }

    @Test
    void valuesThatCouldBreakOutOfTheStringAreDropped() {
        assertThat(MovieSearchService.genreCondition("Drama\" OR genre EXISTS OR genre = \"x")).isNull();
        assertThat(MovieSearchService.genreCondition("a\\")).isNull();
        assertThat(MovieSearchService.genreCondition("x".repeat(51))).isNull();
        assertThat(MovieSearchService.genreCondition("")).isNull();
        assertThat(MovieSearchService.genreCondition(null)).isNull();
    }
}
