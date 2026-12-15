package vladyslav.stasyshyn.couple_movie.controller;

import com.stripe.exception.StripeException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ServiceUnavailableException;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.service.StripePaymentService;

import java.util.Map;

/** Stripe errors are mapped to a generic 503 by the global handler; their messages are never returned. */
@RestController
@RequestMapping("/api/v1/subscription")
@RequiredArgsConstructor
public class SubscriptionController {

    private final StripePaymentService stripePaymentService;

    @PostMapping("/checkout")
    public ResponseEntity<Map<String, String>> createCheckoutSession(@AuthenticationPrincipal User user)
            throws StripeException {
        requireReady(user);
        return ResponseEntity.ok(stripePaymentService.createCheckoutSession(user));
    }

    @PostMapping("/portal")
    public ResponseEntity<Map<String, String>> createPortalSession(@AuthenticationPrincipal User user)
            throws StripeException {
        requireReady(user);
        return ResponseEntity.ok(stripePaymentService.createCustomerPortalSession(user));
    }

    private void requireReady(User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        if (!stripePaymentService.isConfigured()) {
            throw new ServiceUnavailableException("PAYMENTS_UNAVAILABLE", "Payments are not available yet");
        }
    }
}
