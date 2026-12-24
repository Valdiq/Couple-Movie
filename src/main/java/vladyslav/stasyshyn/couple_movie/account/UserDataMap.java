package vladyslav.stasyshyn.couple_movie.account;

import java.util.List;

/**
 * IMP-13 (P7.1): every place a user's data lives, by table and column, with the SQL condition that finds the rows of
 * user {@code :id} ({@code :idText} is the id as text, {@code :email} the account email). Data export reads the rows
 * of the links marked {@code export}; account deletion must leave no row matching any link.
 * <p>
 * {@code AccountDataIntegrationTest} reads the database schema and fails when a table gains a column that points at a
 * user (a foreign key to {@code users}, or a user-like name) that is not listed here. Add it here, to the export and to
 * {@link AccountDataService#delete} in the same change.
 */
public final class UserDataMap {

    /** A user-linked column. {@code where} selects the user's rows; {@code export} puts them in the data export. */
    public record Link(String table, String column, String where, boolean export) {
        public String key() {
            return table + "." + column;
        }
    }

    /** Couple keys are "low:high" user ids. */
    static String coupleKey(String column) {
        return "(split_part(" + column + ", ':', 1) = :idText OR split_part(" + column + ", ':', 2) = :idText)";
    }

    /** Subject keys are "c:low:high" for a couple and "u:id" for a person (groups are "g:id" and go with their group). */
    static String coupleSubject(String column) {
        return "(" + column + " LIKE 'c:%' AND (split_part(" + column + ", ':', 2) = :idText OR split_part(" + column
                + ", ':', 3) = :idText) OR " + column + " = 'u:' || :idText)";
    }

    private static Link own(String table, String column) {
        return new Link(table, column, column + " = :id", true);
    }

    /** Columns whose values are secrets or derived vectors: never exported. */
    public static final List<String> REDACTED = List.of("password", "token", "token_hash", "p256dh", "auth", "embedding");

    public static final List<Link> LINKS = List.of(
            // Account and sign-in
            own("users", "id"),
            new Link("users", "partner_id", "partner_id = :id", false), // the partner's row: unlinked, not exported
            new Link("auth_tokens", "user_id", "user_id = :id", false), // one-time sign-in and reset tokens only
            // Couple
            new Link("couple_movies", "couple_key", coupleKey("couple_key"), true),
            new Link("couple_movies", "user1_id", "user1_id = :id", false),
            new Link("couple_movies", "user2_id", "user2_id = :id", false),
            new Link("couple_movies", "added_by_user_id", "added_by_user_id = :id", false),
            own("couple_requests", "sender_id"),
            new Link("couple_requests", "receiver_email", "receiver_email = lower(:email)", true),
            // Personal lists, imports, settings
            own("user_favorites", "user_id"),
            own("history_imports", "user_id"),
            own("skip_events", "user_id"),
            own("user_watch_services", "user_id"),
            own("push_subscriptions", "user_id"),
            own("push_preferences", "user_id"),
            // Groups
            own("watch_groups", "owner_id"),
            own("watch_group_members", "user_id"),
            own("watch_group_requests", "user_id"),
            own("watch_group_movies", "added_by_user_id"),
            own("watch_group_movie_ratings", "user_id"),
            own("group_votes", "started_by"),
            own("group_vote_ballots", "user_id"),
            // AI chat history and pending actions
            own("ai_conversations", "user_id"),
            new Link("ai_chat_messages", "conversation_id",
                    "conversation_id IN (SELECT id FROM ai_conversations WHERE user_id = :id)", true),
            own("ai_pending_actions", "user_id"),
            // Live swipe and guest invites
            own("live_swipe_sessions", "created_by"),
            own("live_swipe_sessions", "partner_id"),
            own("live_swipe_participants", "user_id"),
            new Link("live_swipe_swipes", "participant_id",
                    "participant_id IN (SELECT id FROM live_swipe_participants WHERE user_id = :id)", true),
            own("live_swipe_invites", "created_by"),
            // Taste, sealed ratings, nights, Wrapped
            new Link("taste_score_history", "user_low", "(user_low = :id OR user_high = :id)", true),
            new Link("taste_score_history", "user_high", "user_high = :id", false), // exported with user_low
            new Link("taste_score_history", "subject_key", coupleSubject("subject_key"), false),
            own("sealed_ratings", "user_id"),
            own("movie_nights", "created_by"),
            new Link("movie_nights", "couple_key", coupleKey("couple_key"), true),
            own("movie_night_rsvps", "user_id"),
            new Link("wrapped_notices", "subject_key", coupleSubject("subject_key"), true),
            // Interest in paid plans
            own("usage_events", "user_id"),
            new Link("usage_events", "partner_id", "partner_id = :id", false), // the partner's row: cleared, not exported
            own("plan_interest", "user_id"));

    private UserDataMap() {
    }
}
