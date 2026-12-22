package vladyslav.stasyshyn.couple_movie.push;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.ai.ReplyLanguage;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ServiceUnavailableException;
import vladyslav.stasyshyn.couple_movie.push.PushRepository.Preferences;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Locale;

/**
 * F-05: a user's push subscriptions (one per browser) and which notifications they want. Every call works only on
 * the caller's own rows; an endpoint of someone else is never revealed or removed.
 */
@Service
public class PushService {

    private final PushRepository repo;
    private final PushProperties props;

    public PushService(PushRepository repo, PushProperties props) {
        this.repo = repo;
        this.props = props;
    }

    /** What the browser needs to subscribe. publicKey is null while push is off. */
    public record Config(boolean enabled, String publicKey) {
    }

    /** The browser's PushSubscription.toJSON() plus the interface language. */
    public record SubscribeRequest(String endpoint, Keys keys, String lang) {
        public record Keys(String p256dh, String auth) {
        }
    }

    public record UnsubscribeRequest(String endpoint) {
    }

    /** Partial update: absent fields keep their value. */
    public record PreferencesUpdate(Boolean liveMatch, Boolean sessionJoined, Boolean inviteAccepted,
                                    Boolean partnerLinked, Boolean sealedRatings, Boolean groupVotes,
                                    Boolean movieNights, Boolean wrapped, Boolean emailMovieNights) {
    }

    /** R-27: the app's interface language, for emails. */
    public record LanguageUpdate(String lang) {
    }

    public Config config() {
        return props.enabled() ? new Config(true, props.publicKey().trim()) : new Config(false, null);
    }

    @Transactional
    public void subscribe(User user, SubscribeRequest request) {
        if (!props.enabled()) {
            throw new ServiceUnavailableException("PUSH_DISABLED", "Notifications are not available right now.");
        }
        if (request == null || request.endpoint() == null || request.keys() == null) {
            throw new BadRequestException("PUSH_SUBSCRIPTION_INVALID", "This browser's push subscription is not valid.");
        }
        String endpoint = request.endpoint().trim();
        if (!props.allowsEndpoint(endpoint)) {
            throw new BadRequestException("PUSH_SUBSCRIPTION_INVALID", "This browser's push subscription is not valid.");
        }
        String p256dh = key(request.keys().p256dh(), 65);
        String auth = key(request.keys().auth(), 16);
        if (p256dh == null || auth == null || Base64.getUrlDecoder().decode(p256dh)[0] != 0x04) {
            throw new BadRequestException("PUSH_SUBSCRIPTION_INVALID", "This browser's push subscription is not valid.");
        }
        repo.upsert(user.getId(), endpoint, p256dh, auth, language(request.lang()), now(),
                Math.max(1, props.maxSubscriptionsPerUser()));
    }

    /** Idempotent: an unknown endpoint, or someone else's, changes nothing. */
    @Transactional
    public void unsubscribe(User user, UnsubscribeRequest request) {
        if (request == null || request.endpoint() == null || request.endpoint().isBlank()
                || request.endpoint().length() > 1024) {
            throw new BadRequestException("PUSH_SUBSCRIPTION_INVALID", "This browser's push subscription is not valid.");
        }
        repo.delete(user.getId(), request.endpoint().trim());
    }

    @Transactional(readOnly = true)
    public Preferences preferences(User user) {
        return repo.preferences(user.getId());
    }

    @Transactional
    public Preferences updatePreferences(User user, PreferencesUpdate update) {
        if (update == null) {
            throw new BadRequestException("A body is required");
        }
        Preferences now = repo.preferences(user.getId());
        Preferences next = new Preferences(
                update.liveMatch() == null ? now.liveMatch() : update.liveMatch(),
                update.sessionJoined() == null ? now.sessionJoined() : update.sessionJoined(),
                update.inviteAccepted() == null ? now.inviteAccepted() : update.inviteAccepted(),
                update.partnerLinked() == null ? now.partnerLinked() : update.partnerLinked(),
                update.sealedRatings() == null ? now.sealedRatings() : update.sealedRatings(),
                update.groupVotes() == null ? now.groupVotes() : update.groupVotes(),
                update.movieNights() == null ? now.movieNights() : update.movieNights(),
                update.wrapped() == null ? now.wrapped() : update.wrapped(),
                update.emailMovieNights() == null ? now.emailMovieNights() : update.emailMovieNights());
        repo.savePreferences(user.getId(), next, now());
        return next;
    }

    /** R-27: remembers the interface language (a supported one, else English) so emails come in it. */
    @Transactional
    public void saveLanguage(User user, LanguageUpdate update) {
        if (update == null || update.lang() == null || update.lang().isBlank()) {
            throw new BadRequestException("A language is required");
        }
        repo.saveLanguage(user.getId(), language(update.lang()), now());
    }

    /** Canonical base64url without padding when the value decodes to exactly {@code bytes} bytes, else null. */
    static String key(String value, int bytes) {
        if (value == null || value.isBlank() || value.length() > 128) {
            return null;
        }
        try {
            String url = value.trim().replace('+', '-').replace('/', '_').replaceAll("=+$", "");
            byte[] raw = Base64.getUrlDecoder().decode(url);
            return raw.length == bytes ? Base64.getUrlEncoder().withoutPadding().encodeToString(raw) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** A supported interface language for a tag; English for anything else. */
    public static String language(String tag) {
        if (tag == null || tag.isBlank() || tag.length() > 35) {
            return ReplyLanguage.ENGLISH.tag();
        }
        return ReplyLanguage.of(Locale.forLanguageTag(tag.trim())).tag();
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
