package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.interest.UsageEvents;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.limits.Entitlements;

/** IMP-14: the caller's plan entitlements, for the frontend, and the in-app Duo trial. */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeController {

    private final EntitlementService entitlements;
    private final UsageEvents events;

    @GetMapping("/entitlements")
    public Entitlements entitlements(@AuthenticationPrincipal User user) {
        events.active(user); // the app loads this once on every start
        return entitlements.forUser(user);
    }

    /** Starts the 7-day Duo trial: no card, once per account. 409 when it was used or the user already has Duo. */
    @PostMapping("/trial")
    public Entitlements startTrial(@AuthenticationPrincipal User user) {
        return entitlements.startTrial(user);
    }
}
