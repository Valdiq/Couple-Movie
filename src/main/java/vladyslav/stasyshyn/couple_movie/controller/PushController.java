package vladyslav.stasyshyn.couple_movie.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.push.PushRepository;
import vladyslav.stasyshyn.couple_movie.push.PushService;

/**
 * F-05: push notifications for the signed-in user: whether push is on (and the VAPID public key), this browser's
 * subscription, and which notifications they want. Every call acts on the caller's own data only.
 */
@RestController
@RequestMapping("/api/v1/push")
public class PushController {

    private final PushService service;

    public PushController(PushService service) {
        this.service = service;
    }

    @GetMapping("/config")
    public PushService.Config config() {
        return service.config();
    }

    /** Saves this browser's subscription; 503 PUSH_DISABLED while the server has no VAPID keys. */
    @PostMapping("/subscribe")
    public ResponseEntity<Void> subscribe(@AuthenticationPrincipal User user,
                                          @RequestBody(required = false) PushService.SubscribeRequest request) {
        service.subscribe(user, request);
        return ResponseEntity.noContent().build();
    }

    /** Forgets this browser's subscription (sign-out, or notifications turned off). Idempotent. */
    @PostMapping("/unsubscribe")
    public ResponseEntity<Void> unsubscribe(@AuthenticationPrincipal User user,
                                            @RequestBody(required = false) PushService.UnsubscribeRequest request) {
        service.unsubscribe(user, request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/preferences")
    public PushRepository.Preferences preferences(@AuthenticationPrincipal User user) {
        return service.preferences(user);
    }

    @PutMapping("/preferences")
    public PushRepository.Preferences updatePreferences(@AuthenticationPrincipal User user,
                                                        @RequestBody(required = false) PushService.PreferencesUpdate update) {
        return service.updatePreferences(user, update);
    }

    /** R-27: the interface language the app is in, so emails about movie nights come in it. */
    @PutMapping("/language")
    public ResponseEntity<Void> language(@AuthenticationPrincipal User user,
                                         @RequestBody(required = false) PushService.LanguageUpdate update) {
        service.saveLanguage(user, update);
        return ResponseEntity.noContent().build();
    }
}
