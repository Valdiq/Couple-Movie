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
}
