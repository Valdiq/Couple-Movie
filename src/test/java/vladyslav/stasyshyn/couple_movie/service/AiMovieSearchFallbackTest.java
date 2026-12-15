package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.dto.SearchPageResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Phase 3 item 5: while the catalogue is being re-embedded, AI search adds text-search matches. */
class AiMovieSearchFallbackTest {

    private final AiVectorizationService index = mock(AiVectorizationService.class);
    private final MovieSearchService text = mock(MovieSearchService.class);
    private final MovieRepository movies = mock(MovieRepository.class);
    private final AiMovieSearchService search =
            new AiMovieSearchService(index, text, movies, mock(EntitlementService.class));

    private static final Movie EMBEDDED = Movie.builder().imdbId("tt1").title("New vector").imdbVotes("500").build();
    private static final Movie NOT_YET = Movie.builder().imdbId("tt2").title("Old vector").imdbVotes("100").build();

    private static User paidUser() {
        User u = new User();
        u.setSubscriptionPlan(SubscriptionPlan.SOLO);
        return u;
    }

    @Test
    void addsTextMatchesWhileTheReembedIsIncomplete() {
        when(index.similarImdbIds(eq("amour à Paris"), anyInt())).thenReturn(List.of("tt1"));
        when(index.isReembedComplete()).thenReturn(false);
        when(text.searchMovies(eq("amour à Paris"), eq(0), anyInt()))
                .thenReturn(new SearchPageResponse(List.of(NOT_YET, EMBEDDED), 2, 0, 200));
        when(movies.findByImdbIdIn(anyList())).thenReturn(List.of(EMBEDDED, NOT_YET));

        SearchPageResponse page = search.search("amour à Paris", 0, 10, paidUser());

        assertThat(page.movies()).extracting(Movie::getImdbId).containsExactly("tt1", "tt2");
        verify(movies).findByImdbIdIn(List.of("tt1", "tt2"));
    }

    @Test
    void usesOnlyVectorsOnceTheCatalogueIsComplete() {
        when(index.similarImdbIds(eq("q"), anyInt())).thenReturn(List.of("tt1"));
        when(index.isReembedComplete()).thenReturn(true);
        when(movies.findByImdbIdIn(anyList())).thenReturn(List.of(EMBEDDED));

        assertThat(search.search("q", 0, 10, paidUser()).movies()).extracting(Movie::getImdbId).containsExactly("tt1");
        verify(text, never()).searchMovies(eq("q"), anyInt(), anyInt());
    }
}
