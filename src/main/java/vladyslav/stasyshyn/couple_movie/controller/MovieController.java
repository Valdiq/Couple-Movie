package vladyslav.stasyshyn.couple_movie.controller;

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
import vladyslav.stasyshyn.couple_movie.service.*;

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
    private final Optional<AiMovieSearchService> aiMovieSearchService;
    private final Optional<AiChatService> aiChatService;
    private final Optional<AiRecommendationService> aiRecommendationService;

    /**
     * Search for movies by title using the external OMDb API.
     *
     * @param title The title of the movie to search for.
     * @return Search response containing a list of movies.
     */
    @GetMapping("/search")
    public ResponseEntity<OmdbSearchResponse> searchMovies(@RequestParam("title") String title) {
        return ResponseEntity.ok(omdbService.searchMovies(title));
    }

    /**
     * Search for ALL movies matching a title (multi-page OMDb fetch).
     *
     * @param title The title of the movie to search for.
     * @return Search response containing all found movies.
     */
    @GetMapping("/search-all")
    public ResponseEntity<OmdbSearchResponse> searchAllMovies(@RequestParam("title") String title) {
        return ResponseEntity.ok(omdbService.searchAllMovies(title));
    }

    /**
     * Get live trending movies/series from TMDB, populated via OMDb cache/DB.
     *
     * @return List of trending movies.
     */
    @GetMapping("/trending")
    public ResponseEntity<List<Movie>> getTrending() {
        return ResponseEntity.ok(tmdbService.getTrending());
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
            @RequestParam("query") String query,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(movieSearchService.searchMovies(query, page, size));
    }

    /**
     * Autocomplete suggestions using Elasticsearch for cached movies.
     *
     * @param query The partial search query string.
     * @param limit The maximum number of suggestions to return.
     * @return List of suggested movies.
     */
    @GetMapping("/autocomplete")
    public ResponseEntity<List<Movie>> autocomplete(@RequestParam("query") String query,
                                                    @RequestParam(value = "limit", defaultValue = "5") int limit) {
        return ResponseEntity.ok(movieSearchService.autocomplete(query, limit));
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
            @RequestParam("query") String query,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (aiMovieSearchService.isEmpty()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return ResponseEntity.ok(aiMovieSearchService.get().search(query, page, size, user));
    }

    /**
     * RAG Conversation with AI.
     *
     * @param user    The authenticated user initiating the chat.
     * @param payload Map containing the user's chat message.
     * @return Map containing the AI's response message.
     */
    @PostMapping("/chat")
    public ResponseEntity<Map<String, String>> chatWithAi(
            @AuthenticationPrincipal User user,
            @RequestBody Map<String, String> payload) {
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Please log in to use the AI Chat."));
        }
        return aiChatService.map(service -> service.processChatRequest(payload.get("message"), user))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(Map.of("response", "AI is currently disabled.")));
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
            @RequestParam("genres") List<String> genres,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(movieSearchService.searchByGenres(genres, page, size));
    }

    /**
     * Get movies matching an emotion.
     * "nostalgic" is special-cased: returns movies with rating > 9 and at least 10 years old.
     *
     * @param emotion The emotion name.
     * @return List of movies matching the mapped genres for the emotion.
     */
    @GetMapping("/by-emotion")
    public ResponseEntity<List<Movie>> getMoviesByEmotion(@RequestParam("emotion") String emotion) {
        if (emotion.equalsIgnoreCase("nostalgic")) {
            return ResponseEntity.ok(movieSearchService.searchNostalgic());
        }
        return ResponseEntity.ok(movieSearchService.searchByGenres(emotionGenreService.getGenresForEmotion(emotion)));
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
            @RequestParam("emotions") List<String> emotions,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return ResponseEntity
                .ok(movieSearchService.filterMoviesAndEmotions(null, emotions, emotionGenreService, page, size, false));
    }

    /**
     * Filter movies combining genres and emotions.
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
            @RequestParam(value = "genres", required = false) List<String> genres,
            @RequestParam(value = "emotions", required = false) List<String> emotions,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "15") int size,
            @RequestParam(value = "awarded", defaultValue = "false") boolean awarded) {
        return ResponseEntity.ok(
                movieSearchService.filterMoviesAndEmotions(genres, emotions, emotionGenreService, page, size, awarded));
    }

    /**
     * Get detailed information about a specific movie.
     *
     * @param imdbId The IMDb ID of the movie.
     * @return Detailed movie object.
     */
    @GetMapping("/{imdbId}")
    public ResponseEntity<Object> getMovieDetails(@PathVariable("imdbId") String imdbId) {
        return ResponseEntity.ok(movieSearchService.getMovieDetails(imdbId, omdbService));
    }

    /**
     * Get a random movie from the database (Surprise Me feature).
     *
     * @return A randomly selected movie.
     */
    @GetMapping("/random")
    public ResponseEntity<Movie> getRandomMovie(@AuthenticationPrincipal User user) {
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        var movie = movieSearchService.getRandomMovie(user);
        if (movie != null) {
            return ResponseEntity.ok(movie);
        }
        return ResponseEntity.notFound().build();
    }

    /**
     * Batch fetch ratings from Elasticsearch cache for a list of IMDb IDs.
     *
     * @param body Map containing a list of IMDb IDs.
     * @return Map of IMDb IDs to their corresponding ratings.
     */
    @PostMapping("/batch-ratings")
    public ResponseEntity<Map<String, Double>> batchRatings(@RequestBody Map<String, List<String>> body) {
        return ResponseEntity.ok(movieSearchService.getBatchRatings(body));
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
                return ResponseEntity.ok(service.getRecommendations(user));
            } catch (Exception e) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).<RecommendationResponse>build();
            }
        }).orElseGet(() -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build());
    }
}
