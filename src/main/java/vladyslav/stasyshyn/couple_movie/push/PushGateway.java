package vladyslav.stasyshyn.couple_movie.push;

import java.time.Duration;

/** F-05: hands one encrypted notification to a browser's push service. Tests replace it with a fake. */
public interface PushGateway {

    /** A browser's push subscription: the push service URL and the browser's keys (base64url). */
    record Target(String endpoint, String p256dh, String auth) {
    }

    /**
     * Encrypts and sends the payload; returns the push service's HTTP status (201 = accepted, 404 or 410 = the
     * subscription is gone).
     *
     * @param topic replaces an undelivered notification with the same topic (at most 32 URL-safe characters)
     */
    int send(Target target, byte[] payload, Duration ttl, String topic) throws Exception;
}
