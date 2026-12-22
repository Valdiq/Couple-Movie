package vladyslav.stasyshyn.couple_movie.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeHub;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeProperties;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeService;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeService.Shared;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;
import vladyslav.stasyshyn.couple_movie.translation.FilmJsonLocalizer;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * F-02: live swipe sessions. Signed-in users only (security config); a session is visible only to the people who
 * joined it, everyone else gets 404. The event stream sends {@code state} events (the shared state: participants,
 * progress, matches, status) whenever anything changes, from any instance.
 */
@RestController
@RequestMapping("/api/v1/live-swipe/sessions")
public class LiveSwipeController {

    private final LiveSwipeService service;
    private final LiveSwipeHub hub;
    private final LiveSwipeProperties props;
    private final FilmJsonLocalizer localizer;

    public LiveSwipeController(LiveSwipeService service, LiveSwipeHub hub, LiveSwipeProperties props,
                               FilmJsonLocalizer localizer) {
        this.service = service;
        this.hub = hub;
        this.props = props;
        this.localizer = localizer;
    }

    @PostMapping
    public ResponseEntity<LiveSwipeService.View> start(@AuthenticationPrincipal User user,
                                                       @RequestBody(required = false) LiveSwipeService.StartRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.start(user, request));
    }

    /** Sessions the caller started or can join (the partner's, or one in the caller's groups). */
    @GetMapping("/open")
    public List<LiveSwipeService.Summary> open(@AuthenticationPrincipal User user) {
        return service.open(user);
    }

    @GetMapping("/{sessionId}")
    public LiveSwipeService.View get(@AuthenticationPrincipal User user, @PathVariable String sessionId) {
        return service.get(user, uuid(sessionId));
    }

    @PostMapping("/{sessionId}/join")
    public LiveSwipeService.View join(@AuthenticationPrincipal User user, @PathVariable String sessionId) {
        return service.join(user, uuid(sessionId));
    }

    @PostMapping("/{sessionId}/swipes")
    public LiveSwipeService.SwipeResult swipe(@AuthenticationPrincipal User user, @PathVariable String sessionId,
                                              @RequestBody(required = false) LiveSwipeService.SwipeRequest request) {
        return service.swipe(user, uuid(sessionId), request);
    }

    @PostMapping("/{sessionId}/end")
    public ResponseEntity<Void> end(@AuthenticationPrincipal User user, @PathVariable String sessionId) {
        service.end(user, uuid(sessionId));
        return ResponseEntity.noContent().build();
    }

    /** One tap: a match goes on the couple's shared list (its limit applies) or on the group's list. */
    @PostMapping("/{sessionId}/matches/{imdbId}/list")
    public Map<String, String> addMatchToList(@AuthenticationPrincipal User user, @PathVariable String sessionId,
                                              @PathVariable String imdbId) {
        return service.addMatchToList(user, uuid(sessionId), imdbId);
    }

    /** Server-Sent Events: a {@code state} event now, then one after every change; comments keep it open. */
    // No "produces": a refusal before the stream opens is problem+json.
    @GetMapping("/{sessionId}/events")
    public SseEmitter events(@AuthenticationPrincipal User user, @PathVariable String sessionId) {
        UUID id = uuid(sessionId);
        return stream(hub, props, localizer, id, service.openStream(user, id));
    }

    /** Opens the event stream of one session, starting with {@code first} (also used by the guest endpoints). */
    static SseEmitter stream(LiveSwipeHub hub, LiveSwipeProperties props, FilmJsonLocalizer localizer, UUID id,
                             Shared first) {
        // Later events are sent from other threads, which do not know the request's language.
        String language = ContentLanguage.current();
        SseEmitter emitter = new SseEmitter(props.streamTimeout().toMillis());
        LiveSwipeHub.Subscriber subscriber = new LiveSwipeHub.Subscriber() {
            @Override
            public boolean deliver(Shared state) {
                return send(emitter, SseEmitter.event().name("state").id(Long.toString(state.version()))
                        .data(localizer.localize(state, language), MediaType.APPLICATION_JSON));
            }

            @Override
            public boolean heartbeat() {
                return send(emitter, SseEmitter.event().comment("ping"));
            }
        };
        // Queue the first event on the request thread, before any other thread can send (see AiChatService):
        // Spring writes it, and the headers, when it initialises the emitter.
        subscriber.deliver(first);
        Runnable drop = () -> hub.unsubscribe(id, subscriber);
        emitter.onCompletion(drop);
        emitter.onTimeout(drop);
        emitter.onError(e -> drop.run());
        hub.subscribe(id, subscriber, first.version());
        return emitter;
    }

    private static boolean send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
            return true;
        } catch (IOException | IllegalStateException e) {
            try {
                emitter.completeWithError(e);
            } catch (RuntimeException ignored) {
                // Already completed.
            }
            return false;
        }
    }

    private static UUID uuid(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new ResourceNotFoundException("Live swipe session not found");
        }
    }
}
