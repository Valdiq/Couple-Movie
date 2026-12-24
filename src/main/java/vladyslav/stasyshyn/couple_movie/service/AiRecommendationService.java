package vladyslav.stasyshyn.couple_movie.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.dto.RecommendationResponse;
import vladyslav.stasyshyn.couple_movie.dto.RecommendationResponse.RecommendationGroup;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.UserFavorite;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserFavoriteRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRepository;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;

import java.util.*;
import java.util.stream.Collectors;

@Service
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
public class AiRecommendationService {

    /** Nearest films looked at per seed film. */
    static final int NEIGHBOURS = 100;
    /** One full row on a computer, two or three on a phone. */
    static final int PER_GROUP = 6;

    private final AiVectorizationService vectorIndex;
    private final MovieRepository movieRepository;
    private final UserFavoriteRepository userFavoriteRepository;
    private final CoupleMovieRepository coupleMovieRepository;
    private final WatchGroupMovieRepository groupMovieRepository;
    private final SkipService skips;

    public AiRecommendationService(AiVectorizationService vectorIndex,
                                   MovieRepository movieRepository,
                                   UserFavoriteRepository userFavoriteRepository,
                                   CoupleMovieRepository coupleMovieRepository,
                                   WatchGroupMovieRepository groupMovieRepository,
                                   SkipService skips) {
        this.vectorIndex = vectorIndex;
        this.movieRepository = movieRepository;
        this.userFavoriteRepository = userFavoriteRepository;
        this.coupleMovieRepository = coupleMovieRepository;
        this.groupMovieRepository = groupMovieRepository;
        this.skips = skips;
    }

    @Cacheable(value = "recommendations", key = "#user.id")
    public RecommendationResponse getRecommendations(User user) {
        List<UserFavorite> favorites = userFavoriteRepository.findByUser(user);
        List<CoupleMovie> coupleMovies = getCoupleMovies(user);

        Set<String> knownImdbIds = new HashSet<>();
        favorites.forEach(f -> knownImdbIds.add(f.getImdbId()));
        coupleMovies.forEach(cm -> knownImdbIds.add(cm.getImdbId()));

        int totalKnown = knownImdbIds.size();
        if (totalKnown < 3) {
            return RecommendationResponse.empty("NEED_FAVORITES",
                    "Add at least 3 movies to your favorites or couple list to get personalized recommendations.");
        }

        List<String> seedImdbIds = pickSeedMovies(favorites, coupleMovies, 20);
        List<Movie> seedMovies = movieRepository.findByImdbIdIn(seedImdbIds);
        Collections.shuffle(seedMovies);

        // F-09: the user's own skips: recently skipped films are left out, their neighbours and often-skipped genres
        // ranked lower.
        return generateRecommendations(seedMovies, knownImdbIds, 3, PER_GROUP, skips.profile(user.getId()));
    }

    @Cacheable(value = "groupRecommendations", key = "#groupId")
    public RecommendationResponse getGroupRecommendations(Long groupId) {
        List<WatchGroupMovie> groupMovies = groupMovieRepository.findByGroupId(groupId);

        Set<String> knownImdbIds = groupMovies.stream()
                .map(WatchGroupMovie::getImdbId)
                .collect(Collectors.toSet());

        if (knownImdbIds.size() < 3) {
            return RecommendationResponse.empty("NEED_GROUP_MOVIES",
                    "Add at least 3 movies to your group watchlist to get group recommendations.");
        }

        List<String> seedImdbIds = groupMovies.stream()
                .map(WatchGroupMovie::getImdbId)
                .limit(20)
                .collect(Collectors.toList());
        List<Movie> seedMovies = movieRepository.findByImdbIdIn(seedImdbIds);
        Collections.shuffle(seedMovies);

        return generateRecommendations(seedMovies, knownImdbIds, 4, PER_GROUP, SkipService.Profile.EMPTY);
    }

    private RecommendationResponse generateRecommendations(
            List<Movie> seedMovies,
            Set<String> knownImdbIds,
            int targetGroups,
            int moviesPerGroup,
            SkipService.Profile skipped
    ) {
        if (seedMovies.isEmpty()) {
            return RecommendationResponse.empty("PROFILE_FAILED", "Unable to analyze your taste profile. Try adding more movies.");
        }

        List<RecommendationGroup> groups = new ArrayList<>();
        Set<String> alreadyRecommendedIds = new HashSet<>();

        for (Movie seed : seedMovies) {
            if (groups.size() >= targetGroups) break;

            // Only vectors of the current embedding model (Phase 3 item 5). Load test: the seed's stored vector, so
            // no text is embedded on the request; a film not embedded yet still gets the text query.
            List<String> foundImdbIds = vectorIndex.similarToFilm(seed.getImdbId(), NEIGHBOURS);
            if (foundImdbIds.isEmpty()) {
                foundImdbIds = vectorIndex.similarImdbIds(buildQueryForSeed(seed), NEIGHBOURS);
            }

            List<Movie> validFoundMovies = movieRepository.findByImdbIdIn(foundImdbIds);
            Map<String, Movie> movieMap = validFoundMovies.stream()
                    .collect(Collectors.toMap(Movie::getImdbId, m -> m, (a, b) -> a));

            List<Movie> candidates = new ArrayList<>();
            boolean isSeedAnimation = seed.getGenre() != null && seed.getGenre().contains("Animation");
            Set<String> seedGenres = extractGenres(seed.getGenre());

            for (String id : foundImdbIds) {
                if (knownImdbIds.contains(id) || alreadyRecommendedIds.contains(id) || !movieMap.containsKey(id)
                        || skipped.hidden().contains(id)) {
                    continue;
                }

                Movie candidate = movieMap.get(id);
                boolean isCandidateAnimation = candidate.getGenre() != null && candidate.getGenre().contains("Animation");

                if (isSeedAnimation != isCandidateAnimation) {
                    continue;
                }

                Set<String> candidateGenres = extractGenres(candidate.getGenre());
                candidateGenres.retainAll(seedGenres);
                if (candidateGenres.isEmpty() && !seedGenres.isEmpty()) {
                    continue;
                }

                candidates.add(candidate);
            }

            candidates.sort((m1, m2) -> {
                double r1 = m1.getImdbRating() != null ? m1.getImdbRating() : 0.0;
                double r2 = m2.getImdbRating() != null ? m2.getImdbRating() : 0.0;
                return Double.compare(r2, r1);
            });

            Map<String, Movie> byId = candidates.stream().collect(Collectors.toMap(Movie::getImdbId, m -> m, (a, b) -> a));
            List<Movie> top15 = skips.rerank(skipped, candidates.stream().map(Movie::getImdbId).toList()).stream()
                    .limit(15).map(byId::get).collect(Collectors.toList());
            Collections.shuffle(top15);
            List<Movie> topLimit = top15.stream().limit(moviesPerGroup).collect(Collectors.toList());
            if (topLimit.size() == moviesPerGroup) {
                groups.add(new RecommendationGroup("Because you loved " + seed.getTitle(), topLimit, seed.getTitle()));
                topLimit.forEach(m -> alreadyRecommendedIds.add(m.getImdbId()));
            }
        }

        if (groups.isEmpty()) {
            return RecommendationResponse.empty("ALL_DISCOVERED", "You've already discovered all similar movies! Try branching out.");
        }

        return new RecommendationResponse(groups, null);
    }

    private List<String> pickSeedMovies(List<UserFavorite> favorites, List<CoupleMovie> coupleMovies, int maxSeeds) {
        List<UserFavorite> rated = favorites.stream()
                .filter(f -> f.getUserRating() != null && f.getUserRating() > 0)
                .sorted(Comparator.comparingDouble(UserFavorite::getUserRating).reversed())
                .collect(Collectors.toList());

        List<String> seedIds = new ArrayList<>();
        for (UserFavorite f : rated) {
            if (seedIds.size() >= maxSeeds) break;
            seedIds.add(f.getImdbId());
        }

        if (seedIds.size() < maxSeeds) {
            List<UserFavorite> recent = favorites.stream()
                    .sorted(Comparator.comparing(UserFavorite::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .collect(Collectors.toList());
            for (UserFavorite f : recent) {
                if (seedIds.size() >= maxSeeds) break;
                if (!seedIds.contains(f.getImdbId())) seedIds.add(f.getImdbId());
            }
        }

        if (seedIds.size() < maxSeeds) {
            for (CoupleMovie cm : coupleMovies) {
                if (seedIds.size() >= maxSeeds) break;
                if (!seedIds.contains(cm.getImdbId())) seedIds.add(cm.getImdbId());
            }
        }

        return seedIds;
    }

    private Set<String> extractGenres(String genreString) {
        if (genreString == null || genreString.equalsIgnoreCase("N/A") || genreString.isBlank()) {
            return new HashSet<>();
        }
        return Arrays.stream(genreString.split(","))
                .map(String::trim)
                .collect(Collectors.toSet());
    }

    private String buildQueryForSeed(Movie movie) {
        return String.format(
                "Title: %s\nYear: %s\nGenres: %s\nDirector: %s\nActors: %s\nPlot: %s",
                movie.getTitle() != null ? movie.getTitle() : "N/A",
                movie.getYear() != null ? movie.getYear() : "N/A",
                movie.getGenre() != null ? movie.getGenre() : "N/A",
                movie.getDirector() != null ? movie.getDirector() : "N/A",
                movie.getActors() != null ? movie.getActors() : "N/A",
                movie.getPlot() != null ? movie.getPlot() : "N/A"
        );
    }

    private List<CoupleMovie> getCoupleMovies(User user) {
        if (user.getPartnerId() == null) return List.of();
        try {
            String coupleKey = CoupleMovie.buildCoupleKey(user.getId(), user.getPartnerId());
            return coupleMovieRepository.findByCoupleKey(coupleKey);
        } catch (Exception e) {
            return List.of();
        }
    }
}
