package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vladyslav.stasyshyn.couple_movie.dto.*;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.service.CoupleMovieService;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;
import vladyslav.stasyshyn.couple_movie.translation.MovieLocalizer;

import java.util.List;
import java.util.Map;

/**
 * Controller for managing movies shared between a couple.
 */
@RestController
@RequestMapping("/api/v1/couple/movies")
@RequiredArgsConstructor
public class CoupleMovieController {

    private final CoupleMovieService coupleMovieService;
    private final MovieLocalizer localizer;

    /**
     * Get all movies shared within the couple's space.
     *
     * @param user The authenticated user.
     * @return List of shared movies.
     */
    @GetMapping
    public ResponseEntity<List<CoupleMovieResponse>> getSharedMovies(@AuthenticationPrincipal User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(localizer.coupleMovies(coupleMovieService.getSharedMovies(user),
                ContentLanguage.current()));
    }

    /**
     * Get IMDb IDs of movies specifically added by the authenticated user to the couple's space.
     *
     * @param user The authenticated user.
     * @return List of IMDb IDs.
     */
    @GetMapping("/my-ids")
    public ResponseEntity<List<String>> getMyAddedMovieIds(@AuthenticationPrincipal User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(coupleMovieService.getMyAddedMovieIds(user));
    }

    /**
     * Add a movie to the shared couple's space.
     *
     * @param user The authenticated user.
     * @param body Payload containing movie details.
     * @return Added movie response.
     */
    @PostMapping
    public ResponseEntity<AddMovieResponse> addMovie(@AuthenticationPrincipal User user,
                                                     @RequestBody Map<String, Object> body) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(coupleMovieService.addMovie(user, body));
    }

    /**
     * Remove a movie from the shared couple's space.
     *
     * @param user   The authenticated user.
     * @param imdbId The IMDb ID of the movie to remove.
     * @return Success message.
     */
    @DeleteMapping("/{imdbId}")
    public ResponseEntity<Map<String, Object>> removeMovie(@AuthenticationPrincipal User user, @PathVariable String imdbId) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        coupleMovieService.removeMovie(user, imdbId);
        return ResponseEntity.ok(Map.of("message", "Removed from shared favorites"));
    }

    /**
     * Update the status (e.g., watched) of a shared movie.
     *
     * @param user   The authenticated user.
     * @param imdbId The IMDb ID of the movie to update.
     * @param body   Payload containing status updates.
     * @return Updated movie status response.
     */
    @PatchMapping("/{imdbId}")
    public ResponseEntity<UpdateMovieStatusResponse> updateStatus(@AuthenticationPrincipal User user,
                                                                  @PathVariable String imdbId, @RequestBody Map<String, Object> body) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(coupleMovieService.updateMovieStatus(user, imdbId, body));
    }

    /**
     * Submit a rating for a shared movie.
     *
     * @param user   The authenticated user.
     * @param imdbId The IMDb ID of the movie to rate.
     * @param body   Payload containing the rating value.
     * @return Rated movie response.
     */
    @PostMapping("/{imdbId}/rate")
    public ResponseEntity<RateMovieResponse> rateMovie(@AuthenticationPrincipal User user, @PathVariable String imdbId,
                                                       @RequestBody Map<String, Object> body) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(coupleMovieService.rateMovie(user, imdbId, body));
    }

    /**
     * Get statistics about the couple's shared movie watching habits.
     *
     * @param user The authenticated user.
     * @return Statistics response (e.g., total movies watched, favorite genres).
     */
    @GetMapping("/stats")
    public ResponseEntity<GetStatusResponse> getStats(@AuthenticationPrincipal User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(coupleMovieService.getStats(user));
    }

    /**
     * Check if a specific shared movie was added by the authenticated user.
     *
     * @param user   The authenticated user.
     * @param imdbId The IMDb ID of the movie.
     * @return Boolean indicating if it was added by the user.
     */
    @GetMapping("/check/{imdbId}")
    public ResponseEntity<Boolean> isAddedByUser(@AuthenticationPrincipal User user, @PathVariable String imdbId) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(coupleMovieService.isAddedByUser(user, imdbId));
    }
}
