package vladyslav.stasyshyn.couple_movie.liveswipe;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * F-02: live swipe settings, bound from {@code app.live-swipe}. Plan limits (sessions a week, free deck size) stay in
 * {@code app.plan-limits}.
 *
 * @param deckSize        cards in a deck when the plan does not limit it
 * @param sessionTtl      a session ends on its own this long after it started
 * @param streamTimeout   one event stream stays open this long; the client then reconnects
 * @param heartbeat       a comment is sent this often so proxies keep an idle stream open
 * @param listen          LISTEN for NOTIFY on a dedicated connection (instant cross-instance events)
 * @param listenUrl       JDBC URL of that connection; empty = the datasource URL. On Neon use the direct (non-pooler)
 *                        host, because LISTEN does not work through PgBouncer; polling still covers it if it fails
 * @param pollIntervalMs  how often each instance checks the sessions it streams for missed changes
 * @param inviteTtl       F-01: an invite link works this long (never longer than the session it opens)
 * @param guestTtl        F-01: a guest token works this long; the guest is then deleted
 * @param maxGuestsPerSession F-01: guests one session takes (a second phone, a lost tab)
 * @param maxActiveInvites    F-01: unexpired, unrevoked invites one user may hold
 */
@ConfigurationProperties(prefix = "app.live-swipe")
public record LiveSwipeProperties(@DefaultValue("100") int deckSize,
                                  @DefaultValue("3h") Duration sessionTtl,
                                  @DefaultValue("30m") Duration streamTimeout,
                                  @DefaultValue("15s") Duration heartbeat,
                                  @DefaultValue("true") boolean listen,
                                  @DefaultValue("") String listenUrl,
                                  @DefaultValue("2000") long pollIntervalMs,
                                  @DefaultValue("7d") Duration inviteTtl,
                                  @DefaultValue("24h") Duration guestTtl,
                                  @DefaultValue("2") int maxGuestsPerSession,
                                  @DefaultValue("5") int maxActiveInvites) {
}
