package vladyslav.stasyshyn.couple_movie.push;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * F-05: Web Push settings, bound from {@code app.push}. Push is on only when all three VAPID values are set
 * ({@code VAPID_PUBLIC_KEY}, {@code VAPID_PRIVATE_KEY}, {@code VAPID_SUBJECT}); otherwise every send is skipped and
 * subscribing answers 503 {@code PUSH_DISABLED}.
 *
 * @param publicKey     VAPID public key, base64url of the uncompressed P-256 point (65 bytes); browsers need it
 * @param privateKey    VAPID private key, base64url of the 32-byte P-256 scalar; a secret
 * @param subject       contact for push services, {@code mailto:} or {@code https:} URL
 * @param allowedHosts  push service hosts a subscription may point to; an entry starting with "." matches any
 *                      subdomain. This stops the server from being made to POST to arbitrary URLs (SSRF).
 * @param maxSubscriptionsPerUser browsers kept per user; the least recently used go first
 * @param ttl           how long a push service keeps an undelivered notification
 * @param sendTimeout   connect and response timeout of one send
 * @param async         send on a background thread after the commit (off in tests, so they are deterministic)
 */
@ConfigurationProperties(prefix = "app.push")
public record PushProperties(@DefaultValue("") String publicKey,
                             @DefaultValue("") String privateKey,
                             @DefaultValue("") String subject,
                             @DefaultValue({"fcm.googleapis.com", ".push.services.mozilla.com", ".notify.windows.com",
                                     "web.push.apple.com", ".push.apple.com"}) List<String> allowedHosts,
                             @DefaultValue("10") int maxSubscriptionsPerUser,
                             @DefaultValue("12h") Duration ttl,
                             @DefaultValue("10s") Duration sendTimeout,
                             @DefaultValue("true") boolean async) {

    public boolean enabled() {
        return !publicKey.isBlank() && !privateKey.isBlank() && !subject.isBlank();
    }

    /** True when the endpoint is an https URL on an allowed push service host, on the default port, without user info. */
    public boolean allowsEndpoint(String endpoint) {
        if (endpoint == null || endpoint.length() > 1024) {
            return false;
        }
        URI uri;
        try {
            uri = new URI(endpoint);
        } catch (Exception e) {
            return false;
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null || uri.getHost() == null
                || (uri.getPort() != -1 && uri.getPort() != 443)) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return allowedHosts.stream().map(h -> h.toLowerCase(Locale.ROOT).trim()).anyMatch(h ->
                h.startsWith(".") ? host.endsWith(h) && host.length() > h.length() : host.equals(h));
    }
}
