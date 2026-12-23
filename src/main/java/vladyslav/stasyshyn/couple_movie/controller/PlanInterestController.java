package vladyslav.stasyshyn.couple_movie.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.interest.BillingPeriod;
import vladyslav.stasyshyn.couple_movie.interest.InterestSource;
import vladyslav.stasyshyn.couple_movie.interest.PlanInterestService;
import vladyslav.stasyshyn.couple_movie.interest.UsageEvents;
import vladyslav.stasyshyn.couple_movie.limits.Entitlements;
import vladyslav.stasyshyn.couple_movie.limits.PaidPlan;

/** Asking for a paid plan while payments are closed. Nothing here takes money. */
@RestController
@RequestMapping("/api/v1/plan-interest")
@RequiredArgsConstructor
public class PlanInterestController {

    private final PlanInterestService service;
    private final UsageEvents events;

    public record ViewRequest(InterestSource source) {
    }

    public record PressRequest(@NotNull PaidPlan plan, @NotNull BillingPeriod period, InterestSource source) {
    }

    public record NotifyRequest(@NotNull PaidPlan plan, boolean on) {
    }

    public record AnswerRequest(@NotNull PaidPlan plan, @Size(max = 500) String answer) {
    }

    public record UnlockRequest(@NotNull PaidPlan plan) {
    }

    /** The person saw the prices (the pricing page, or the offer shown at a free limit). */
    @PostMapping("/view")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void view(@AuthenticationPrincipal User user, @Valid @RequestBody ViewRequest request) {
        events.prices(user, request.source());
    }

    /** "I want this plan": counted, never charged. */
    @PostMapping("/press")
    public PlanInterestService.Interest press(@AuthenticationPrincipal User user, @Valid @RequestBody PressRequest request) {
        return service.press(user, request.plan(), request.period(), request.source());
    }

    /** Whether to email the account's address when paid plans open. */
    @PutMapping("/notify")
    public PlanInterestService.Interest emailMe(@AuthenticationPrincipal User user, @Valid @RequestBody NotifyRequest request) {
        return service.setNotify(user, request.plan(), request.on());
    }

    /** What the person would like to see in this plan. */
    @PutMapping("/answer")
    public PlanInterestService.Interest answer(@AuthenticationPrincipal User user, @Valid @RequestBody AnswerRequest request) {
        return service.setAnswer(user, request.plan(), request.answer());
    }

    /** Uses the plan free for a while: no card, once per account. 409 when it was used or the plan is already theirs. */
    @PostMapping("/unlock")
    public Entitlements unlock(@AuthenticationPrincipal User user, @Valid @RequestBody UnlockRequest request) {
        return service.unlock(user, request.plan());
    }
}
