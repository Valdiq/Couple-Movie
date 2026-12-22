package vladyslav.stasyshyn.couple_movie.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vladyslav.stasyshyn.couple_movie.liveswipe.GuestInviteService;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeHub;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeProperties;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeService;
import vladyslav.stasyshyn.couple_movie.translation.FilmJsonLocalizer;

/**
 * F-01: what a guest can do, and nothing else: read, swipe in and stream the one session their guest token belongs to.
 * The session comes from the token, never from the request, so a guest cannot address another session. Without a
 * valid {@code X-Guest-Token} every call is 401; an account token does not work here, and a guest token works nowhere
 * else (it is not a JWT).
 */
@RestController
@RequestMapping("/api/v1/guest/session")
public class GuestSessionController {

    private final GuestInviteService invites;
    private final LiveSwipeService live;
    private final LiveSwipeHub hub;
    private final LiveSwipeProperties props;
    private final FilmJsonLocalizer localizer;

    public GuestSessionController(GuestInviteService invites, LiveSwipeService live, LiveSwipeHub hub,
                                  LiveSwipeProperties props, FilmJsonLocalizer localizer) {
        this.invites = invites;
        this.live = live;
        this.hub = hub;
        this.props = props;
        this.localizer = localizer;
    }

    @GetMapping
    public LiveSwipeService.View get(@RequestHeader(value = InviteController.GUEST_HEADER, required = false) String token) {
        GuestInviteService.Guest g = invites.authenticate(token);
        return live.guestView(g.guestId(), g.sessionId());
    }

    @PostMapping("/swipes")
    public LiveSwipeService.SwipeResult swipe(@RequestHeader(value = InviteController.GUEST_HEADER, required = false) String token,
                                              @RequestBody(required = false) LiveSwipeService.SwipeRequest request) {
        GuestInviteService.Guest g = invites.authenticate(token);
        return live.guestSwipe(g.guestId(), g.sessionId(), request);
    }

    // No "produces": a refusal before the stream opens is problem+json.
    @GetMapping("/events")
    public SseEmitter events(@RequestHeader(value = InviteController.GUEST_HEADER, required = false) String token) {
        GuestInviteService.Guest g = invites.authenticate(token);
        return LiveSwipeController.stream(hub, props, localizer, g.sessionId(), live.guestStream(g.guestId(), g.sessionId()));
    }
}
