package vladyslav.stasyshyn.couple_movie.service;

import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.param.checkout.SessionCreateParams;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.entity.User;

import java.util.HashMap;
import java.util.Map;

@Service
public class StripePaymentService {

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

    public Map<String, String> createCheckoutSession(User user) throws StripeException {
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
                .build();

        Session session = Session.create(params);
        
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
