package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.surprise.SurpriseService;

/**
 * F-14: Surprise Me. POST because every roll may count against the free daily allowance.
 */
@RestController
@RequestMapping("/api/v1/surprise")
@RequiredArgsConstructor
public class SurpriseController {

    private final SurpriseService surprise;

    /** For the caller alone ({@code who: ME}, the default) or with their linked partner ({@code who: COUPLE}). */
    @PostMapping
    public ResponseEntity<SurpriseService.Response> forUser(@AuthenticationPrincipal User user,
                                                            @RequestBody(required = false) SurpriseService.Request body) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(surprise.forUser(user, body));
    }

    /** For a group the caller is a member of; 404 for anyone else. */
    @PostMapping("/groups/{groupId}")
    public ResponseEntity<SurpriseService.Response> forGroup(@AuthenticationPrincipal User user,
                                                             @PathVariable("groupId") long groupId,
                                                             @RequestBody(required = false) SurpriseService.Request body) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(surprise.forGroup(user, groupId, body));
    }
}
