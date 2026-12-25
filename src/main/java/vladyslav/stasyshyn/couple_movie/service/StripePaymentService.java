package vladyslav.stasyshyn.couple_movie.service;

import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.net.RequestOptions;
import com.stripe.model.checkout.Session;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionListParams;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import java.util.HashMap;
import java.util.Map;

@Service
public class StripePaymentService {

    private final UserRepository users;

    public StripePaymentService(UserRepository users) {
        this.users = users;
    }

    @Value("${stripe.api-key:}")
    private String stripeApiKey;

    @Value("${stripe.price-id:}")
    private String proPriceId;

    @Value("${stripe.webhook-secret:}")
    private String webhookSecret;

    @Value("${FRONTEND_URL:http://localhost:5173}")
    private String frontendUrl;

    @PostConstruct
    public void init() {
        if (isConfigured()) {
            Stripe.apiKey = stripeApiKey;
        }
    }

    /**
     * Payments are live only when the API key, price ID and webhook secret are all set.
     * Until then checkout, portal and webhook answer 503 and nothing can grant PRO.
     */
    public boolean isConfigured() {
        return hasText(stripeApiKey) && hasText(proPriceId) && hasText(webhookSecret);
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * IMP-13: ends a subscription at once, for account deletion. A subscription Stripe no longer knows counts as
     * cancelled. Does nothing while payments are not configured (no subscription can exist then).
     */
    public void cancelSubscriptionNow(String subscriptionId) throws StripeException {
        if (!isConfigured() || !hasText(subscriptionId)) {
            return;
        }
        try {
            com.stripe.model.Subscription.retrieve(subscriptionId).cancel();
        } catch (com.stripe.exception.InvalidRequestException e) {
            if (!"resource_missing".equals(e.getCode())) {
                throw e;
            }
        }
    }

    /** True while Stripe still bills the subscription; one it no longer knows is over. */
    public boolean isRunning(String subscriptionId) throws StripeException {
        if (!hasText(subscriptionId)) {
            return false;
        }
        try {
            String status = com.stripe.model.Subscription.retrieve(subscriptionId).getStatus();
            return !"canceled".equals(status) && !"incomplete_expired".equals(status);
        } catch (com.stripe.exception.InvalidRequestException e) {
            if ("resource_missing".equals(e.getCode())) {
                return false;
            }
            throw e;
        }
    }

    /**
     * One person can have one running subscription and one open checkout for a plan, however often or in how many tabs
     * the button is pressed: the row lock lets the requests through one by one, a running subscription is refused, and
     * a checkout that is still open is given back instead of a second one. The key covers a session that Stripe's list
     * doesn't show yet.
     */
    @Transactional(rollbackFor = StripeException.class)
    public Map<String, String> createCheckoutSession(User caller) throws StripeException {
        User user = users.findByIdForUpdate(caller.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (isRunning(user.getStripeSubscriptionId())) {
            throw new ConflictException("ALREADY_SUBSCRIBED", "You already have this plan. You can manage it in your profile.");
        }
        Session open = openCheckout(user);
        if (open != null) {
            return answer(open);
        }
        SessionCreateParams params = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.SUBSCRIPTION)
                .setCustomerEmail(user.getEmail())
                .setSuccessUrl(frontendUrl + "/pro/success?session_id={CHECKOUT_SESSION_ID}")
                .setCancelUrl(frontendUrl + "/pro/cancel")
                .addLineItem(
                        SessionCreateParams.LineItem.builder()
                                .setQuantity(1L)
                                .setPrice(proPriceId)
                                .build()
                )
                .putMetadata("userId", user.getId().toString())
                .putMetadata("priceId", proPriceId)
                .build();
        String key = "checkout-" + user.getId() + "-" + proPriceId + "-" + System.currentTimeMillis() / 60_000;
        return answer(Session.create(params, RequestOptions.builder().setIdempotencyKey(key).build()));
    }

    private Session openCheckout(User user) throws StripeException {
        SessionListParams params = SessionListParams.builder().setStatus(SessionListParams.Status.OPEN)
                .setCustomerDetails(SessionListParams.CustomerDetails.builder().setEmail(user.getEmail()).build())
                .build();
        for (Session session : Session.list(params).getData()) {
            Map<String, String> metadata = session.getMetadata();
            if (metadata != null && user.getId().toString().equals(metadata.get("userId"))
                    && proPriceId.equals(metadata.get("priceId"))) {
                return session;
            }
        }
        return null;
    }

    private static Map<String, String> answer(Session session) {
        Map<String, String> responseData = new HashMap<>();
        responseData.put("sessionId", session.getId());
        responseData.put("url", session.getUrl());
        return responseData;
    }

    public Map<String, String> createCustomerPortalSession(User user) throws StripeException {
        if (user.getStripeCustomerId() == null) {
            throw new ConflictException("You do not have an active subscription to manage.");
        }

        com.stripe.param.billingportal.SessionCreateParams params = com.stripe.param.billingportal.SessionCreateParams.builder()
                .setCustomer(user.getStripeCustomerId())
                .setReturnUrl(frontendUrl + "/settings")
                .build();

        com.stripe.model.billingportal.Session portalSession = com.stripe.model.billingportal.Session.create(params);

        Map<String, String> responseData = new HashMap<>();
        responseData.put("url", portalSession.getUrl());
        return responseData;
    }
}
