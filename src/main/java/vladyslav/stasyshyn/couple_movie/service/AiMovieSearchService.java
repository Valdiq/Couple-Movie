package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.dto.SearchPageResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.limits.PlanUsageService;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
public class AiMovieSearchService {

    private static final int TEXT_FALLBACK_SIZE = 200;

    private final AiVectorizationService vectorIndex;
    private final MovieSearchService textSearch;
    private final MovieRepository movieRepository;
    private final PlanUsageService planUsageService;

    public SearchPageResponse search(String query, int page, int size, User user) {
        // IMP-08 (D-17): one atomic conditional update; parallel requests cannot pass the daily limit.
        if (user.getSubscriptionPlan() == SubscriptionPlan.FREE && !planUsageService.tryConsumeAiSearch(user.getId())) {
            throw new SubscriptionLimitExceededException("You have used today's free AI searches. They reset at midnight UTC, or upgrade to Pro for unlimited AI searches.");
        }

        int poolSize = 1000;

        // Current-model vectors only (Phase 3 item 5): vectors of an older model are never compared with this query.
        LinkedHashSet<String> ids = new LinkedHashSet<>(vectorIndex.similarImdbIds(query, poolSize));
        if (!vectorIndex.isReembedComplete()) {
            // The catalogue is still being re-embedded: add text-search matches so films without a new vector show up.
            textSearch.searchMovies(query, 0, TEXT_FALLBACK_SIZE).movies().forEach(m -> ids.add(m.getImdbId()));
        }
        List<String> imdbIds = new ArrayList<>(ids);

        if (imdbIds.isEmpty()) {
            return new SearchPageResponse(List.of(), 0, page, size);
        }

        List<Movie> allFoundMovies = movieRepository.findByImdbIdIn(imdbIds);

        Map<String, Movie> movieMap = allFoundMovies.stream()
                .collect(Collectors.toMap(Movie::getImdbId, m -> m, (a, b) -> a));

        List<Movie> validMovies = new ArrayList<>();
        for (String id : imdbIds) {
            if (movieMap.containsKey(id)) {
                validMovies.add(movieMap.get(id));
            }
        }

        validMovies.sort((m1, m2) -> {
            long votes1 = parseVotes(m1.getImdbVotes());
            long votes2 = parseVotes(m2.getImdbVotes());
            return Long.compare(votes2, votes1);
        });

        int start = Math.min(page * size, validMovies.size());
        int end = Math.min((page + 1) * size, validMovies.size());
        List<Movie> pageContent = validMovies.subList(start, end);

        return new SearchPageResponse(
                pageContent,
                validMovies.size(),
                page,
                size
        );
    }

    private long parseVotes(String votesStr) {
        if (votesStr == null || votesStr.equalsIgnoreCase("N/A") || votesStr.isEmpty()) return 0L;
        try {
            return Long.parseLong(votesStr.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
