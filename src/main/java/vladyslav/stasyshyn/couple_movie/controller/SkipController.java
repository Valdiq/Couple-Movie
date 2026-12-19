package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;

/**
 * F-09: the caller's own skip history: "Not for me" (and its undo) on recommendation cards, and the Profile panel
 * "What you've taught us" (counts, how long a skipped film stays hidden, reset). Only ever the caller's own data.
 */
@RestController
@RequestMapping("/api/v1/skips")
@RequiredArgsConstructor
public class SkipController {

    private final SkipService skips;

    @GetMapping
    public ResponseEntity<SkipService.Summary> summary(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(skips.summary(signedIn(user)));
    }

    @PutMapping("/settings")
    public ResponseEntity<SkipService.Summary> settings(@AuthenticationPrincipal User user,
                                                        @RequestBody(required = false) SkipService.Settings body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(skips.updateSettings(signedIn(user), body));
    }

    /** Reset what you've taught us: deletes all of the caller's skips. */
    @DeleteMapping
    public ResponseEntity<SkipService.Summary> reset(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(skips.reset(signedIn(user)));
    }

    @PostMapping("/not-for-me/{imdbId}")
    public ResponseEntity<Void> notForMe(@AuthenticationPrincipal User user, @PathVariable("imdbId") String imdbId) {
        skips.notForMe(signedIn(user), imdbId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/not-for-me/{imdbId}")
    public ResponseEntity<Void> undoNotForMe(@AuthenticationPrincipal User user, @PathVariable("imdbId") String imdbId) {
        skips.undoNotForMe(signedIn(user), imdbId);
        return ResponseEntity.noContent().build();
    }

    private static User signedIn(User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return user;
    }
}
