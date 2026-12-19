package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.night.MovieNightService;
import vladyslav.stasyshyn.couple_movie.night.MovieNightService.NightView;
import vladyslav.stasyshyn.couple_movie.night.MovieNightService.PlanRequest;
import vladyslav.stasyshyn.couple_movie.night.MovieNightService.View;

/**
 * F-12: movie-night planner. A couple's nights are only for the two linked partners, a group's for its members (404
 * for anyone else). Planning and editing need Duo or the host's Group plan.
 */
@RestController
@RequestMapping("/api/v1/movie-nights")
@RequiredArgsConstructor
public class MovieNightController {

    private final MovieNightService nights;

    @GetMapping("/couple")
    public ResponseEntity<View> couple(@AuthenticationPrincipal User user) {
        return ok(nights.couple(signedIn(user)));
    }

    /** Body {@code {"localStart":"2026-12-24T20:00","timeZone":"Europe/Warsaw","imdbId":null,"repeatWeekly":false}}. */
    @PostMapping("/couple")
    public ResponseEntity<NightView> planCouple(@AuthenticationPrincipal User user,
                                                @RequestBody(required = false) PlanRequest body) {
        return created(nights.planCouple(signedIn(user), body));
    }

    @GetMapping("/groups/{groupId}")
    public ResponseEntity<View> group(@AuthenticationPrincipal User user, @PathVariable("groupId") long groupId) {
        return ok(nights.group(signedIn(user), groupId));
    }

    @PostMapping("/groups/{groupId}")
    public ResponseEntity<NightView> planGroup(@AuthenticationPrincipal User user, @PathVariable("groupId") long groupId,
                                               @RequestBody(required = false) PlanRequest body) {
        return created(nights.planGroup(signedIn(user), groupId, body));
    }

    @GetMapping("/{nightId}")
    public ResponseEntity<NightView> get(@AuthenticationPrincipal User user, @PathVariable("nightId") long nightId) {
        return ok(nights.get(signedIn(user), nightId));
    }

    /** The same body as planning; {@code imdbId} null means "decide on the night". */
    @PutMapping("/{nightId}")
    public ResponseEntity<NightView> update(@AuthenticationPrincipal User user, @PathVariable("nightId") long nightId,
                                            @RequestBody(required = false) PlanRequest body) {
        return ok(nights.update(signedIn(user), nightId, body));
    }

    /** Body {@code {"answer":"YES|MAYBE|NO"}}. */
    @PostMapping("/{nightId}/rsvp")
    public ResponseEntity<NightView> rsvp(@AuthenticationPrincipal User user, @PathVariable("nightId") long nightId,
                                          @RequestBody(required = false) MovieNightService.RsvpRequest body) {
        return ok(nights.rsvp(signedIn(user), nightId, body));
    }

    /** Body {@code {"voteId":12}}: the open group vote started for this night. */
    @PostMapping("/{nightId}/vote")
    public ResponseEntity<NightView> linkVote(@AuthenticationPrincipal User user, @PathVariable("nightId") long nightId,
                                              @RequestBody(required = false) MovieNightService.VoteLinkRequest body) {
        return ok(nights.linkVote(signedIn(user), nightId, body));
    }

    @PostMapping("/{nightId}/watched")
    public ResponseEntity<NightView> watched(@AuthenticationPrincipal User user, @PathVariable("nightId") long nightId) {
        return ok(nights.watched(signedIn(user), nightId));
    }

    @PostMapping("/{nightId}/skip")
    public ResponseEntity<NightView> skip(@AuthenticationPrincipal User user, @PathVariable("nightId") long nightId) {
        return ok(nights.skip(signedIn(user), nightId));
    }

    @PostMapping("/{nightId}/cancel")
    public ResponseEntity<NightView> cancel(@AuthenticationPrincipal User user, @PathVariable("nightId") long nightId) {
        return ok(nights.cancel(signedIn(user), nightId));
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static <T> ResponseEntity<T> created(T body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(body);
    }

    private static User signedIn(User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return user;
    }
}
