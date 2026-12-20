package vladyslav.stasyshyn.couple_movie.controller;

import com.stripe.exception.StripeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.account.AccountDataService;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ServiceUnavailableException;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.service.StripePaymentService;

import java.time.LocalDate;
import java.util.Map;

/** IMP-13 (P7.1): the caller's data export and self-serve account deletion. Only ever the caller's own account. */
@Slf4j
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class AccountController {

    private final AccountDataService accountData;
    private final StripePaymentService stripe;

    /** Everything stored about the caller, as a JSON file download. */
    @GetMapping("/export")
    public ResponseEntity<Map<String, Object>> export(@AuthenticationPrincipal User user) {
        Map<String, Object> body = accountData.export(signedIn(user));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"couple-movie-data-" + LocalDate.now() + ".json\"")
                .body(body);
    }

    /** Confirmation for deletion: the account's email, typed again. */
    public record DeleteRequest(String email) {
    }

    /**
     * Deletes the caller's account and all its data. The body must repeat the account email. A paid subscription is
     * cancelled first; if Stripe cannot be reached nothing is deleted.
     */
    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal User user,
                                       @RequestBody(required = false) DeleteRequest body) {
        User me = signedIn(user);
        if (body == null || body.email() == null || !body.email().trim().equalsIgnoreCase(me.getEmail())) {
            throw new BadRequestException("DELETE_CONFIRMATION_MISMATCH",
                    "Type your account email to confirm the deletion.");
        }
        try {
            stripe.cancelSubscriptionNow(me.getStripeSubscriptionId());
        } catch (StripeException e) {
            log.warn("Account {} deletion stopped: subscription cancel failed ({})", me.getId(), e.getCode());
            throw new ServiceUnavailableException("UPSTREAM_UNAVAILABLE",
                    "We couldn't cancel your subscription. Nothing was deleted; please try again later.");
        }
        accountData.delete(me);
        return ResponseEntity.noContent().build();
    }

    private static User signedIn(User user) {
        if (user == null) throw new UnauthorizedException("Sign in first.");
        return user;
    }
}
