package vladyslav.stasyshyn.couple_movie.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import vladyslav.stasyshyn.couple_movie.taste.TasteMath;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedReport.BestMatch;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedReport.Card;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedReport.FilmRef;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** F-13: films nested anywhere in an answer get their translated title; everything else stays as it was. */
class FilmJsonLocalizerTest {

    private final MovieTranslationRepository repo = mock(MovieTranslationRepository.class);
    /** Adds nothing: these tests are about what is already stored. */
    private final OnDemandTranslator onDemand = mock(OnDemandTranslator.class, call ->
            "addMissing".equals(call.getMethod().getName()) ? call.getArgument(2) : Map.of());
    private final FilmJsonLocalizer localizer = new FilmJsonLocalizer(new MovieLocalizer(repo, onDemand),
            new ObjectMapper().registerModule(new JavaTimeModule()));

    @BeforeEach
    void translations() {
        when(repo.find(anyCollection(), eq("uk"))).thenReturn(Map.of("tt1",
                new MovieTranslation("tt1", "uk", "Початок", "Опис.", null, MovieTranslation.Source.TMDB)));
    }

    @Test
    void translatesFilmsInsideWrappedCardsAndTasteLists() {
        Card card = new Card("BEST_MATCH", false, new BestMatch(new FilmRef("tt1", "Inception", "p", "2010"), 2, 3, 1));
        JsonNode film = ((JsonNode) localizer.localize(List.of(card), "uk")).at("/0/data/film");
        assertThat(film.path("title").asText()).isEqualTo("Початок");
        assertThat(film.path("originalTitle").asText()).isEqualTo("Inception");
        assertThat(film.has("plot")).isFalse(); // not in this answer, so not added

        JsonNode bridges = (JsonNode) localizer.localize(List.of(new TasteMath.Bridge("tt1", "Inception", "p", "2010", 0),
                new TasteMath.Bridge("tt2", "Untranslated", "p", "2011", 1)), "uk");
        assertThat(bridges.at("/0/title").asText()).isEqualTo("Початок");
        assertThat(bridges.at("/1/title").asText()).isEqualTo("Untranslated");
        assertThat(bridges.at("/1/lovedBy").asInt()).isEqualTo(1);
    }

    @Test
    void translatesAPlotThatIsThereAndKeepsAnEarlierOriginalTitle() {
        Object body = Map.of("imdbId", "tt1", "title", "Початок", "originalTitle", "Inception", "plot", "A thief.");
        JsonNode film = (JsonNode) localizer.localize(body, "uk");
        assertThat(film.path("originalTitle").asText()).isEqualTo("Inception");
        assertThat(film.path("plot").asText()).isEqualTo("Опис.");
    }

    @Test
    void englishAndAnswersWithoutFilmsAreReturnedAsTheyAre() {
        FilmRef film = new FilmRef("tt1", "Inception", "p", "2010");
        assertThat(localizer.localize(film, "en")).isSameAs(film);
        Map<String, String> message = Map.of("message", "Left group");
        assertThat(localizer.localize(message, "uk")).isSameAs(message);
        assertThat(localizer.localize(null, "uk")).isNull();
        verifyNoInteractions(repo);
    }

    @Test
    void aDatabaseErrorLeavesTheEnglishAnswer() {
        when(repo.find(any(), any())).thenThrow(new QueryTimeoutException("slow"));
        FilmRef film = new FilmRef("tt1", "Inception", "p", "2010");
        assertThat(localizer.localize(film, "uk")).isSameAs(film);
    }
}
