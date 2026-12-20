package vladyslav.stasyshyn.couple_movie.ai;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** IMP-16: streamed answers are cleaned however the model's text is split into chunks. */
class AnswerFilterTest {

    private static final Map<String, ChatEvent.FilmCard> CATALOGUE = Map.of(
            "tt0133093", new ChatEvent.FilmCard("tt0133093", "The Matrix", "1999", null, "Sci-Fi", 8.7),
            "tt0111161", new ChatEvent.FilmCard("tt0111161", "Skazani na Shawshank", "1994", null, "Drama", 9.3,
                    "The Shawshank Redemption"));

    private final List<ChatEvent> events = new ArrayList<>();

    private AnswerFilter filter(PiiRedactor redactor) {
        return new AnswerFilter(redactor, id -> Optional.ofNullable(CATALOGUE.get(id)), events::add);
    }

    private String run(String text, int chunk, PiiRedactor redactor) {
        AnswerFilter f = filter(redactor);
        for (int i = 0; i < text.length(); i += chunk) {
            f.accept(text.substring(i, Math.min(text.length(), i + chunk)));
        }
        f.finish();
        String streamed = events.stream().filter(e -> e instanceof ChatEvent.Token)
                .map(e -> ((ChatEvent.Token) e).text()).collect(Collectors.joining());
        assertThat(streamed).isEqualTo(f.text());
        return f.text();
    }

    @Test
    void verifiedFilmKeepsItsLinkAndGetsOneCardAtAnyChunkSize() {
        for (int chunk = 1; chunk <= 7; chunk++) {
            events.clear();
            String out = run("See [Matrix](movie://tt0133093) and [The Matrix](movie://tt0133093)!", chunk, new PiiRedactor(List.of()));
            assertThat(out).isEqualTo("See [Matrix](movie://tt0133093) and [The Matrix](movie://tt0133093)!");
            assertThat(events.stream().filter(e -> e instanceof ChatEvent.Card)).hasSize(1);
        }
    }

    @Test
    void unknownIdsWrongTitlesAndOutsideLinksLoseTheirTarget() {
        AnswerFilter f = filter(new PiiRedactor(List.of()));
        f.accept("[Fake](movie://tt9) [Titanic](movie://tt0133093) [click](https://evil.example/x) ![p](http://e/x.png)");
        f.finish();
        assertThat(f.text()).isEqualTo("Fake Titanic click !p");
        assertThat(f.cards()).isEmpty();
        assertThat(f.droppedFilmIds()).containsExactly("tt9", "tt0133093");
    }

    @Test
    void localisedAndOriginalTitlesBothVerifyTheSameFilm() {
        AnswerFilter f = filter(new PiiRedactor(List.of()));
        f.accept("[Skazani na Shawshank](movie://tt0111161) or [The Shawshank Redemption](movie://tt0111161)"
                + " but not [Zielona mila](movie://tt0111161)");
        f.finish();
        assertThat(f.text()).isEqualTo("[Skazani na Shawshank](movie://tt0111161) or "
                + "[The Shawshank Redemption](movie://tt0111161) but not Zielona mila");
        assertThat(f.cards()).hasSize(1);
    }

    @Test
    void placeholdersAreRestoredEvenWhenSplit() {
        PiiRedactor r = new PiiRedactor(List.of("Olena"));
        r.redact("Olena");
        assertThat(run("For you and [PERSON_1] [PERSON_2].", 2, r)).isEqualTo("For you and Olena someone.");
    }

    @Test
    void plainBracketsAndUnfinishedLinksAreKept() {
        assertThat(run("Rated [R] for [violence\nnew line [unfinished](movie://tt01", 4, new PiiRedactor(List.of())))
                .isEqualTo("Rated [R] for [violence\nnew line [unfinished](movie://tt01");
        assertThat(AnswerFilter.sameTitle("", "x")).isFalse();
    }
}
