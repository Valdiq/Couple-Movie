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
import vladyslav.stasyshyn.couple_movie.service.StripePaymentService;
import vladyslav.stasyshyn.couple_movie.service.WatchGroupService;

import java.util.Optional;

@RestController
@RequestMapping("/api/webhook/stripe")
@RequiredArgsConstructor
@Slf4j
public class StripeWebhookController {

    private final UserRepository userRepository;
    private final WatchGroupService watchGroupService;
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
                            user.setStripeCustomerId(session.getCustomer());
                            user.setStripeSubscriptionId(session.getSubscription());
                            user.setSubscriptionPlan(SubscriptionPlan.PRO);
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
                        userRepository.save(user);
                        watchGroupService.handleUserDowngrade(user.getId());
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
