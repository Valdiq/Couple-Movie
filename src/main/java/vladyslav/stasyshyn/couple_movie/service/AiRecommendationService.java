package vladyslav.stasyshyn.couple_movie.service;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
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

import java.util.*;
import java.util.stream.Collectors;

@Service
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
public class AiRecommendationService {

    private final VectorStore vectorStore;
    private final MovieRepository movieRepository;
    private final UserFavoriteRepository userFavoriteRepository;
    private final CoupleMovieRepository coupleMovieRepository;
    private final WatchGroupMovieRepository groupMovieRepository;

    public AiRecommendationService(VectorStore vectorStore,
                                   MovieRepository movieRepository,
                                   UserFavoriteRepository userFavoriteRepository,
                                   CoupleMovieRepository coupleMovieRepository,
                                   WatchGroupMovieRepository groupMovieRepository) {
        this.vectorStore = vectorStore;
        this.movieRepository = movieRepository;
        this.userFavoriteRepository = userFavoriteRepository;
        this.coupleMovieRepository = coupleMovieRepository;
        this.groupMovieRepository = groupMovieRepository;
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
            return new RecommendationResponse(List.of(),
                    "Add at least 3 movies to your favorites or couple list to get personalized recommendations.");
        }

        List<String> seedImdbIds = pickSeedMovies(favorites, coupleMovies, 20);
        List<Movie> seedMovies = movieRepository.findByImdbIdIn(seedImdbIds);
        Collections.shuffle(seedMovies);

        return generateRecommendations(seedMovies, knownImdbIds, 3, 5);
    }

    @Cacheable(value = "groupRecommendations", key = "#groupId")
    public RecommendationResponse getGroupRecommendations(Long groupId) {
        List<WatchGroupMovie> groupMovies = groupMovieRepository.findByGroupId(groupId);

        Set<String> knownImdbIds = groupMovies.stream()
                .map(WatchGroupMovie::getImdbId)
                .collect(Collectors.toSet());

        if (knownImdbIds.size() < 3) {
            return new RecommendationResponse(List.of(),
                    "Add at least 3 movies to your group watchlist to get group recommendations.");
        }

        List<String> seedImdbIds = groupMovies.stream()
                .map(WatchGroupMovie::getImdbId)
                .limit(20)
                .collect(Collectors.toList());
        List<Movie> seedMovies = movieRepository.findByImdbIdIn(seedImdbIds);
        Collections.shuffle(seedMovies);

        return generateRecommendations(seedMovies, knownImdbIds, 4, 5);
    }

    private RecommendationResponse generateRecommendations(
            List<Movie> seedMovies,
            Set<String> knownImdbIds,
            int targetGroups,
            int moviesPerGroup
    ) {
        if (seedMovies.isEmpty()) {
            return new RecommendationResponse(List.of(), "Unable to analyze your taste profile. Try adding more movies.");
        }

        List<RecommendationGroup> groups = new ArrayList<>();
        Set<String> alreadyRecommendedIds = new HashSet<>();

        for (Movie seed : seedMovies) {
            if (groups.size() >= targetGroups) break;

            String queryText = buildQueryForSeed(seed);
            List<Document> documents = vectorStore.similaritySearch(
                    SearchRequest.builder().query(queryText).topK(100).build()
            );

            List<String> foundImdbIds = documents.stream()
                    .map(doc -> (String) doc.getMetadata().get("imdb_id"))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());

            List<Movie> validFoundMovies = movieRepository.findByImdbIdIn(foundImdbIds);
            Map<String, Movie> movieMap = validFoundMovies.stream()
                    .collect(Collectors.toMap(Movie::getImdbId, m -> m, (a, b) -> a));

            List<Movie> candidates = new ArrayList<>();
            boolean isSeedAnimation = seed.getGenre() != null && seed.getGenre().contains("Animation");
            Set<String> seedGenres = extractGenres(seed.getGenre());

            for (String id : foundImdbIds) {
                if (knownImdbIds.contains(id) || alreadyRecommendedIds.contains(id) || !movieMap.containsKey(id)) {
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

            List<Movie> top15 = candidates.stream().limit(15).collect(Collectors.toList());
            Collections.shuffle(top15);
            List<Movie> topLimit = top15.stream().limit(moviesPerGroup).collect(Collectors.toList());
            if (topLimit.size() == moviesPerGroup) {
                groups.add(new RecommendationGroup("Because you loved " + seed.getTitle(), topLimit));
                topLimit.forEach(m -> alreadyRecommendedIds.add(m.getImdbId()));
            }
        }

        if (groups.isEmpty()) {
            return new RecommendationResponse(List.of(), "You've already discovered all similar movies! Try branching out.");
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
