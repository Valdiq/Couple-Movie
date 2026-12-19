package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Search-all merge order: exact title, then title prefix, then the rest (never by rating). */
class OmdbTitleTierTest {

    @Test
    void tiersExactPrefixAndOther() {
        String q = OmdbService.normaliseTitle("  Inception ");
        assertThat(OmdbService.titleTier(q, "Inception")).isZero();
        assertThat(OmdbService.titleTier(q, "Inception: The Cobol Job")).isEqualTo(1);
        assertThat(OmdbService.titleTier(q, "The Shawshank Redemption")).isEqualTo(2);
        assertThat(OmdbService.titleTier(q, null)).isEqualTo(2);
        assertThat(OmdbService.titleTier("", "Inception")).isEqualTo(2);
    }

    @Test
    void normalisesAccentsCaseAndSpaces() {
        assertThat(OmdbService.normaliseTitle("Dzień   Świra")).isEqualTo("dzien swira");
        assertThat(OmdbService.normaliseTitle("Żółta Łódź")).isEqualTo("zolta lodz");
        assertThat(OmdbService.normaliseTitle("Amélie")).isEqualTo("amelie");
        assertThat(OmdbService.normaliseTitle(null)).isEmpty();
    }
}
