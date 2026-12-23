package vladyslav.stasyshyn.couple_movie.liveswipe;

import com.zaxxer.hikari.HikariDataSource;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * F-02: fans session changes out to the event streams open on this instance. Cloud Run runs several instances and a
 * couple's two phones may land on different ones, so nothing here is the source of truth: a change is written to
 * Postgres, which sends {@code NOTIFY live_swipe, '<session id>'} on commit; every instance with open streams LISTENs on
 * one dedicated connection and pushes the session's fresh shared state to its local subscribers. Without streams there
 * is no connection: the database drops it when it goes to sleep, and reconnecting would wake it again at once.
 *
 * <p>Safety net: each instance also polls the version of the sessions it streams every
 * {@code app.live-swipe.poll-interval-ms}, so a lost connection, a missed notification or a database that cannot
 * LISTEN (a PgBouncer pooler) only delays an event instead of losing it. Clients ignore states older than the newest
 * they have, so a duplicate or reordered push is harmless.
 */
@Component
public class LiveSwipeHub implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(LiveSwipeHub.class);

    /** One open stream. Returning false means the client is gone and it is dropped. */
    public interface Subscriber {
        boolean deliver(LiveSwipeService.Shared state);

        boolean heartbeat();
    }

    private final LiveSwipeService service;
    private final LiveSwipeRepository repo;
    private final LiveSwipeProperties props;
    private final DataSource dataSource;
    private final Map<UUID, Set<Subscriber>> subscribers = new ConcurrentHashMap<>();
    /** Lowest version any local subscriber of a session is known to have; the poller pushes when the DB is ahead. */
    private final Map<UUID, Long> sentVersion = new ConcurrentHashMap<>();
    private final ExecutorService pushers = Executors.newVirtualThreadPerTaskExecutor();
    private final Object firstSubscriber = new Object();
    private volatile boolean running;
    private volatile boolean listening;
    private volatile Thread listener;

    public LiveSwipeHub(LiveSwipeService service, LiveSwipeRepository repo, LiveSwipeProperties props,
                        DataSource dataSource) {
        this.service = service;
        this.repo = repo;
        this.props = props;
        this.dataSource = dataSource;
    }

    public void subscribe(UUID sessionId, Subscriber subscriber, long version) {
        subscribers.computeIfAbsent(sessionId, k -> ConcurrentHashMap.newKeySet()).add(subscriber);
        sentVersion.merge(sessionId, version, Math::min);
        synchronized (firstSubscriber) {
            firstSubscriber.notifyAll();
        }
    }

    public void unsubscribe(UUID sessionId, Subscriber subscriber) {
        subscribers.computeIfPresent(sessionId, (k, set) -> {
            set.remove(subscriber);
            return set.isEmpty() ? null : set;
        });
        if (!subscribers.containsKey(sessionId)) {
            sentVersion.remove(sessionId);
        }
    }

    /** True while the LISTEN connection is up (instant events); false means events arrive by polling. */
    public boolean isListening() {
        return listening;
    }

    /** Loads the session's shared state once and sends it to every local subscriber. */
    void publish(UUID sessionId) {
        Set<Subscriber> set = subscribers.get(sessionId);
        if (set == null || set.isEmpty()) {
            return;
        }
        LiveSwipeService.Shared state;
        try {
            state = service.shared(sessionId).orElse(null);
        } catch (RuntimeException e) {
            log.warn("Live swipe: could not load session state: {}", e.getMessage());
            return;
        }
        if (state == null) {
            return;
        }
        sentVersion.computeIfPresent(sessionId, (k, v) -> Math.max(v, state.version()));
        for (Subscriber s : set) {
            if (!s.deliver(state)) {
                unsubscribe(sessionId, s);
            }
        }
    }

    /** Safety net for missed notifications: pushes sessions whose stored version moved past what was sent. */
    @Scheduled(fixedDelayString = "${app.live-swipe.poll-interval-ms:2000}")
    public void poll() {
        if (sentVersion.isEmpty()) {
            return;
        }
        try {
            repo.versions(sentVersion.keySet()).forEach((id, version) -> {
                Long sent = sentVersion.get(id);
                if (sent != null && version > sent) {
                    pushers.submit(() -> publish(id));
                }
            });
        } catch (RuntimeException e) {
            log.warn("Live swipe: poll failed: {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${app.live-swipe.heartbeat:15s}")
    public void heartbeat() {
        subscribers.forEach((id, set) -> set.forEach(s -> {
            if (!s.heartbeat()) {
                unsubscribe(id, s);
            }
        }));
    }

    // ------------------------------------------------------------------ LISTEN

    @Override
    public void start() {
        running = true;
        if (props.listen()) {
            listener = Thread.ofPlatform().daemon().name("live-swipe-listener").start(this::listenLoop);
        }
    }

    @Override
    public void stop() {
        running = false;
        Thread t = listener;
        if (t != null) {
            t.interrupt();
        }
        pushers.shutdownNow();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void listenLoop() {
        long backoff = 1000;
        boolean warned = false;
        while (running) {
            if (!awaitSubscriber()) {
                return;
            }
            try (Connection connection = openListenConnection()) {
                try (Statement st = connection.createStatement()) {
                    st.execute("LISTEN " + LiveSwipeRepository.CHANNEL);
                }
                PGConnection pg = connection.unwrap(PGConnection.class);
                listening = true;
                backoff = 1000;
                warned = false;
                while (running && !subscribers.isEmpty()) {
                    PGNotification[] notifications = pg.getNotifications(5000);
                    if (notifications == null) {
                        continue;
                    }
                    for (PGNotification n : notifications) {
                        UUID id = parse(n.getParameter());
                        if (id != null && subscribers.containsKey(id)) {
                            pushers.submit(() -> publish(id));
                        }
                    }
                }
                listening = false;
            } catch (SQLException | RuntimeException e) {
                listening = false;
                if (!running) {
                    return;
                }
                // Logged once per outage; polling keeps events flowing meanwhile.
                if (!warned) {
                    log.warn("Live swipe: LISTEN connection unavailable, falling back to polling: {}", e.getMessage());
                    warned = true;
                }
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
                backoff = Math.min(backoff * 2, 30_000);
            }
        }
        listening = false;
    }

    /** Waits until a stream is open here; false when the app is stopping. */
    private boolean awaitSubscriber() {
        synchronized (firstSubscriber) {
            while (running && subscribers.isEmpty()) {
                try {
                    firstSubscriber.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return running;
    }

    /**
     * A connection outside the pool, so a long-lived LISTEN never takes a pooled connection. Uses
     * {@code app.live-swipe.listen-url} when set (Neon: the direct host), else the pool's own URL and settings.
     */
    private Connection openListenConnection() throws SQLException {
        HikariDataSource hikari = dataSource.isWrapperFor(HikariDataSource.class)
                ? dataSource.unwrap(HikariDataSource.class) : null;
        if (hikari == null) {
            return dataSource.getConnection();
        }
        Properties info = new Properties();
        info.putAll(hikari.getDataSourceProperties());
        if (hikari.getUsername() != null) {
            info.setProperty("user", hikari.getUsername());
        }
        if (hikari.getPassword() != null) {
            info.setProperty("password", hikari.getPassword());
        }
        info.setProperty("ApplicationName", "couple-movie-live-swipe-listener");
        String url = props.listenUrl() == null || props.listenUrl().isBlank() ? hikari.getJdbcUrl() : props.listenUrl();
        return DriverManager.getConnection(url, info);
    }

    private static UUID parse(String payload) {
        try {
            return UUID.fromString(payload);
        } catch (IllegalArgumentException | NullPointerException e) {
            return null;
        }
    }
}
