package vladyslav.stasyshyn.couple_movie.service;

import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.dto.*;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimit;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CoupleMovieService {

    private final CoupleMovieRepository coupleMovieRepository;
    private final MovieRepository movieRepository;
    private final UserRepository userRepository;
    private final EntitlementService entitlements;

    /**
     * Locks the user's and the partner's rows in id order (no deadlock between partners) and returns the
     * locked user. Rows are read only through the locking query, so their state is current.
     */
    private User lockCouple(User user) {
        Long partnerId = user.getPartnerId();
        if (partnerId == null) {
            throw new ConflictException("NO_PARTNER", "You don't have a partner.");
        }
        User a = userRepository.findByIdForUpdate(Math.min(user.getId(), partnerId))
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User b = userRepository.findByIdForUpdate(Math.max(user.getId(), partnerId))
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User me = a.getId().equals(user.getId()) ? a : b;
        if (!partnerId.equals(me.getPartnerId())) {
            throw new ConflictException("Your couple link has changed. Please reload and try again.");
        }
        return me;
    }

    private String getCoupleKey(User user) {
        if (user.getPartnerId() == null) {
            throw new ConflictException("NO_PARTNER", "You don't have a partner.");
        }
        return CoupleMovie.buildCoupleKey(user.getId(), user.getPartnerId());
    }

    @Transactional(readOnly = true)
    public List<CoupleMovieResponse> getSharedMovies(User user) {
        String coupleKey = getCoupleKey(user);
        var movies = coupleMovieRepository.findByCoupleKeyWithDetails(coupleKey, user.getId());

        return movies.stream().map(CoupleMovieResponse::fromProjection).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<String> getMyAddedMovieIds(User user) {
        if (user.getPartnerId() == null) {
            return List.of();
        }
        String coupleKey = getCoupleKey(user);
        return coupleMovieRepository.findMyAddedImdbIds(coupleKey, user.getId());
    }

    @Transactional
    @CacheEvict(value = "recommendations", key = "#user.id")
    public AddMovieResponse addMovie(User user, Map<String, Object> movieData) {
        String imdbId = movieData.get("imdb_id") != null ? String.valueOf(movieData.get("imdb_id")) : null;

        if (imdbId == null || imdbId.isBlank()) {
            throw new BadRequestException("imdb_id is required");
        }
        InputBounds.maxLength(imdbId, "imdb_id", InputBounds.MAX_IMDB_ID);

        // IMP-08 (D-17): both partners add to one list, so lock both user rows (lower id first, no deadlock)
        // before counting; the count and the insert then happen one request at a time per couple.
        User me = lockCouple(user);
        String coupleKey = CoupleMovie.buildCoupleKey(me.getId(), me.getPartnerId());

        var existing = coupleMovieRepository.findByCoupleKeyAndImdbId(coupleKey, imdbId);

        // The limit applies to new films only: a partner can still match a film already on a full list.
        // IMP-14: the shared list is the Us space; only a Duo held by either partner lifts the limit.
        Integer limit = existing.isEmpty() ? entitlements.sharedListLimit(me) : null;
        if (limit != null && coupleMovieRepository.countByCoupleKey(coupleKey) >= limit) {
            throw new SubscriptionLimitExceededException(PlanLimit.SHARED_LIST, "Free plan limit reached (" + limit
                    + " films). Duo makes your shared list unlimited for both of you.");
        }

        CoupleMovie movieToAdd;

        if (existing.isPresent()) {
            movieToAdd = existing.get();
            if (movieToAdd.getAddedByUserId().equals(user.getId())) {
                movieToAdd.setUserYouAdded(true);
            } else {
                movieToAdd.setPartnerAdded(true);
            }
        } else {
            Movie newMovieToAdd = movieRepository.findById(imdbId).orElse(null);

            movieToAdd = CoupleMovie.builder()
                    .coupleKey(coupleKey)
                    .imdbId(imdbId)
                    .title(newMovieToAdd != null && newMovieToAdd.getTitle() != null ? newMovieToAdd.getTitle() : "")
                    .poster(newMovieToAdd != null && newMovieToAdd.getPoster() != null ? newMovieToAdd.getPoster() : "")
                    .year(newMovieToAdd != null && newMovieToAdd.getYear() != null ? newMovieToAdd.getYear() : "")
                    .genre(newMovieToAdd != null && newMovieToAdd.getGenre() != null ? newMovieToAdd.getGenre() : "")
                    .addedByUserId(user.getId())
                    .userYouAdded(true)
                    .partnerAdded(false)
                    .user1Id(user.getId())
                    .build();
        }

        coupleMovieRepository.save(Objects.requireNonNull(movieToAdd));

        return new AddMovieResponse(
                movieToAdd.getId(),
                movieToAdd.getImdbId(),
                movieToAdd.getTitle(),
                "Added to shared favorites");
    }

    /**
     * F-02: a live swipe match goes on the shared list as chosen by both partners, under the same shared-list limit
     * as {@link #addMovie}.
     */
    @Transactional
    @CacheEvict(value = "recommendations", key = "#user.id")
    public AddMovieResponse addMatchedMovie(User user, String imdbId) {
        AddMovieResponse response = addMovie(user, Map.of("imdb_id", imdbId));
        coupleMovieRepository.findByCoupleKeyAndImdbId(getCoupleKey(user), imdbId).ifPresent(m -> {
            m.setUserYouAdded(true);
            m.setPartnerAdded(true);
        });
        return response;
    }

    @Transactional
    @CacheEvict(value = "recommendations", key = "#user.id")
    public void removeMovie(User user, String imdbId) {
        String coupleKey = getCoupleKey(user);
        coupleMovieRepository.deleteByCoupleKeyAndImdbId(coupleKey, imdbId);
    }

    @Transactional
    public UpdateMovieStatusResponse updateMovieStatus(User user, String imdbId, Map<String, Object> body) {
        String coupleKey = getCoupleKey(user);

        CoupleMovie movie = coupleMovieRepository.findByCoupleKeyAndImdbId(coupleKey, imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Movie not found in shared list"));

        if (body.containsKey("watch_status")) {
            WatchStatus newStatus = InputBounds.watchStatus(body.get("watch_status"));
            movie.setWatchStatus(newStatus);
            if (newStatus == WatchStatus.WATCHLIST) {
                if (movie.getUser1Id() != null && movie.getUser1Id().equals(user.getId())) {
                    movie.setUser1Rating(null);
                } else if (movie.getUser2Id() != null && movie.getUser2Id().equals(user.getId())) {
                    movie.setUser2Rating(null);
                }
            }
        }

        if (body.containsKey("rating")) {
            double rating = InputBounds.rating(body.get("rating"));
            if (movie.getUser1Id() != null && movie.getUser1Id().equals(user.getId())) {
                movie.setUser1Rating(rating);
            } else if (movie.getUser2Id() != null && movie.getUser2Id().equals(user.getId())) {
                movie.setUser2Rating(rating);
            } else if (movie.getUser1Id() == null) {
                movie.setUser1Id(user.getId());
                movie.setUser1Rating(rating);
            } else {
                movie.setUser2Id(user.getId());
                movie.setUser2Rating(rating);
            }
        }

        coupleMovieRepository.save(movie);

        return new UpdateMovieStatusResponse(
                movie.getImdbId(),
                movie.getWatchStatus(),
                "Updated successfully");
    }

    @Transactional(readOnly = true)
    public GetStatusResponse getStats(User user) {
        String coupleKey = getCoupleKey(user);
        List<CoupleMovie> allMovies = coupleMovieRepository.findByCoupleKey(coupleKey);

        int matches = (int) allMovies.stream().filter(m -> m.isUserYouAdded() && m.isPartnerAdded()).count();
        int watchlist = (int) allMovies.stream().filter(m -> WatchStatus.WATCHLIST == m.getWatchStatus()).count();
        int watched = (int) allMovies.stream().filter(m -> WatchStatus.WATCHED == m.getWatchStatus()).count();

        return new GetStatusResponse(
                matches,
                watchlist,
                watched);
    }

    @Transactional
    public RateMovieResponse rateMovie(User user, String imdbId, Map<String, Object> body) {
        double rating = InputBounds.rating(body.get("rating"));
        String coupleKey = getCoupleKey(user);

        CoupleMovie movie = coupleMovieRepository.findByCoupleKeyAndImdbId(coupleKey, imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Movie not found in shared list"));

        if (movie.getUser1Id() != null && movie.getUser1Id().equals(user.getId())) {
            movie.setUser1Rating(rating);
        } else if (movie.getUser2Id() != null && movie.getUser2Id().equals(user.getId())) {
            movie.setUser2Rating(rating);
        } else if (movie.getUser1Id() == null) {
            movie.setUser1Id(user.getId());
            movie.setUser1Rating(rating);
        } else {
            movie.setUser2Id(user.getId());
            movie.setUser2Rating(rating);
        }

        coupleMovieRepository.save(movie);

        return new RateMovieResponse(
                movie.getImdbId(),
                rating,
                movie.getWatchStatus(),
                "Rated successfully");
    }

    @Transactional(readOnly = true)
    public boolean isAddedByUser(User user, String imdbId) {
        if (user.getPartnerId() == null) {
            return false;
        }

        String coupleKey = getCoupleKey(user);
        var opt = coupleMovieRepository.findByCoupleKeyAndImdbId(coupleKey, imdbId);
        if (opt.isEmpty()) {
            return false;
        }

        CoupleMovie movie = opt.get();
        return movie.getAddedByUserId() != null && movie.getAddedByUserId().equals(user.getId())
                ? movie.isUserYouAdded()
                : movie.isPartnerAdded();
    }
}
