package vladyslav.stasyshyn.couple_movie.translation;

import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import vladyslav.stasyshyn.couple_movie.translation.TmdbTranslationClient.TmdbTranslation;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** F-13: language tags, and which TMDB translation a language gets. */
class ContentLanguageTest {

    @Test
    void mapsLocalesToTheInterfaceLanguagesAndFallsBackToEnglish() {
        assertThat(ContentLanguage.of(Locale.forLanguageTag("pl-PL"))).isEqualTo("pl");
        assertThat(ContentLanguage.of(Locale.forLanguageTag("pt"))).isEqualTo("pt-BR");
        assertThat(ContentLanguage.of(Locale.forLanguageTag("pt-PT"))).isEqualTo("pt-BR");
        assertThat(ContentLanguage.of(Locale.forLanguageTag("ja"))).isEqualTo("en");
        assertThat(ContentLanguage.of(null)).isEqualTo("en");
        assertThat(ContentLanguage.parse("PT-br")).contains("pt-BR");
        assertThat(ContentLanguage.parse("en")).isEmpty();
        assertThat(ContentLanguage.parse("pl'; drop table movies")).isEmpty();
    }

    @Test
    void currentIsEnglishOutsideARequest() {
        LocaleContextHolder.resetLocaleContext();
        assertThat(ContentLanguage.current()).isEqualTo("en");
        LocaleContextHolder.setLocale(Locale.forLanguageTag("uk-UA"));
        try {
            assertThat(ContentLanguage.current()).isEqualTo("uk");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    void picksThePreferredRegionAndFillsBlankFieldsFromOtherRegions() {
        List<TmdbTranslation> all = List.of(
                new TmdbTranslation("es", "MX", "Sueños de fuga", "Plot MX", "Tag MX"),
                new TmdbTranslation("es", "ES", "Cadena perpetua", null, null),
                new TmdbTranslation("pt", "PT", "Os Condenados de Shawshank", "Plot PT", null),
                new TmdbTranslation("pt", "BR", "Um Sonho de Liberdade", "Plot BR", null),
                new TmdbTranslation("en", "US", "The Shawshank Redemption", "EN", null));

        MovieTranslation es = TranslationBackfillService.pick("tt1", "es", all).orElseThrow();
        assertThat(es.title()).isEqualTo("Cadena perpetua");
        assertThat(es.overview()).isEqualTo("Plot MX");
        assertThat(es.tagline()).isEqualTo("Tag MX");
        assertThat(TranslationBackfillService.pick("tt1", "pt-BR", all).orElseThrow().title())
                .isEqualTo("Um Sonho de Liberdade");
        assertThat(TranslationBackfillService.pick("tt1", "pl", all)).isEmpty();
    }

    @Test
    void retryAfterIsHonouredAndCapped() {
        assertThat(TmdbTranslationClient.retryAfterMillis("3", 0)).isEqualTo(3000);
        assertThat(TmdbTranslationClient.retryAfterMillis("9999", 0)).isEqualTo(60_000);
        assertThat(TmdbTranslationClient.retryAfterMillis(null, 2)).isEqualTo(4000);
    }

    @Test
    void localisedCopiesKeepTheEnglishTitleOnlyWhenItDiffers() {
        assertThat(MovieLocalizer.titles("Inception", new MovieTranslation("tt", "pl", "Incepcja", null, null,
                MovieTranslation.Source.TMDB))).isEqualTo(new MovieLocalizer.Titles("Incepcja", "Inception"));
        assertThat(MovieLocalizer.titles("Inception", new MovieTranslation("tt", "de", "inception", null, null,
                MovieTranslation.Source.TMDB))).isEqualTo(new MovieLocalizer.Titles("inception", null));
        assertThat(MovieLocalizer.titles("Inception", null)).isEqualTo(new MovieLocalizer.Titles("Inception", null));
    }
}
