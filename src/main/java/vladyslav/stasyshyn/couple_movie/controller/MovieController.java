package vladyslav.stasyshyn.couple_movie.controller;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vladyslav.stasyshyn.couple_movie.dto.RecommendationResponse;
import vladyslav.stasyshyn.couple_movie.dto.SearchPageResponse;
import vladyslav.stasyshyn.couple_movie.dto.omdb.OmdbSearchResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.service.*;
import vladyslav.stasyshyn.couple_movie.surprise.SurpriseService;
import vladyslav.stasyshyn.couple_movie.series.ContentType;
import vladyslav.stasyshyn.couple_movie.series.SeriesService;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;
import vladyslav.stasyshyn.couple_movie.translation.MovieLocalizer;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Controller for public movie search and details retrieval.
 */
@RestController
@RequestMapping("/api/v1/movies")
@RequiredArgsConstructor
@Slf4j
public class MovieController {

    private final OmdbService omdbService;
    private final MovieSearchService movieSearchService;
    private final EmotionGenreService emotionGenreService;
    private final TmdbService tmdbService;
    private final SurpriseService surpriseService;
    private final Optional<AiMovieSearchService> aiMovieSearchService;
    private final Optional<AiRecommendationService> aiRecommendationService;
    /** F-13: film data in the request's language (Accept-Language), English where there is no translation. */
    private final MovieLocalizer localizer;
    private final SeriesService seriesService;
    private final PosterService posterService;

    /**
     * Search for movies by title using the external OMDb API.
     *
     * @param title The title of the movie to search for.
     * @return Search response containing a list of movies.
     */
    @GetMapping("/search")
    public ResponseEntity<OmdbSearchResponse> searchMovies(@RequestParam("title") @Size(max = InputBounds.MAX_QUERY) String title) {
        return ResponseEntity.ok(omdbService.searchMovies(title));
    }

    /**
     * Search for ALL movies matching a title (multi-page OMDb fetch).
     *
     * @param title The title of the movie to search for.
     * @return Search response containing all found movies.
     */
    @GetMapping("/search-all")
    public ResponseEntity<OmdbSearchResponse> searchAllMovies(@RequestParam("title") @Size(max = InputBounds.MAX_QUERY) String title) {
        return ResponseEntity.ok(omdbService.searchAllMovies(title));
    }

    /**
     * Get live trending movies/series from TMDB, populated via OMDb cache/DB.
     *
     * @return List of trending movies.
     */
    @GetMapping("/trending")
    public ResponseEntity<List<Movie>> getTrending() {
        return ResponseEntity.ok(localizer.movies(tmdbService.getTrending(), ContentLanguage.current()));
    }

    /**
     * Advanced search using Elasticsearch for cached movies.
     *
     * @param query The search query string.
     * @param page  The page number.
     * @param size  The number of results per page.
     * @return Paginated search results.
     */
    @GetMapping("/advanced-search")
    public ResponseEntity<SearchPageResponse> advancedSearch(
            @RequestParam("query") @Size(max = InputBounds.MAX_QUERY) String query,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) @Max(InputBounds.MAX_PAGE) int page,
            @RequestParam(value = "size", defaultValue = "20") @Min(1) @Max(InputBounds.MAX_PAGE_SIZE) int size,
            @RequestParam(value = "type", required = false) @Size(max = 10) String type) {
        String language = ContentLanguage.current();
        return ResponseEntity.ok(localizer.page(movieSearchService.searchMovies(query, page, size, language,
                ContentType.parse(type, ContentType.ALL)), language));
    }

    /**
     * Autocomplete suggestions using Elasticsearch for cached movies.
     *
     * @param query The partial search query string.
     * @param limit The maximum number of suggestions to return.
     * @return List of suggested movies.
     */
    @GetMapping("/autocomplete")
    public ResponseEntity<List<Movie>> autocomplete(@RequestParam("query") @Size(max = InputBounds.MAX_QUERY) String query,
                                                    @RequestParam(value = "limit", defaultValue = "5") @Min(1) @Max(InputBounds.MAX_PAGE_SIZE) int limit) {
        return ResponseEntity.ok(localizer.storedOnly(movieSearchService.autocomplete(query, limit), ContentLanguage.current()));
    }

    /**
     * AI-Powered Semantic Search for movies using pgvector contextual similarity.
     *
     * @param query The semantic search query string.
     * @param page  The page number.
     * @param size  The number of results per page.
     * @return Paginated semantic search results.
     */
    @GetMapping("/search/ai")
    public ResponseEntity<SearchPageResponse> searchAi(
            @AuthenticationPrincipal User user,
            @RequestParam("query") @Size(max = InputBounds.MAX_QUERY) String query,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) @Max(InputBounds.MAX_PAGE) int page,
            @RequestParam(value = "size", defaultValue = "20") @Min(1) @Max(InputBounds.MAX_PAGE_SIZE) int size,
            @RequestParam(value = "type", required = false) @Size(max = 10) String type) {
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (aiMovieSearchService.isEmpty()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return ResponseEntity.ok(localizer.page(aiMovieSearchService.get().search(query, page, size, user,
                        ContentType.parse(type, ContentType.ALL)),
                ContentLanguage.current()));
    }

    /**
     * Search movies in Elasticsearch cache by one or more genres.
     *
     * @param genres List of genre names.
     * @param page   The page number.
     * @param size   The number of results per page.
     * @return Paginated search results matching the genres.
     */
    @GetMapping("/by-genres")
    public ResponseEntity<SearchPageResponse> getMoviesByGenres(
            @RequestParam("genres") @Size(max = InputBounds.MAX_FILTER_VALUES) List<@Size(max = InputBounds.MAX_FILTER_VALUE) String> genres,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) @Max(InputBounds.MAX_PAGE) int page,
            @RequestParam(value = "size", defaultValue = "20") @Min(1) @Max(InputBounds.MAX_PAGE_SIZE) int size,
            @RequestParam(value = "type", required = false) @Size(max = 10) String type) {
        return ResponseEntity.ok(localizer.page(movieSearchService.searchByGenres(genres, page, size,
                ContentType.parse(type, ContentType.ALL)), ContentLanguage.current()));
    }

    /**
     * Get movies matching an emotion.
     * "nostalgic" is special-cased: returns movies with rating > 9 and at least 10 years old.
     *
     * @param emotion The emotion name.
     * @return List of movies matching the mapped genres for the emotion.
     */
    @GetMapping("/by-emotion")
    public ResponseEntity<List<Movie>> getMoviesByEmotion(@RequestParam("emotion") @Size(max = InputBounds.MAX_FILTER_VALUE) String emotion) {
        if (emotion.equalsIgnoreCase("nostalgic")) {
            return ResponseEntity.ok(localizer.movies(movieSearchService.searchNostalgic(), ContentLanguage.current()));
        }
        return ResponseEntity.ok(localizer.movies(
                movieSearchService.searchByGenres(emotionGenreService.getGenresForEmotion(emotion)), ContentLanguage.current()));
    }

    /**
     * Get movies matching multiple emotions.
     * Collects all mapped genres from all emotions, deduplicates, and searches.
     * "nostalgic" is handled specially — its results are merged in.
     *
     * @param emotions List of emotion names.
     * @param page     The page number.
     * @param size     The number of results per page.
     * @return Paginated search results matching the emotions.
     */
    @GetMapping("/by-emotions")
    public ResponseEntity<SearchPageResponse> getMoviesByEmotions(
            @RequestParam("emotions") @Size(max = InputBounds.MAX_FILTER_VALUES) List<@Size(max = InputBounds.MAX_FILTER_VALUE) String> emotions,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) @Max(InputBounds.MAX_PAGE) int page,
            @RequestParam(value = "size", defaultValue = "20") @Min(1) @Max(InputBounds.MAX_PAGE_SIZE) int size) {
        return ResponseEntity
                .ok(localizer.page(movieSearchService.filterMoviesAndEmotions(null, emotions, emotionGenreService, page,
                        size, false), ContentLanguage.current()));
    }

    /**
     * Filter movies combining genres and emotions (F-10: and/or a content type: all, movie or series).
     *
     * @param genres   Optional list of genres.
     * @param emotions Optional list of emotions.
     * @param page     The page number.
     * @param size     The number of results per page.
     * @param awarded  Boolean flag to filter only awarded movies.
     * @return Paginated search results matching the filters.
     */
    @GetMapping("/filter")
    public ResponseEntity<SearchPageResponse> filterMovies(
            @RequestParam(value = "genres", required = false) @Size(max = InputBounds.MAX_FILTER_VALUES) List<@Size(max = InputBounds.MAX_FILTER_VALUE) String> genres,
            @RequestParam(value = "emotions", required = false) @Size(max = InputBounds.MAX_FILTER_VALUES) List<@Size(max = InputBounds.MAX_FILTER_VALUE) String> emotions,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) @Max(InputBounds.MAX_PAGE) int page,
            @RequestParam(value = "size", defaultValue = "15") @Min(1) @Max(InputBounds.MAX_PAGE_SIZE) int size,
            @RequestParam(value = "awarded", defaultValue = "false") boolean awarded,
            @RequestParam(value = "type", required = false) @Size(max = 10) String type) {
        return ResponseEntity.ok(localizer.page(
                movieSearchService.filterMoviesAndEmotions(genres, emotions, emotionGenreService, page, size, awarded,
                        ContentType.parse(type, ContentType.ALL)),
                ContentLanguage.current()));
    }

    /**
     * Get detailed information about a specific movie.
     *
     * @param imdbId The IMDb ID of the movie.
     * @return Detailed movie object.
     */
    @GetMapping("/{imdbId}")
    public ResponseEntity<Object> getMovieDetails(@PathVariable("imdbId") @Size(max = InputBounds.MAX_IMDB_ID) String imdbId) {
        Object details = movieSearchService.getMovieDetails(imdbId, omdbService);
        // F-10: a series gets its seasons, status and networks from TMDB the first time it is opened.
        return ResponseEntity.ok(details instanceof Movie movie
                ? localizer.details(seriesService.withSeriesData(movie), ContentLanguage.current()) : details);
    }

    /**
     * A working poster for a film whose stored one is missing or does not load ({@code null} when there is none).
     *
     * @param imdbId The IMDb ID of the movie.
     */
    @GetMapping("/{imdbId}/poster")
    public ResponseEntity<Map<String, String>> getPoster(
            @PathVariable("imdbId") @Size(max = InputBounds.MAX_IMDB_ID) String imdbId) {
        return ResponseEntity.ok(Collections.singletonMap("poster", posterService.find(imdbId).orElse(null)));
    }

    /**
     * Surprise Me for the caller alone (the pre-F-14 endpoint, kept for clients that still call it). New clients use
     * {@code POST /api/v1/surprise}, which adds both tastes, quick constraints and the reasons.
     *
     * @return one film picked for the caller's taste, 404 when none fits.
     */
    @GetMapping("/random")
    public ResponseEntity<Movie> getRandomMovie(@AuthenticationPrincipal User user) {
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(localizer.movie(surpriseService.forUser(user, null).movie(), ContentLanguage.current()));
    }

    /**
     * Batch fetch ratings from Elasticsearch cache for a list of IMDb IDs.
     *
     * @param body Map containing a list of IMDb IDs.
     * @return Map of IMDb IDs to their corresponding ratings.
     */
    @PostMapping("/batch-ratings")
    public ResponseEntity<Map<String, Double>> batchRatings(@RequestBody Map<String, List<String>> body) {
        List<String> ids = body.getOrDefault("ids", List.of());
        if (ids == null) {
            ids = List.of();
        }
        if (ids.size() > InputBounds.MAX_BATCH_IDS) {
            throw new BadRequestException("ids may contain at most " + InputBounds.MAX_BATCH_IDS + " entries");
        }
        if (ids.stream().anyMatch(id -> id == null || id.length() > InputBounds.MAX_IMDB_ID)) {
            throw new BadRequestException("ids must be IMDb IDs");
        }
        return ResponseEntity.ok(movieSearchService.getBatchRatings(Map.of("ids", ids)));
    }

    /**
     * Get AI-powered personalized movie recommendations for the logged-in user.
     *
     * @param user The authenticated user requesting recommendations.
     * @return The personalized recommendation response.
     */
    @GetMapping("/recommendations")
    public ResponseEntity<RecommendationResponse> getRecommendations(
            @AuthenticationPrincipal User user) {
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return aiRecommendationService.map(service -> {
            try {
                return ResponseEntity.ok(localizer.recommendations(service.getRecommendations(user),
                        ContentLanguage.current()));
            } catch (Exception e) {
                log.error("Recommendations failed for user {}", user.getId(), e);
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).<RecommendationResponse>build();
            }
        }).orElseGet(() -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build());
    }
}
