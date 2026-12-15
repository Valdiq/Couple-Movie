package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.dto.AddFavoriteResponse;
import vladyslav.stasyshyn.couple_movie.dto.FavoriteResponse;
import vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteRequest;
import vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.UserFavorite;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FavoritesService {

    private final UserFavoriteRepository userFavoriteRepository;
    private final MovieRepository movieRepository;
    private final UserRepository userRepository;
    private final PlanLimitsProperties limits;

    @Transactional(readOnly = true)
    public List<FavoriteResponse> getFavorites(User user) {
        return userFavoriteRepository.findByUserWithDetails(user.getId())
                .stream().map(FavoriteResponse::fromProjection).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<String> getFavoriteIds(User user) {
        return userFavoriteRepository.findImdbIdsByUser(user);
    }

    @Transactional
    @CacheEvict(value = "recommendations", key = "#user.id")
    public AddFavoriteResponse addFavorite(User user, Map<String, String> request) {
        String imdbId = InputBounds.requiredText(request.get("imdb_id"), "imdb_id", InputBounds.MAX_IMDB_ID);

        // IMP-08 (T-03, D-17): lock the user's row so the count and the insert happen one request at a time;
        // parallel adds can no longer pass the free limit. The plan is read from the locked, current row.
        User locked = userRepository.findByIdForUpdate(user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        // IMP-05 (T-15): a duplicate is a conflict, not a 200 with empty fields.
        if (userFavoriteRepository.existsByUserAndImdbId(locked, imdbId)) {
            throw new ConflictException("This movie is already in your favorites");
        }

        int limit = limits.free().favorites();
        if (locked.getSubscriptionPlan() == SubscriptionPlan.FREE && userFavoriteRepository.countByUser(locked) >= limit) {
            throw new SubscriptionLimitExceededException(
                    "Free plan limit reached (" + limit + " favorites). Upgrade to Pro to add more favorites.");
        }

        Movie movie = movieRepository.findById(imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Movie not found"));

        UserFavorite favorite = UserFavorite.builder()
                .user(locked)
                .imdbId(imdbId)
                .title(Objects.toString(movie.getTitle(), ""))
                .poster(Objects.toString(movie.getPoster(), ""))
                .year(Objects.toString(movie.getYear(), ""))
                .genre(Objects.toString(movie.getGenre(), ""))
                .build();

        userFavoriteRepository.save(Objects.requireNonNull(favorite));

        return new AddFavoriteResponse(
                favorite.getId(),
                favorite.getImdbId(),
                favorite.getTitle(),
                favorite.getWatchStatus(),
                "Added to favorites");
    }

    @Transactional
    public UpdateFavoriteResponse updateFavorite(User user, String imdbId, UpdateFavoriteRequest request) {
        UserFavorite fav = userFavoriteRepository.findByUserAndImdbId(user, imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Favorite movie not found"));

        if (request.watchStatus() != null) {
            fav.setWatchStatus(InputBounds.watchStatus(request.watchStatus()));
        }

        if (request.userRating() != null) {
            fav.setUserRating(InputBounds.rating(request.userRating()));
        }

        userFavoriteRepository.save(Objects.requireNonNull(fav));

        return new UpdateFavoriteResponse(
                fav.getImdbId(),
                fav.getWatchStatus(),
                fav.getUserRating(),
                "Updated successfully");
    }

    @Transactional
    @CacheEvict(value = "recommendations", key = "#user.id")
    public void removeFavorite(User user, String imdbId) {
        userFavoriteRepository.deleteByUserAndImdbId(user, imdbId);
    }

    public Map<String, Object> checkFavorite(User user, String imdbId) {
        boolean isFavorite = userFavoriteRepository.existsByUserAndImdbId(user, imdbId);
        return Map.of("is_favorite", isFavorite);
    }
}
