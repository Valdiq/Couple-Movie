package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vladyslav.stasyshyn.couple_movie.dto.AddFavoriteResponse;
import vladyslav.stasyshyn.couple_movie.dto.FavoriteResponse;
import vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteRequest;
import vladyslav.stasyshyn.couple_movie.dto.UpdateFavoriteResponse;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.service.FavoritesService;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;
import vladyslav.stasyshyn.couple_movie.translation.MovieLocalizer;

import java.util.List;
import java.util.Map;

/**
 * Controller for managing user's personal favorite movies.
 */
@RestController
@RequestMapping("/api/v1/favorites")
@RequiredArgsConstructor
public class FavoritesController {

    private final FavoritesService favoritesService;
    private final MovieLocalizer localizer;

    /**
     * Get all favorite movies for the authenticated user.
     *
     * @param user The authenticated user.
     * @return List of favorite movies.
     */
    @GetMapping
    public ResponseEntity<List<FavoriteResponse>> getFavorites(@AuthenticationPrincipal User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(localizer.favorites(favoritesService.getFavorites(user), ContentLanguage.current()));
    }

    /**
     * Get a list of IMDb IDs for the user's favorite movies.
     *
     * @param user The authenticated user.
     * @return List of IMDb IDs.
     */
    @GetMapping("/ids")
    public ResponseEntity<List<String>> getFavoriteIds(@AuthenticationPrincipal User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(favoritesService.getFavoriteIds(user));
    }

    /**
     * Add a movie to the user's favorites.
     *
     * @param user    The authenticated user.
     * @param request The request containing movie details to add.
     * @return Response containing the added favorite details.
     */
    @PostMapping
    public ResponseEntity<AddFavoriteResponse> addFavorite(@AuthenticationPrincipal User user,
                                                           @RequestBody Map<String, String> request) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(favoritesService.addFavorite(user, request));
    }

    /**
     * Update the watched status or personal rating of a favorite movie.
     *
     * @param user    The authenticated user.
     * @param imdbId  The IMDb ID of the movie to update.
     * @param request The request containing the updated fields.
     * @return Response with the updated favorite details.
     */
    @PatchMapping("/{imdbId}")
    public ResponseEntity<UpdateFavoriteResponse> updateFavorite(@AuthenticationPrincipal User user,
                                                                 @PathVariable String imdbId,
                                                                 @RequestBody UpdateFavoriteRequest request) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok(favoritesService.updateFavorite(user, imdbId, request));
    }

    /**
     * Remove a movie from the user's favorites.
     *
     * @param user   The authenticated user.
     * @param imdbId The IMDb ID of the movie to remove.
     * @return Success message.
     */
    @DeleteMapping("/{imdbId}")
    public ResponseEntity<Map<String, Object>> removeFavorite(@AuthenticationPrincipal User user, @PathVariable String imdbId) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        favoritesService.removeFavorite(user, imdbId);
        return ResponseEntity.ok(Map.of("message", "Removed from favorites"));
    }

    /**
     * Check if a specific movie is in the user's favorites.
     *
     * @param user   The authenticated user.
     * @param imdbId The IMDb ID of the movie to check.
     * @return Map containing boolean indicating if the movie is a favorite.
     */
    @GetMapping("/check/{imdbId}")
    public ResponseEntity<Map<String, Object>> checkFavorite(@AuthenticationPrincipal User user, @PathVariable String imdbId) {
        if (user == null) {
            return ResponseEntity.ok(Map.of("is_favorite", false));
        }
        return ResponseEntity.ok(favoritesService.checkFavorite(user, imdbId));
    }
}
