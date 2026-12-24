package vladyslav.stasyshyn.couple_movie.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

    @Mock
    private vladyslav.stasyshyn.couple_movie.repository.UserRepository userRepository;

    @Mock
    private vladyslav.stasyshyn.couple_movie.repository.UserFavoriteBulkRepository bulkFavorites;

    private FavoritesService favoritesService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        var limits = new vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties(
                new vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties.Free(15, 15, 3, 3, 3, 2, 30, 7),
                new vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties.Solo(300),
                new vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties.Duo(600),
                new vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties.Group(1000, 6, 10), 7);
        var entitlements = new vladyslav.stasyshyn.couple_movie.limits.EntitlementService(limits,
                org.mockito.Mockito.mock(vladyslav.stasyshyn.couple_movie.limits.PlanUsageService.class), userRepository,
                org.mockito.Mockito.mock(vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository.class),
                org.mockito.Mockito.mock(vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository.class));
        favoritesService = new FavoritesService(userFavoriteRepository, movieRepository, userRepository, entitlements,
                bulkFavorites);
    }

    @Test
    void addFavorite_throwsException_whenUserIsFreeAndLimitReached() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.FREE);
        when(userRepository.findByIdForUpdate(1L)).thenReturn(java.util.Optional.of(user));

        when(userFavoriteRepository.countByUser(any(User.class))).thenReturn(15L);

        assertThrows(SubscriptionLimitExceededException.class, () -> favoritesService.addFavorite(user, Map.of("imdb_id", "tt1234567")));
    }

    // IMP-05 (T-15): a duplicate favourite is a 409 conflict.
    @Test
    void addFavorite_duplicateIsConflict() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.SOLO);
        when(userRepository.findByIdForUpdate(1L)).thenReturn(java.util.Optional.of(user));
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

    // F-04: the free limit applies to imports; rated films first, existing films upgraded but never downgraded.
    @Test
    void importFilms_keepsTheBestRatedWithinTheFreeLimitAndUpgradesExisting() {
        User user = new User();
        user.setId(1L);
        user.setSubscriptionPlan(SubscriptionPlan.FREE);
        when(userRepository.findByIdForUpdate(1L)).thenReturn(java.util.Optional.of(user));
        var existing = new java.util.ArrayList<vladyslav.stasyshyn.couple_movie.entity.UserFavorite>();
        for (int i = 0; i < 13; i++) {
            existing.add(vladyslav.stasyshyn.couple_movie.entity.UserFavorite.builder().imdbId("tt0" + i).build());
        }
        var planned = existing.get(0);
        var rated = existing.get(1);
        rated.setWatchStatus(vladyslav.stasyshyn.couple_movie.model.WatchStatus.WATCHED);
        rated.setUserRating(2.0);
        when(userFavoriteRepository.findByUser(user)).thenReturn(existing);
        when(movieRepository.findByImdbIdIn(any())).thenAnswer(inv -> ((java.util.List<String>) inv.getArgument(0))
                .stream().map(id -> vladyslav.stasyshyn.couple_movie.entity.Movie.builder().imdbId(id).title("T " + id)
                        .year("2000").build()).toList());
        when(bulkFavorites.insertIgnoringDuplicates(org.mockito.ArgumentMatchers.eq(1L), any()))
                .thenAnswer(inv -> ((java.util.List<?>) inv.getArgument(1)).size());

        var outcome = favoritesService.importFilms(user, java.util.List.of(
                new FavoritesService.ImportedFilm("ttWatchlist", false, null, null),
                new FavoritesService.ImportedFilm("ttWatched", true, null, null),
                new FavoritesService.ImportedFilm("ttRated3", true, 3.0, null),
                new FavoritesService.ImportedFilm("ttRated5", true, 5.0, null),
                new FavoritesService.ImportedFilm("tt00", true, 4.0, java.time.LocalDate.of(2024, 5, 6)),
                new FavoritesService.ImportedFilm("tt01", true, 4.5, null)));

        org.assertj.core.api.Assertions.assertThat(outcome.added()).isEqualTo(2);
        org.assertj.core.api.Assertions.assertThat(outcome.updated()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(outcome.unchanged()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(outcome.skippedByLimit()).isEqualTo(2);
        org.assertj.core.api.Assertions.assertThat(outcome.favoritesLimit()).isEqualTo(15);
        org.assertj.core.api.Assertions.assertThat(outcome.skippedImdbIds()).containsExactly("ttWatched", "ttWatchlist");
        org.assertj.core.api.Assertions.assertThat(planned.getWatchStatus())
                .isEqualTo(vladyslav.stasyshyn.couple_movie.model.WatchStatus.WATCHED);
        org.assertj.core.api.Assertions.assertThat(planned.getUserRating()).isEqualTo(4.0);
        org.assertj.core.api.Assertions.assertThat(rated.getUserRating()).isEqualTo(2.0);

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<java.util.List<vladyslav.stasyshyn.couple_movie.entity.UserFavorite>> rows =
                org.mockito.ArgumentCaptor.forClass(java.util.List.class);
        org.mockito.Mockito.verify(bulkFavorites).insertIgnoringDuplicates(org.mockito.ArgumentMatchers.eq(1L), rows.capture());
        org.assertj.core.api.Assertions.assertThat(rows.getValue())
                .extracting(vladyslav.stasyshyn.couple_movie.entity.UserFavorite::getImdbId)
                .containsExactly("ttRated5", "ttRated3");
        // Dated as the export says, or not at all; a film watched before keeps its day.
        var days = new java.util.HashMap<String, java.time.LocalDate>();
        days.put("ttRated5", null);
        days.put("ttRated3", null);
        days.put("tt00", java.time.LocalDate.of(2024, 5, 6));
        org.mockito.Mockito.verify(bulkFavorites).setWatchedOn(1L, days);
    }
}
