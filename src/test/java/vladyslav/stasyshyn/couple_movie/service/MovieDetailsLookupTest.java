package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.dto.omdb.OmdbMovieDetails;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieSearchRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** R-11: a wrong or unknown film id gets a clean 400 or 404, never a film object full of nulls. */
class MovieDetailsLookupTest {

    private final MovieRepository movies = mock(MovieRepository.class);
    private final OmdbService omdb = mock(OmdbService.class);
    private final MovieSearchService service =
            new MovieSearchService(movies, mock(MovieSearchRepository.class), Optional.empty());

    @Test
    void aListRowIdIsRejectedWithoutCallingOmdb() {
        assertThatThrownBy(() -> service.getMovieDetails("102", omdb)).isInstanceOf(BadRequestException.class);
        verify(omdb, never()).getMovieDetails(anyString());
    }

    @Test
    void anUnknownImdbIdIsNotFound() {
        given(movies.findById("tt9999999")).willReturn(Optional.empty());
        // OMDb answers {"Response":"False","Error":"Incorrect IMDb ID."}: every field null.
        given(omdb.getMovieDetails("tt9999999")).willReturn(new OmdbMovieDetails(null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null));
        assertThatThrownBy(() -> service.getMovieDetails("tt9999999", omdb))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void noOmdbAnswerIsNotFound() {
        given(movies.findById("tt9999998")).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.getMovieDetails("tt9999998", omdb))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
