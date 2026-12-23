package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.dto.SearchPageResponse;
import vladyslav.stasyshyn.couple_movie.series.ContentType;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
public class AiMovieSearchService {

    private static final int TEXT_FALLBACK_SIZE = 200;
    private static final int POOL_SIZE = 1000;
    private static final int MAX_TITLE_MATCHES = 20;
    private static final int SIMILAR_TO_NAMED = 200;
    /** The usual constant of reciprocal rank fusion: the first few places do not outweigh everything else. */
    private static final int RANK_SMOOTHING = 60;

    private final AiVectorizationService vectorIndex;
    private final MovieSearchService textSearch;
    private final MovieRepository movieRepository;
    private final EntitlementService entitlements;

    public SearchPageResponse search(String query, int page, int size, User user) {
        return search(query, page, size, user, ContentType.ALL);
    }

    /** F-10: the same, limited to films or series. */
    public SearchPageResponse search(String query, int page, int size, User user, ContentType type) {
        // IMP-08 (D-17): one atomic conditional update; parallel requests cannot pass the daily limit.
        entitlements.consumeAiSearch(user);

        // A film named in the query comes first. The model only knows meaning: "Lalaland" as one word looks to it like
        // names in Hindi film titles, so on its own it never finds La La Land.
        List<String> named = textSearch.idsByTitle(query, type, MAX_TITLE_MATCHES);

        // Current-model vectors only (Phase 3 item 5): vectors of an older model are never compared with this query.
        // A query that is a title goes on with films like that one.
        List<String> similar = named.isEmpty() ? List.of() : vectorIndex.similarToFilm(named.get(0), SIMILAR_TO_NAMED);
        if (similar.isEmpty()) {
            similar = vectorIndex.similarImdbIds(query, POOL_SIZE);
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>(similar);
        if (!vectorIndex.isReembedComplete()) {
            // The catalogue is still being re-embedded: add text-search matches so films without a new vector show up.
            textSearch.searchMovies(query, 0, TEXT_FALLBACK_SIZE).movies().forEach(m -> ids.add(m.getImdbId()));
        }
        ids.addAll(named);
        if (ids.isEmpty()) {
            return new SearchPageResponse(List.of(), 0, page, size);
        }

        Map<String, Movie> movies = movieRepository.findByImdbIdIn(new ArrayList<>(ids)).stream()
                .filter(m -> type.matches(m.getType()))
                .collect(Collectors.toMap(Movie::getImdbId, m -> m, (a, b) -> a));

        List<Movie> validMovies = new ArrayList<>();
        named.stream().map(movies::remove).filter(Objects::nonNull).forEach(validMovies::add);
        validMovies.addAll(byMeaningAndPopularity(ids.stream().map(movies::get).filter(Objects::nonNull).toList()));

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

    /**
     * {@code films} come closest in meaning first. Ordering the pool by votes alone put famous but barely related
     * films on top, so both ranks count equally (reciprocal rank fusion).
     */
    static List<Movie> byMeaningAndPopularity(List<Movie> films) {
        List<Movie> popular = new ArrayList<>(films);
        popular.sort(Comparator.comparingLong((Movie m) -> parseVotes(m.getImdbVotes())).reversed());
        Map<String, Double> score = new HashMap<>();
        for (int i = 0; i < films.size(); i++) {
            score.merge(films.get(i).getImdbId(), 1.0 / (RANK_SMOOTHING + i), Double::sum);
            score.merge(popular.get(i).getImdbId(), 1.0 / (RANK_SMOOTHING + i), Double::sum);
        }
        List<Movie> out = new ArrayList<>(films);
        out.sort(Comparator.comparingDouble((Movie m) -> score.get(m.getImdbId())).reversed());
        return out;
    }

    private static long parseVotes(String votesStr) {
        if (votesStr == null || votesStr.equalsIgnoreCase("N/A") || votesStr.isEmpty()) return 0L;
        try {
            return Long.parseLong(votesStr.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
