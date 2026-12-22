package vladyslav.stasyshyn.couple_movie.night;

import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** R-27: the movie-night email texts. */
class NightEmailTextTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 24, 20, 0);

    @Test
    void aPlannedNightNamesWhoWhenTheFilmAndLinksToIt() {
        NightEmailText.Mail mail = NightEmailText.of("en").compose(PushCategory.MOVIE_NIGHT_PLANNED, "en", "Ola", null,
                AT, "Europe/Warsaw", "Heat", "https://app.example/Couple?night=5");
        assertThat(mail.subject()).isEqualTo("CoupleMovie - Movie night planned");
        assertThat(mail.body()).startsWith("Ola planned a movie night with you.")
                .contains("Thursday, December 24, 2026", "(Europe/Warsaw)", "Film: Heat",
                        "https://app.example/Couple?night=5", "Profile > Notifications")
                .doesNotContain("Group:");
    }

    @Test
    void everyLanguageHasItsOwnTextsAndDateAndUnknownOnesFallBackToEnglish() {
        NightEmailText.Mail pl = NightEmailText.of("pl").compose(PushCategory.MOVIE_NIGHT_CHANGED, "pl", "Ola", "Piątek",
                AT, "Europe/Warsaw", null, "x");
        assertThat(pl.subject()).isEqualTo("CoupleMovie - Zmieniono wieczór filmowy");
        assertThat(pl.body()).contains("czwartek", "grudnia", "Grupa: Piątek", "wybierzecie go tego wieczoru");
        for (String lang : new String[]{"es", "fr", "uk"}) {
            assertThat(NightEmailText.of(lang)).isNotEqualTo(NightEmailText.ENGLISH);
        }
        assertThat(NightEmailText.of("de")).isEqualTo(NightEmailText.ENGLISH);
        assertThat(NightEmailText.of(null)).isEqualTo(NightEmailText.ENGLISH);
    }

    @Test
    void aCancelledNightHasNoLinkAndUserValuesCannotAddLines() {
        NightEmailText.Mail mail = NightEmailText.of("en").compose(PushCategory.MOVIE_NIGHT_CANCELLED, "en",
                "Ola\r\nBcc: x@evil.test", null, AT, "UTC", "A\nB", "https://app.example/Couple?night=5");
        assertThat(mail.subject()).isEqualTo("CoupleMovie - Movie night cancelled");
        assertThat(mail.body()).startsWith("Ola  Bcc: x@evil.test cancelled").contains("Film: A B")
                .doesNotContain("https://app.example");
    }
}
