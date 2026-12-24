package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.dto.RecommendationResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRepository;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Load test: recommendations find neighbours by the seed films' stored vectors and embed text only as a fallback. */
class AiRecommendationServiceTest {

    private final AiVectorizationService index = mock(AiVectorizationService.class);
    private final MovieRepository movies = mock(MovieRepository.class);
    private final WatchGroupMovieRepository groupMovies = mock(WatchGroupMovieRepository.class);
    private final SkipService skips = mock(SkipService.class);
    private final AiRecommendationService service = new AiRecommendationService(index, movies,
            mock(UserFavoriteRepository.class), mock(CoupleMovieRepository.class), groupMovies, skips);

    private static final List<String> SEEDS = List.of("tt01", "tt02", "tt03", "tt04");
    /** 40 comedies, tt10..tt49. */
    private static final List<Movie> CANDIDATES = IntStream.range(10, 50)
            .mapToObj(i -> Movie.builder().imdbId("tt" + i).title("Film " + i).genre("Comedy").imdbRating(7.0).build())
            .toList();

    private void catalogue() {
        when(groupMovies.findByGroupId(1L)).thenReturn(SEEDS.stream()
                .map(id -> WatchGroupMovie.builder().groupId(1L).imdbId(id).build()).toList());
        when(skips.rerank(any(), anyList())).thenAnswer(inv -> inv.getArgument(1));
        when(movies.findByImdbIdIn(anyList())).thenAnswer(inv -> {
            Collection<String> ids = inv.getArgument(0);
            List<Movie> out = new ArrayList<>();
            SEEDS.stream().filter(ids::contains)
                    .forEach(id -> out.add(Movie.builder().imdbId(id).title("Seed " + id).genre("Comedy").build()));
            CANDIDATES.stream().filter(m -> ids.contains(m.getImdbId())).forEach(out::add);
            return out;
        });
    }

    private static List<String> neighbours(String seed) {
        List<String> ids = new ArrayList<>(List.of(seed));
        CANDIDATES.forEach(m -> ids.add(m.getImdbId()));
        return ids;
    }

    @Test
    void usesTheSeedFilmsStoredVectorsAndEmbedsNoText() {
        catalogue();
        SEEDS.forEach(id -> when(index.similarToFilm(id, AiRecommendationService.NEIGHBOURS)).thenReturn(neighbours(id)));

        RecommendationResponse response = service.getGroupRecommendations(1L);

        assertThat(response.getGroups()).hasSize(4);
        response.getGroups().forEach(g -> assertThat(g.getMovies()).hasSize(6)
                .allSatisfy(m -> assertThat(SEEDS).doesNotContain(m.getImdbId())));
        assertThat(response.getGroups().stream().flatMap(g -> g.getMovies().stream()).map(Movie::getImdbId))
                .as("no film twice").doesNotHaveDuplicates();
        verify(index, never()).similarImdbIds(anyString(), anyInt());
    }

    @Test
    void aSeedWithoutAStoredVectorFallsBackToTheTextQuery() {
        catalogue();
        when(index.similarToFilm(anyString(), anyInt())).thenReturn(List.of());
        when(index.similarImdbIds(anyString(), anyInt())).thenReturn(neighbours("tt01"));

        RecommendationResponse response = service.getGroupRecommendations(1L);

        assertThat(response.getGroups()).isNotEmpty();
        verify(index, org.mockito.Mockito.atLeastOnce()).similarImdbIds(anyString(), anyInt());
    }
}
