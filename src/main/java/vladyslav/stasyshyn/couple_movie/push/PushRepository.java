package vladyslav.stasyshyn.couple_movie.push;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/** F-05: push subscriptions and notification settings (V12). */
@Repository
public class PushRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public PushRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record SubscriptionRow(long id, long userId, String endpoint, String p256dh, String auth, String lang) {
    }

    /**
     * Which categories a user wants; everything is on until they change it. {@code emailMovieNights} (R-27): an email
     * to the other members when a movie night is planned, changed or cancelled.
     */
    public record Preferences(boolean liveMatch, boolean sessionJoined, boolean inviteAccepted, boolean partnerLinked,
                              boolean sealedRatings, boolean groupVotes, boolean movieNights,
                              boolean wrapped, boolean emailMovieNights) {
        public static final Preferences ALL_ON = new Preferences(true, true, true, true, true, true, true, true, true);

        public boolean allows(PushCategory category) {
            return switch (category) {
                case LIVE_MATCH -> liveMatch;
                case SESSION_JOINED -> sessionJoined;
                case INVITE_ACCEPTED -> inviteAccepted;
                case PARTNER_LINKED -> partnerLinked;
                case SEALED_RATING, RATINGS_REVEALED -> sealedRatings;
                case GROUP_VOTE_STARTED, GROUP_VOTE_REMINDER, GROUP_VOTE_RESULT -> groupVotes;
                case MOVIE_NIGHT_PLANNED, MOVIE_NIGHT_CHANGED, MOVIE_NIGHT_CANCELLED, MOVIE_NIGHT_DAY, MOVIE_NIGHT_HOUR,
                     MOVIE_NIGHT_AFTER -> movieNights;
                case WRAPPED_READY -> wrapped;
            };
        }
    }

    /**
     * Stores the browser's subscription for this user. The endpoint is unique per browser, so a browser that was
     * signed in as someone else moves to this user (atomic upsert, no find-then-insert race). Then only the most
     * recently used {@code max} subscriptions of the user are kept.
     */
    public void upsert(long userId, String endpoint, String p256dh, String auth, String lang, LocalDateTime now, int max) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("user", userId).addValue("endpoint", endpoint)
                .addValue("p256dh", p256dh).addValue("auth", auth).addValue("lang", lang).addValue("now", now)
                .addValue("max", max);
        jdbc.update("""
                INSERT INTO push_subscriptions (user_id, endpoint, p256dh, auth, lang, created_at, last_used_at)
                VALUES (:user, :endpoint, :p256dh, :auth, :lang, :now, :now)
                ON CONFLICT (endpoint) DO UPDATE SET user_id = EXCLUDED.user_id, p256dh = EXCLUDED.p256dh,
                    auth = EXCLUDED.auth, lang = EXCLUDED.lang, last_used_at = EXCLUDED.last_used_at
                """, p);
        jdbc.update("""
                DELETE FROM push_subscriptions WHERE user_id = :user AND id NOT IN (
                    SELECT id FROM push_subscriptions WHERE user_id = :user ORDER BY last_used_at DESC, id DESC LIMIT :max)
                """, p);
    }

    /** Removes the user's own subscription for this endpoint; someone else's is left alone. */
    public int delete(long userId, String endpoint) {
        return jdbc.update("DELETE FROM push_subscriptions WHERE user_id = :user AND endpoint = :endpoint",
                new MapSqlParameterSource("user", userId).addValue("endpoint", endpoint));
    }

    public void deleteById(long id) {
        jdbc.update("DELETE FROM push_subscriptions WHERE id = :id", new MapSqlParameterSource("id", id));
    }

    public void markUsed(long id, LocalDateTime now) {
        jdbc.update("UPDATE push_subscriptions SET last_used_at = :now WHERE id = :id",
                new MapSqlParameterSource("id", id).addValue("now", now));
    }

    public List<SubscriptionRow> forUser(long userId) {
        return jdbc.query("""
                SELECT id, user_id, endpoint, p256dh, auth, lang FROM push_subscriptions WHERE user_id = :user
                ORDER BY id
                """, new MapSqlParameterSource("user", userId), (rs, i) -> new SubscriptionRow(rs.getLong("id"),
                rs.getLong("user_id"), rs.getString("endpoint"), rs.getString("p256dh"), rs.getString("auth"),
                rs.getString("lang")));
    }

    public Preferences preferences(long userId) {
        return jdbc.query("""
                SELECT live_match, session_joined, invite_accepted, partner_linked, sealed_ratings, group_votes, movie_nights, wrapped,
                    email_movie_nights
                FROM push_preferences
                WHERE user_id = :user
                """, new MapSqlParameterSource("user", userId), (rs, i) -> new Preferences(rs.getBoolean(1),
                rs.getBoolean(2), rs.getBoolean(3), rs.getBoolean(4), rs.getBoolean(5), rs.getBoolean(6), rs.getBoolean(7),
                rs.getBoolean(8), rs.getBoolean(9)))
                .stream().findFirst().orElse(Preferences.ALL_ON);
    }

    public void savePreferences(long userId, Preferences prefs, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO push_preferences (user_id, live_match, session_joined, invite_accepted, partner_linked,
                    sealed_ratings, group_votes, movie_nights, wrapped, email_movie_nights, updated_at)
                VALUES (:user, :match, :joined, :invite, :partner, :sealed, :votes, :nights, :wrapped, :emailNights, :now)
                ON CONFLICT (user_id) DO UPDATE SET live_match = EXCLUDED.live_match,
                    session_joined = EXCLUDED.session_joined, invite_accepted = EXCLUDED.invite_accepted,
                    partner_linked = EXCLUDED.partner_linked, sealed_ratings = EXCLUDED.sealed_ratings,
                    group_votes = EXCLUDED.group_votes, movie_nights = EXCLUDED.movie_nights, wrapped = EXCLUDED.wrapped,
                    email_movie_nights = EXCLUDED.email_movie_nights, updated_at = EXCLUDED.updated_at
                """, new MapSqlParameterSource("user", userId).addValue("match", prefs.liveMatch())
                .addValue("joined", prefs.sessionJoined()).addValue("invite", prefs.inviteAccepted())
                .addValue("partner", prefs.partnerLinked()).addValue("sealed", prefs.sealedRatings()).addValue("votes", prefs.groupVotes())
                .addValue("nights", prefs.movieNights()).addValue("wrapped", prefs.wrapped())
                .addValue("emailNights", prefs.emailMovieNights()).addValue("now", now));
    }

    /** R-27: the interface language the user last used (for emails); other settings keep their value. */
    public void saveLanguage(long userId, String lang, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO push_preferences (user_id, lang, updated_at) VALUES (:user, :lang, :now)
                ON CONFLICT (user_id) DO UPDATE SET lang = EXCLUDED.lang, updated_at = EXCLUDED.updated_at
                WHERE push_preferences.lang IS DISTINCT FROM EXCLUDED.lang
                """, new MapSqlParameterSource("user", userId).addValue("lang", lang).addValue("now", now));
    }

    /** R-27: the language for an email: the one last used in the app, else the newest push subscription's, else null. */
    public String language(long userId) {
        return jdbc.queryForObject("""
                SELECT coalesce((SELECT lang FROM push_preferences WHERE user_id = :user),
                    (SELECT lang FROM push_subscriptions WHERE user_id = :user ORDER BY last_used_at DESC, id DESC LIMIT 1))
                """, new MapSqlParameterSource("user", userId), String.class);
    }
}
