package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties;

/**
 * P4.4: the configured plan limits for the public pricing page, so the page shows exactly what
 * {@link vladyslav.stasyshyn.couple_movie.limits.EntitlementService} enforces. Public: the limits are not secret.
 */
@RestController
@RequestMapping("/api/v1/plans")
@RequiredArgsConstructor
public class PlansController {

    private final PlanLimitsProperties limits;

    @GetMapping
    public PlanLimitsProperties plans() {
        return limits;
    }
}
