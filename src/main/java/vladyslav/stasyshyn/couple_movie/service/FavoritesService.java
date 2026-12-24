package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.dto.AddFavoriteResponse;
import vladyslav.stasyshyn.couple_movie.dto.FavoriteResponse;
import vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteRequest;
import vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteResponse;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.UserFavorite;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteBulkRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimit;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
    private final EntitlementService entitlements;
    private final UserFavoriteBulkRepository bulkFavorites;

    /** F-04: one film to import; {@code rating} on the 0.5 to 5 scale or null. */
    public record ImportedFilm(String imdbId, boolean watched, Double rating, LocalDate seenOn) {
    }

    /**
     * F-04: what an import changed.
     *
     * @param skippedByLimit  new films not added because the free favourites limit was reached
     * @param favoritesLimit  the limit that applied, or null (unlimited)
     * @param skippedImdbIds  the skipped films, most important first (capped at 100)
     */
    public record ImportOutcome(int added, int updated, int unchanged, int skippedByLimit, Integer favoritesLimit,
                                List<String> skippedImdbIds) {
    }

    /** Rated films first (best first), then the other watched films, then the watchlist. */
    static final Comparator<ImportedFilm> IMPORT_PRIORITY = Comparator
            .comparing((ImportedFilm f) -> f.rating() == null)
            .thenComparing(f -> f.rating() == null ? 0 : -f.rating())
            .thenComparing(f -> !f.watched());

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
            throw new ConflictException("ALREADY_IN_FAVORITES", "This movie is already in your favorites");
        }

        Integer limit = entitlements.favoritesLimit(locked);
        if (limit != null && userFavoriteRepository.countByUser(locked) >= limit) {
            throw new SubscriptionLimitExceededException(PlanLimit.FAVORITES,
                    "Free plan limit reached (" + limit + " favorites). Solo or Duo makes favourites unlimited.");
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

    /**
     * F-04: writes imported history. Ratings, watched and watchlist films all live in the favourites list, so the
     * plan's favourites limit applies to the import too (free: 15 films in total). When the limit stops the
     * import, rated films are kept first, best rated first, then watched, then the watchlist. A film already in
     * the list is never duplicated or downgraded: it becomes watched if the import says so, and gets the imported
     * rating only if it has none. Importing the same file twice therefore changes nothing the second time.
     */
    @Transactional
    @CacheEvict(value = "recommendations", key = "#user.id")
    public ImportOutcome importFilms(User user, List<ImportedFilm> films) {
        User locked = userRepository.findByIdForUpdate(user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Map<String, UserFavorite> existing = new HashMap<>();
        userFavoriteRepository.findByUser(locked).forEach(f -> existing.put(f.getImdbId(), f));

        int updated = 0;
        int unchanged = 0;
        List<ImportedFilm> fresh = new ArrayList<>();
        Map<String, LocalDate> newlyWatched = new HashMap<>();
        for (ImportedFilm film : films) {
            UserFavorite fav = existing.get(film.imdbId());
            if (fav == null) {
                fresh.add(film);
                continue;
            }
            boolean changed = false;
            if ((film.watched() || film.rating() != null) && fav.getWatchStatus() != WatchStatus.WATCHED) {
                fav.setWatchStatus(WatchStatus.WATCHED);
                newlyWatched.put(film.imdbId(), film.seenOn());
                changed = true;
            }
            if (film.rating() != null && fav.getUserRating() == null) {
                fav.setUserRating(film.rating());
                changed = true;
            }
            if (changed) {
                updated++;
            } else {
                unchanged++;
            }
        }

        fresh.sort(IMPORT_PRIORITY);
        Integer limit = entitlements.favoritesLimit(locked);
        int room = limit == null ? fresh.size() : Math.max(0, Math.min(fresh.size(), limit - existing.size()));
        List<ImportedFilm> toAdd = fresh.subList(0, room);
        List<ImportedFilm> skipped = fresh.subList(room, fresh.size());

        Map<String, Movie> catalogue = new HashMap<>();
        List<String> ids = toAdd.stream().map(ImportedFilm::imdbId).toList();
        for (int start = 0; start < ids.size(); start += 1000) {
            movieRepository.findByImdbIdIn(ids.subList(start, Math.min(ids.size(), start + 1000)))
                    .forEach(m -> catalogue.put(m.getImdbId(), m));
        }
        List<UserFavorite> rows = new ArrayList<>();
        for (ImportedFilm film : toAdd) {
            Movie movie = catalogue.get(film.imdbId());
            if (movie == null) {
                continue; // removed from the catalogue since the preview
            }
            if (film.watched() || film.rating() != null) {
                newlyWatched.put(film.imdbId(), film.seenOn());
            }
            rows.add(UserFavorite.builder()
                    .imdbId(film.imdbId())
                    .title(clip(movie.getTitle()))
                    .poster(fits(movie.getPoster()))
                    .year(clip(movie.getYear()))
                    .genre(clip(movie.getGenre()))
                    .watchStatus(film.watched() || film.rating() != null ? WatchStatus.WATCHED : WatchStatus.PLAN_TO_WATCH)
                    .userRating(film.rating())
                    .build());
        }
        int added = rows.isEmpty() ? 0 : bulkFavorites.insertIgnoringDuplicates(locked.getId(), rows);
        // The database dates a film that becomes watched with today; an imported film was watched when the export says,
        // or on an unknown day.
        userFavoriteRepository.flush();
        bulkFavorites.setWatchedOn(locked.getId(), newlyWatched);
        return new ImportOutcome(added, updated, unchanged, skipped.size(), limit,
                skipped.stream().limit(100).map(ImportedFilm::imdbId).toList());
    }

    /** user_favorites text columns hold 255 characters. */
    private static String clip(String text) {
        String value = Objects.toString(text, "");
        return value.length() > 255 ? value.substring(0, 255) : value;
    }

    /** A cut poster URL is a broken one, so an over-long URL is left out. */
    private static String fits(String url) {
        String value = Objects.toString(url, "");
        return value.length() > 255 ? "" : value;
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
