package vladyslav.stasyshyn.couple_movie.push;

import nl.martijndwars.webpush.AbstractPushService;
import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.HttpRequest;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.Urgency;
import nl.martijndwars.webpush.Utils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.Security;
import java.time.Duration;

/**
 * F-05: the real push sender. The web-push library encrypts the payload (RFC 8291, aes128gcm) and signs the VAPID
 * header (RFC 8292); the request goes out through the JDK HttpClient with timeouts and no redirects. Endpoints were
 * checked against {@link PushProperties#allowedHosts()} when they were stored.
 */
@Component
public class WebPushGateway implements PushGateway {

    private final Vapid vapid;
    private final HttpClient http;
    private final Duration timeout;

    public WebPushGateway(PushProperties props) throws GeneralSecurityException {
        this.timeout = props.sendTimeout();
        if (!props.enabled()) {
            this.vapid = null;
            this.http = null;
            return;
        }
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        // Fails startup on a malformed or mismatched key pair instead of failing every send later.
        this.vapid = new Vapid(props.publicKey().trim(), props.privateKey().trim(), props.subject().trim());
        if (!Utils.verifyKeyPair(vapid.getPrivateKey(), vapid.getPublicKey())) {
            throw new IllegalStateException("VAPID_PUBLIC_KEY and VAPID_PRIVATE_KEY are not one key pair");
        }
        this.http = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public int send(Target target, byte[] payload, Duration ttl, String topic) throws Exception {
        if (vapid == null) {
            throw new IllegalStateException("Web Push is not configured");
        }
        Notification notification = Notification.builder()
                .endpoint(target.endpoint())
                .userPublicKey(target.p256dh())
                .userAuth(target.auth())
                .payload(payload)
                .ttl((int) Math.min(Integer.MAX_VALUE, ttl.toSeconds()))
                .urgency(Urgency.HIGH)
                .topic(topic)
                .build();
        HttpRequest prepared = vapid.prepare(notification);
        java.net.http.HttpRequest.Builder request = java.net.http.HttpRequest.newBuilder(URI.create(prepared.getUrl()))
                .timeout(timeout)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(prepared.getBody()));
        prepared.getHeaders().forEach(request::header);
        return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /** The library's request builder (encryption and VAPID) without its HTTP clients. */
    static final class Vapid extends AbstractPushService<Vapid> {
        Vapid(String publicKey, String privateKey, String subject) throws GeneralSecurityException {
            super(publicKey, privateKey, subject);
        }

        HttpRequest prepare(Notification notification) throws Exception {
            return prepareRequest(notification, Encoding.AES128GCM);
        }
    }
}
