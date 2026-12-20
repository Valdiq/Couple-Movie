package vladyslav.stasyshyn.couple_movie.series;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.series.TmdbSeriesClient.TmdbSeries;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** F-10: content types, the OMDb-style year range, poster URLs and working without a TMDB key. */
class SeriesUnitTest {

    @Test
    void contentTypesParseAndMatch() {
        assertThat(ContentType.parse(null, ContentType.MOVIE)).isEqualTo(ContentType.MOVIE);
        assertThat(ContentType.parse(" Series ", ContentType.ALL)).isEqualTo(ContentType.SERIES);
        assertThatThrownBy(() -> ContentType.parse("game", ContentType.ALL)).isInstanceOf(BadRequestException.class);
        assertThat(ContentType.MOVIE.matches(null)).isTrue();
        assertThat(ContentType.MOVIE.matches("series")).isFalse();
        assertThat(ContentType.SERIES.matches("SERIES")).isTrue();
        assertThat(ContentType.ALL.sqlCondition()).isNull();
    }

    @Test
    void yearsFollowOmdbStyle() {
        assertThat(SeriesService.years(series("2015-03-01", "2019-05-20", "Ended"))).isEqualTo("2015–2019");
        assertThat(SeriesService.years(series("2015-03-01", "2015-05-20", "Canceled"))).isEqualTo("2015");
        assertThat(SeriesService.years(series("2021-01-01", "2024-05-20", "Returning Series"))).isEqualTo("2021–");
        assertThat(SeriesService.years(series(null, null, "Planned"))).isNull();
    }

    @Test
    void posterUrlsOnlyFromPlainTmdbPaths() {
        assertThat(TmdbSeriesClient.posterUrl("/abc.jpg")).isEqualTo("https://image.tmdb.org/t/p/w500/abc.jpg");
        assertThat(TmdbSeriesClient.posterUrl("//evil.example/x.jpg")).isNull();
        assertThat(TmdbSeriesClient.posterUrl(null)).isNull();
    }

    @Test
    void withoutATmdbKeySeriesKeepTheirDataAndNothingIsCalled() {
        TmdbSeriesClient tmdb = mock(TmdbSeriesClient.class);
        when(tmdb.configured()).thenReturn(false);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        SeriesService service = new SeriesService(tmdb, jdbc, mock(MovieRepository.class), mock(OmdbService.class),
                Optional.empty());
        Movie series = Movie.builder().imdbId("tt1").title("S").type("series").build();
        assertThat(service.withSeriesData(series)).isSameAs(series);
        assertThat(service.available()).isFalse();
        verifyNoInteractions(jdbc);
    }

    @Test
    void embeddedTextMarksSeriesOnly() {
        Movie film = Movie.builder().imdbId("tt1").title("F").type("movie").build();
        Movie show = Movie.builder().imdbId("tt2").title("S").type("series").seasons(3).networks("HBO").build();
        assertThat(vladyslav.stasyshyn.couple_movie.service.AiVectorizationService.seriesText(film)).isEmpty();
        assertThat(vladyslav.stasyshyn.couple_movie.service.AiVectorizationService.seriesText(show))
                .isEqualTo("\nType: TV series, 3 seasons\nNetworks: HBO");
    }

    private static TmdbSeries series(String first, String last, String status) {
        return new TmdbSeries(1, "tt1", "S", "O", first, last, status, 1, 1, null, List.of(), List.of(), List.of(),
                List.of(), null, null, 7, 100);
    }
}
