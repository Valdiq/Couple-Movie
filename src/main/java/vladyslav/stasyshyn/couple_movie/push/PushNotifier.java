package vladyslav.stasyshyn.couple_movie.push;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vladyslav.stasyshyn.couple_movie.push.PushRepository.SubscriptionRow;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * F-05: sends push notifications. Callers ask for one inside their transaction; it goes out only after that
 * transaction commits (a rolled-back match sends nothing), on a background thread so a slow push service never
 * delays a swipe. Nothing is sent when push is off, the user turned the category off, or they have no subscription.
 *
 * <p>The payload carries a type, the user's interface language and a few display values (a first name, a film
 * title); the service worker turns it into text. It is encrypted for the browser, so the push service cannot read it.
 * A subscription the push service reports as gone (404, 410) is deleted. There is no retry: a missed notification
 * is not worth a queue, and the app shows the same event when it is opened.
 */
@Service
public class PushNotifier {

    private static final Logger log = LoggerFactory.getLogger(PushNotifier.class);
    private static final int MAX_VALUE = 120;

    private final PushRepository repo;
    private final PushGateway gateway;
    private final PushProperties props;
    private final ObjectMapper json;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    /** At most this many sends at a time per instance, so a burst cannot open hundreds of connections. */
    private final Semaphore inFlight = new Semaphore(16);

    public PushNotifier(PushRepository repo, PushGateway gateway, PushProperties props, ObjectMapper json) {
        this.repo = repo;
        this.gateway = gateway;
        this.props = props;
        this.json = json;
    }

    /**
     * Queues a notification for every browser of the user.
     *
     * @param params display values for the text (for example {@code name}, {@code title}); cut to 120 characters
     * @param path   the app page the notification opens, relative to the site (for example {@code /Swipe?session=..})
     * @param topic  a later notification with the same topic replaces an undelivered one
     */
    public void notify(long userId, PushCategory category, Map<String, String> params, String path, String topic) {
        if (!props.enabled()) {
            return;
        }
        Runnable task = () -> deliver(userId, category, params, path, topic);
        Runnable dispatch = props.async() ? () -> executor.execute(task) : task;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch.run();
                }
            });
        } else {
            dispatch.run();
        }
    }

    void deliver(long userId, PushCategory category, Map<String, String> params, String path, String topic) {
        try {
            if (!repo.preferences(userId).allows(category)) {
                return;
            }
            for (SubscriptionRow sub : repo.forUser(userId)) {
                send(sub, payload(category, sub.lang(), params, path), topic);
            }
        } catch (RuntimeException e) {
            log.warn("Push delivery failed for a {} notification: {}", category, e.toString());
        }
    }

    private void send(SubscriptionRow sub, byte[] payload, String topic) {
        try {
            inFlight.acquire();
            try {
                int status = gateway.send(new PushGateway.Target(sub.endpoint(), sub.p256dh(), sub.auth()), payload,
                        props.ttl(), topic);
                if (status == 404 || status == 410) {
                    repo.deleteById(sub.id());
                } else if (status >= 200 && status < 300) {
                    repo.markUsed(sub.id(), LocalDateTime.now(ZoneOffset.UTC));
                } else {
                    // The endpoint is a capability URL: log only the push service host.
                    log.warn("Push service {} answered {}", host(sub.endpoint()), status);
                }
            } finally {
                inFlight.release();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Push to {} failed: {}", host(sub.endpoint()), e.getClass().getSimpleName());
        }
    }

    private byte[] payload(PushCategory category, String lang, Map<String, String> params, String path) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", category.name());
        body.put("lang", lang);
        Map<String, String> values = new LinkedHashMap<>();
        if (params != null) {
            params.forEach((k, v) -> {
                if (v != null) {
                    values.put(k, v.length() > MAX_VALUE ? v.substring(0, MAX_VALUE) : v);
                }
            });
        }
        body.put("params", values);
        body.put("url", path == null || !path.startsWith("/") || path.startsWith("//") ? "/" : path);
        try {
            return json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String host(String endpoint) {
        try {
            return URI.create(endpoint).getHost();
        } catch (IllegalArgumentException e) {
            return "unknown";
        }
    }
}
