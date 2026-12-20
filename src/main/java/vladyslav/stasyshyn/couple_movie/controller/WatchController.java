package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.watch.WatchProviderService;

/**
 * F-03: where to watch. The film's providers are public (like the film details); with a signed-in caller their saved
 * country and services count. Settings and the provider list for picking services are the caller's own.
 */
@RestController
@RequiredArgsConstructor
public class WatchController {

    private final WatchProviderService watch;

    /** {@code country}: the browser's country, used when the caller saved none (then US). */
    @GetMapping("/api/v1/movies/{imdbId}/watch-providers")
    public ResponseEntity<WatchProviderService.FilmProviders> forFilm(
            @AuthenticationPrincipal User user, @PathVariable("imdbId") String imdbId,
            @RequestParam(value = "country", required = false) String country) {
        // Personal ("mine") when signed in, so never stored by shared caches.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(watch.forFilm(imdbId, user, country));
    }

    @GetMapping("/api/v1/watch/settings")
    public ResponseEntity<WatchProviderService.Settings> settings(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(watch.settings(signedIn(user)));
    }

    /** Body {@code {"country": "PL" | null, "services": [{"id": 8, "name": "Netflix", "logoUrl": "..."}]}}. */
    @PutMapping("/api/v1/watch/settings")
    public ResponseEntity<WatchProviderService.Settings> updateSettings(
            @AuthenticationPrincipal User user,
            @RequestBody(required = false) WatchProviderService.SettingsUpdate body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(watch.updateSettings(signedIn(user), body));
    }

    /** The services available in a country (for picking "my services") and the countries with data. */
    @GetMapping("/api/v1/watch/providers")
    public ResponseEntity<WatchProviderService.Catalog> catalog(
            @AuthenticationPrincipal User user, @RequestParam(value = "country", required = false) String country) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(watch.catalog(signedIn(user), country));
    }

    private static User signedIn(User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return user;
    }
}
