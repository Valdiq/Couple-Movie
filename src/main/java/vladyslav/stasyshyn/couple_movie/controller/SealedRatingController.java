package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.sealed.SealedRatingService;

import java.util.Map;

/**
 * F-07: sealed post-film ratings for the couple's shared list (Duo) and a group's list (the host's Group plan).
 * Someone else's rating is never returned before the reveal.
 */
@RestController
@RequestMapping("/api/v1/sealed-ratings")
@RequiredArgsConstructor
public class SealedRatingController {

    private final SealedRatingService sealed;

    /** The couple's rounds; 404 NO_PARTNER without a mutually linked partner. */
    @GetMapping("/couple")
    public ResponseEntity<SealedRatingService.View> couple(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sealed.couple(signedIn(user)));
    }

    /** Body {@code {"rating": 0.5..5, "note": "optional, up to 140 characters"}}; the film must be on the shared list. */
    @PostMapping("/couple/{imdbId}")
    public ResponseEntity<SealedRatingService.RoundView> sealCouple(@AuthenticationPrincipal User user,
                                                                    @PathVariable("imdbId") String imdbId,
                                                                    @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sealed.sealCouple(signedIn(user), imdbId, body));
    }

    /** A group's rounds for one of its members; 404 for anyone else. */
    @GetMapping("/groups/{groupId}")
    public ResponseEntity<SealedRatingService.View> group(@AuthenticationPrincipal User user,
                                                          @PathVariable("groupId") long groupId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sealed.group(signedIn(user), groupId));
    }

    @PostMapping("/groups/{groupId}/{imdbId}")
    public ResponseEntity<SealedRatingService.RoundView> sealGroup(@AuthenticationPrincipal User user,
                                                                   @PathVariable("groupId") long groupId,
                                                                   @PathVariable("imdbId") String imdbId,
                                                                   @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(sealed.sealGroup(signedIn(user), groupId, imdbId, body));
    }

    private static User signedIn(User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return user;
    }
}
