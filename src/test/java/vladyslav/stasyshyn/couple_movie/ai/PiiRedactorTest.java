package vladyslav.stasyshyn.couple_movie.ai;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** IMP-16: personal data becomes placeholders before the model and comes back after. */
class PiiRedactorTest {

    @Test
    void namesEmailsAndLongNumbersBecomeStablePlaceholders() {
        PiiRedactor r = new PiiRedactor(Arrays.asList("Olena", "Olena Maria", "vlad_k", null, " ", "X"));
        String out = r.redact("Olena Maria and olena, mail o.m@mail.example.com or call +48 (601) 234-567, user vlad_k.");
        assertThat(out).isEqualTo("[PERSON_1] and [PERSON_3], mail [EMAIL_1] or call [NUMBER_1], user [PERSON_2].");
        assertThat(r.redact("again Olena")).isEqualTo("again [PERSON_3]");
        assertThat(r.restore("Hi [PERSON_1], [EMAIL_1] and [NUMBER_1]; [PERSON_9] too."))
                .isEqualTo("Hi Olena Maria, o.m@mail.example.com and +48 (601) 234-567; someone too.");
    }

    @Test
    void yearsRatingsAndWordsInsideOtherWordsStay() {
        PiiRedactor r = new PiiRedactor(List.of("Ann", "Max"));
        String text = "Films from 1990-2000 rated 8.5, Anna Karenina, Mad Max: Fury Road (2015), tt0133093";
        assertThat(r.redact(text)).isEqualTo("Films from 1990-2000 rated 8.5, Anna Karenina, Mad [PERSON_1]: Fury Road (2015), tt0133093");
        assertThat(r.restore(r.redact(text))).isEqualTo(text);
    }

    @Test
    void emptyInputIsUnchanged() {
        PiiRedactor r = new PiiRedactor(List.of());
        assertThat(r.redact("")).isEmpty();
        assertThat(r.redact(null)).isNull();
        assertThat(r.restore(null)).isNull();
    }
}
