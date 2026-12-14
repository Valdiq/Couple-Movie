package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class FavoritesServiceTest {

    @Mock
    private UserFavoriteRepository userFavoriteRepository;

    @Mock
    private MovieRepository movieRepository;

    @InjectMocks
    private FavoritesService favoritesService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void addFavorite_throwsException_whenUserIsFreeAndLimitReached() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.FREE);

        when(userFavoriteRepository.countByUser(any(User.class))).thenReturn(15L);

        assertThrows(SubscriptionLimitExceededException.class, () -> favoritesService.addFavorite(user, Map.of("imdb_id", "tt1234567")));
    }

    // IMP-05 (T-15): a duplicate favourite is a 409 conflict.
    @Test
    void addFavorite_duplicateIsConflict() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.PRO);
        when(userFavoriteRepository.existsByUserAndImdbId(user, "tt1234567")).thenReturn(true);

        assertThrows(vladyslav.stasyshyn.couple_movie.exception.ConflictException.class,
                () -> favoritesService.addFavorite(user, Map.of("imdb_id", "tt1234567")));
    }

    // IMP-05 (T-14, D-09): unknown status and out-of-range ratings are rejected, nothing is saved.
    @Test
    void updateFavorite_rejectsUnknownStatusAndBadRating() {
        User user = new User();
        user.setId(1L);
        when(userFavoriteRepository.findByUserAndImdbId(user, "tt1"))
                .thenReturn(java.util.Optional.of(new vladyslav.stasyshyn.couple_movie.entity.UserFavorite()));

        assertThrows(vladyslav.stasyshyn.couple_movie.exception.BadRequestException.class, () -> favoritesService
                .updateFavorite(user, "tt1", new vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteRequest("BOGUS", null)));
        assertThrows(vladyslav.stasyshyn.couple_movie.exception.BadRequestException.class, () -> favoritesService
                .updateFavorite(user, "tt1", new vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteRequest(null, Double.NaN)));
        assertThrows(vladyslav.stasyshyn.couple_movie.exception.BadRequestException.class, () -> favoritesService
                .updateFavorite(user, "tt1", new vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteRequest(null, 1e9)));
        org.mockito.Mockito.verify(userFavoriteRepository, org.mockito.Mockito.never()).save(any());
    }
}
