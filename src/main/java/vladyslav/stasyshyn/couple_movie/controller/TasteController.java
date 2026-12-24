package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.taste.TasteProfile;
import vladyslav.stasyshyn.couple_movie.taste.TasteReport;
import vladyslav.stasyshyn.couple_movie.taste.TasteService;

/**
 * F-06: compatibility score (free) and taste insights (Duo for a couple, the host's Group plan for a group).
 */
@RestController
@RequestMapping("/api/v1/taste")
@RequiredArgsConstructor
public class TasteController {

    private final TasteService taste;

    /** The signed-in user's own taste, from their favourites; the full profile with Solo or Duo, else a preview. */
    @GetMapping("/me")
    public ResponseEntity<TasteProfile> me(@AuthenticationPrincipal User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(taste.profile(user));
    }

    /** The signed-in user and their linked partner; 404 NO_PARTNER without one. */
    @GetMapping("/couple")
    public ResponseEntity<TasteReport> couple(@AuthenticationPrincipal User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(taste.couple(user));
    }

    /** A group the signed-in user is a member of; 404 for anyone else. */
    @GetMapping("/groups/{groupId}")
    public ResponseEntity<TasteReport> group(@AuthenticationPrincipal User user, @PathVariable("groupId") long groupId) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(taste.group(user, groupId));
    }
}
