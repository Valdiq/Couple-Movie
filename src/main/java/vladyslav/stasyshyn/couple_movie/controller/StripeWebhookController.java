package vladyslav.stasyshyn.couple_movie.controller;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.StripeObject;
import com.stripe.model.checkout.Session;
import com.stripe.model.Subscription;
import com.stripe.net.Webhook;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.safety.SafetyLog;
import vladyslav.stasyshyn.couple_movie.service.StripePaymentService;

import java.util.Objects;
import java.util.Optional;

@RestController
@RequestMapping("/api/webhook/stripe")
@RequiredArgsConstructor
@Slf4j
public class StripeWebhookController {

    private final UserRepository userRepository;
    private final StripePaymentService stripePaymentService;

    @PostMapping
    public ResponseEntity<String> handleStripeEvent(@RequestBody String payload,
                                                    @RequestHeader(value = "Stripe-Signature", required = false) String sigHeader) {
        if (!stripePaymentService.isConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("Payments are not configured");
        }
        if (sigHeader == null || sigHeader.isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Missing signature");
        }
        Event event;
        try {
            event = Webhook.constructEvent(payload, sigHeader, stripePaymentService.getWebhookSecret());
        } catch (SignatureVerificationException e) {
            log.error("Invalid signature", e);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Invalid signature");
        } catch (Exception e) {
            log.error("Failed to parse event", e);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Failed to parse event");
        }

        EventDataObjectDeserializer dataObjectDeserializer = event.getDataObjectDeserializer();
        StripeObject stripeObject = null;
        if (dataObjectDeserializer.getObject().isPresent()) {
            stripeObject = dataObjectDeserializer.getObject().get();
        } else {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Event data object missing");
        }

        try {
            switch (event.getType()) {
                case "checkout.session.completed": {
                    Session session = (Session) stripeObject;
                    String userIdStr = session.getMetadata().get("userId");
                    if (userIdStr != null) {
                        Long userId = Long.parseLong(userIdStr);
                        Optional<User> userOpt = userRepository.findById(userId);
                        if (userOpt.isPresent()) {
                            User user = userOpt.get();
                            // Checkout allows only one; should a second one get through anyway, end it at once so
                            // it never renews, keep the first, and make the owner refund the payment.
                            if (!Objects.equals(user.getStripeSubscriptionId(), session.getSubscription())
                                    && stripePaymentService.isRunning(user.getStripeSubscriptionId())) {
                                stripePaymentService.cancelSubscriptionNow(session.getSubscription());
                                SafetyLog.duplicateSubscription(userId);
                                break;
                            }
                            user.setStripeCustomerId(session.getCustomer());
                            user.setStripeSubscriptionId(session.getSubscription());
                            // IMP-14: the one legacy Stripe price maps to Solo; per-plan prices arrive with IMP-18.
                            user.setSubscriptionPlan(SubscriptionPlan.SOLO);
                            userRepository.save(user);
                        }
                    }
                    break;
                }
                case "customer.subscription.deleted": {
                    Subscription subscription = (Subscription) stripeObject;
                    Optional<User> userOpt = userRepository.findByStripeSubscriptionId(subscription.getId());
                    if (userOpt.isPresent()) {
                        User user = userOpt.get();
                        user.setSubscriptionPlan(SubscriptionPlan.FREE);
                        user.setStripeSubscriptionId(null);
                        // IMP-14: groups are free to join, so a downgrade no longer removes anyone from a group.
                        userRepository.save(user);
                    }
                    break;
                }
                default:
                    log.info("Unhandled event type: {}", event.getType());
            }
        } catch (Exception e) {
            log.error("Error processing Stripe event", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Processing failed");
        }

        return ResponseEntity.ok("Success");
    }
}
