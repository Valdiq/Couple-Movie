package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties;
import vladyslav.stasyshyn.couple_movie.service.StripePaymentService;

/**
 * P4.4: the configured plan limits for the public pricing page, so the page shows exactly what
 * {@link vladyslav.stasyshyn.couple_movie.limits.EntitlementService} enforces. Public: the limits are not secret.
 */
@RestController
@RequestMapping("/api/v1/plans")
@RequiredArgsConstructor
public class PlansController {

    private final PlanLimitsProperties limits;
    private final StripePaymentService payments;

    /** @param paymentsOpen false while Stripe is not configured: the page then asks who wants a plan, and sells nothing */
    public record Plans(PlanLimitsProperties.Free free, PlanLimitsProperties.Solo solo, PlanLimitsProperties.Duo duo,
                        PlanLimitsProperties.Group group, int trialDays, int unlockDays, boolean paymentsOpen) {
    }

    @GetMapping
    public Plans plans() {
        return new Plans(limits.free(), limits.solo(), limits.duo(), limits.group(), limits.trialDays(),
                limits.unlockDays(), payments.isConfigured());
    }
}
