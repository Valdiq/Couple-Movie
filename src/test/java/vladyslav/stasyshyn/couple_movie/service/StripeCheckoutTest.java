package vladyslav.stasyshyn.couple_movie.service;

import com.stripe.Stripe;
import com.stripe.net.Webhook;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import vladyslav.stasyshyn.couple_movie.controller.StripeWebhookController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Pressing "subscribe" several times gives one checkout, and never a second subscription. Stripe is a local stub. */
class StripeCheckoutTest {

    private final List<String> created = new CopyOnWriteArrayList<>();
    private final List<String> ended = new CopyOnWriteArrayList<>();
    private volatile String subscriptionStatus = "active";
    private volatile String openSession = "";
    private HttpServer server;
    private StripePaymentService service;
    private User user;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/checkout/sessions", exchange -> {
            String body;
            if (exchange.getRequestMethod().equals("POST")) {
                created.add(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
                openSession = session("cs_" + created.size(), "7", "price_1");
                body = openSession;
            } else {
                body = "{\"object\":\"list\",\"data\":[" + openSession + "]}";
            }
            reply(exchange, body);
        });
        server.createContext("/v1/subscriptions/", exchange -> {
            if (exchange.getRequestMethod().equals("DELETE")) {
                ended.add(exchange.getRequestURI().getPath());
            }
            reply(exchange, "{\"id\":\"" + exchange.getRequestURI().getPath().replace("/v1/subscriptions/", "") + "\",\"object\":\"subscription\",\"status\":\"" + subscriptionStatus + "\"}");
        });
        server.start();
        Stripe.overrideApiBase("http://127.0.0.1:" + server.getAddress().getPort());

        user = User.builder().id(7L).email("a@example.com").build();
        UserRepository users = mock(UserRepository.class);
        when(users.findByIdForUpdate(7L)).thenReturn(Optional.of(user));
        service = new StripePaymentService(users);
        ReflectionTestUtils.setField(service, "stripeApiKey", "test-key");
        ReflectionTestUtils.setField(service, "proPriceId", "price_1");
        ReflectionTestUtils.setField(service, "webhookSecret", "test-secret");
        ReflectionTestUtils.setField(service, "frontendUrl", "https://app.example");
        service.init();
    }

    @AfterEach
    void stop() {
        Stripe.overrideApiBase(Stripe.LIVE_API_BASE);
        Stripe.apiKey = null;
        server.stop(0);
    }

    private static String session(String id, String userId, String price) {
        return "{\"id\":\"" + id + "\",\"object\":\"checkout.session\",\"url\":\"https://pay.example/" + id
                + "\",\"metadata\":{\"userId\":\"" + userId + "\",\"priceId\":\"" + price + "\"}}";
    }

    private static void reply(com.sun.net.httpserver.HttpExchange exchange, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Test
    void fivePressesGiveOneCheckout() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(service.createCheckoutSession(user).get("sessionId")).isEqualTo("cs_1");
        }
        assertThat(created).hasSize(1).first().asString().startsWith("checkout-7-price_1-");
    }

    @Test
    void someoneElsesOrAnotherPlansOpenCheckoutIsNotReused() throws Exception {
        openSession = session("cs_other", "8", "price_1") + "," + session("cs_plan", "7", "price_2");
        assertThat(service.createCheckoutSession(user).get("sessionId")).isEqualTo("cs_1");
    }

    @Test
    void aRunningSubscriptionIsNotSoldAgainButAnEndedOneIs() throws Exception {
        user.setStripeSubscriptionId("sub_1");
        assertThatThrownBy(() -> service.createCheckoutSession(user)).isInstanceOf(ConflictException.class)
                .extracting("code").isEqualTo("ALREADY_SUBSCRIBED");
        assertThat(created).isEmpty();
        subscriptionStatus = "canceled";
        assertThat(service.createCheckoutSession(user).get("sessionId")).isEqualTo("cs_1");
    }

    @Test
    void aSecondPaidSubscriptionIsEndedAndTheFirstStays() throws Exception {
        user.setStripeSubscriptionId("sub_1");
        UserRepository users = mock(UserRepository.class);
        when(users.findById(7L)).thenReturn(Optional.of(user));
        StripeWebhookController webhook = new StripeWebhookController(users, service);

        assertThat(completed(webhook, "sub_2").getStatusCode().value()).isEqualTo(200);
        assertThat(ended).containsExactly("/v1/subscriptions/sub_2");
        assertThat(user.getStripeSubscriptionId()).isEqualTo("sub_1");

        // Stripe may deliver the same event twice: the kept one is never touched.
        completed(webhook, "sub_1");
        assertThat(ended).hasSize(1);

        subscriptionStatus = "canceled";
        completed(webhook, "sub_3");
        assertThat(user.getStripeSubscriptionId()).isEqualTo("sub_3");
        assertThat(ended).hasSize(1);
    }

    private static ResponseEntity<String> completed(StripeWebhookController webhook, String subscription) throws Exception {
        String payload = ("{\"id\":\"evt_1\",\"object\":\"event\",\"api_version\":\"" + Stripe.API_VERSION
                + "\",\"type\":\"checkout.session.completed\",\"data\":{\"object\":{\"id\":\"cs_1\",\"object\":\"checkout.session\","
                + "\"customer\":\"cus_1\",\"subscription\":\"" + subscription + "\",\"metadata\":{\"userId\":\"7\"}}}}");
        long now = System.currentTimeMillis() / 1000;
        return webhook.handleStripeEvent(payload,
                "t=" + now + ",v1=" + Webhook.Util.computeHmacSha256("test-secret", now + "." + payload));
    }
}
