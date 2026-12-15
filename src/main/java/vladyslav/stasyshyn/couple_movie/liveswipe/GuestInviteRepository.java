package vladyslav.stasyshyn.couple_movie.liveswipe;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** F-01: invite links and guests (V11). Plain SQL, all values bound; tokens are looked up by their SHA-256 only. */
@Repository
public class GuestInviteRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public GuestInviteRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record InviteRow(long id, long createdBy, UUID sessionId, LocalDateTime createdAt,
                            LocalDateTime expiresAt, LocalDateTime revokedAt) {
        boolean valid(LocalDateTime now) {
            return revokedAt == null && expiresAt.isAfter(now);
        }
    }

    public record GuestRow(long id, long inviteId, UUID sessionId, String displayName, LocalDateTime expiresAt) {
    }

    public record InviteSummaryRow(long id, UUID sessionId, String kind, LocalDateTime createdAt,
                                   LocalDateTime expiresAt, int guests) {
    }

    private static final RowMapper<InviteRow> INVITE = (rs, i) -> new InviteRow(rs.getLong("id"),
            rs.getLong("created_by"), rs.getObject("session_id", UUID.class),
            rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("expires_at").toLocalDateTime(),
            rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toLocalDateTime());

    private static final RowMapper<GuestRow> GUEST = (rs, i) -> new GuestRow(rs.getLong("id"),
            rs.getLong("invite_id"), rs.getObject("session_id", UUID.class), rs.getString("display_name"),
            rs.getTimestamp("expires_at").toLocalDateTime());

    public long insertInvite(String tokenHash, long createdBy, UUID sessionId, LocalDateTime now,
                             LocalDateTime expiresAt) {
        return jdbc.queryForObject("""
                INSERT INTO live_swipe_invites (token_hash, created_by, session_id, created_at, expires_at)
                VALUES (:hash, :user, :session, :now, :expires) RETURNING id
                """, new MapSqlParameterSource("hash", tokenHash).addValue("user", createdBy)
                .addValue("session", sessionId).addValue("now", Timestamp.valueOf(now))
                .addValue("expires", Timestamp.valueOf(expiresAt)), Long.class);
    }

    public Optional<InviteRow> inviteByHash(String tokenHash) {
        return jdbc.query("SELECT * FROM live_swipe_invites WHERE token_hash = :hash",
                new MapSqlParameterSource("hash", tokenHash), INVITE).stream().findFirst();
    }

    public int countActive(long userId, LocalDateTime now) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM live_swipe_invites
                WHERE created_by = :user AND revoked_at IS NULL AND expires_at > :now
                """, new MapSqlParameterSource("user", userId).addValue("now", Timestamp.valueOf(now)), Integer.class);
    }

    public List<InviteSummaryRow> active(long userId, LocalDateTime now) {
        return jdbc.query("""
                SELECT i.id, i.session_id, s.kind, i.created_at, i.expires_at,
                       (SELECT count(*) FROM live_swipe_guests g WHERE g.invite_id = i.id AND g.expires_at > :now) AS guests
                FROM live_swipe_invites i JOIN live_swipe_sessions s ON s.id = i.session_id
                WHERE i.created_by = :user AND i.revoked_at IS NULL AND i.expires_at > :now
                ORDER BY i.created_at DESC
                """, new MapSqlParameterSource("user", userId).addValue("now", Timestamp.valueOf(now)),
                (rs, i) -> new InviteSummaryRow(rs.getLong("id"), rs.getObject("session_id", UUID.class),
                        rs.getString("kind"), rs.getTimestamp("created_at").toLocalDateTime(),
                        rs.getTimestamp("expires_at").toLocalDateTime(), rs.getInt("guests")));
    }

    /** The invite's session when the user owns the invite (revoked or not), else empty. */
    public Optional<UUID> revoke(long inviteId, long userId, LocalDateTime now) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", inviteId).addValue("user", userId)
                .addValue("now", Timestamp.valueOf(now));
        Optional<UUID> session = jdbc.queryForList(
                "SELECT session_id FROM live_swipe_invites WHERE id = :id AND created_by = :user", p, UUID.class)
                .stream().findFirst();
        if (session.isPresent()) {
            jdbc.update("UPDATE live_swipe_invites SET revoked_at = :now WHERE id = :id AND revoked_at IS NULL", p);
            // Their guests leave with the link: participant rows and swipes go by cascade.
            jdbc.update("DELETE FROM live_swipe_guests WHERE invite_id = :id", p);
        }
        return session;
    }

    // ------------------------------------------------------------------ guests

    public long insertGuest(long inviteId, UUID sessionId, String displayName, String tokenHash, LocalDateTime now,
                            LocalDateTime expiresAt) {
        return jdbc.queryForObject("""
                INSERT INTO live_swipe_guests (invite_id, session_id, display_name, token_hash, created_at, expires_at)
                VALUES (:invite, :session, :name, :hash, :now, :expires) RETURNING id
                """, new MapSqlParameterSource("invite", inviteId).addValue("session", sessionId)
                .addValue("name", displayName).addValue("hash", tokenHash).addValue("now", Timestamp.valueOf(now))
                .addValue("expires", Timestamp.valueOf(expiresAt)), Long.class);
    }

    /** A guest whose token has not expired. */
    public Optional<GuestRow> validGuestByHash(String tokenHash, LocalDateTime now) {
        return jdbc.query("SELECT * FROM live_swipe_guests WHERE token_hash = :hash AND expires_at > :now",
                new MapSqlParameterSource("hash", tokenHash).addValue("now", Timestamp.valueOf(now)), GUEST)
                .stream().findFirst();
    }

    public int countGuests(UUID sessionId) {
        return jdbc.queryForObject("SELECT count(*) FROM live_swipe_guests WHERE session_id = :id",
                new MapSqlParameterSource("id", sessionId), Integer.class);
    }

    public void deleteGuest(long guestId) {
        jdbc.update("DELETE FROM live_swipe_guests WHERE id = :id", new MapSqlParameterSource("id", guestId));
    }

    /** Deletes expired guests of one session (or of all when null) and returns the sessions that changed. */
    public List<UUID> deleteExpiredGuests(UUID sessionId, LocalDateTime now) {
        return jdbc.queryForList("""
                DELETE FROM live_swipe_guests
                WHERE expires_at <= :now AND (CAST(:session AS uuid) IS NULL OR session_id = CAST(:session AS uuid))
                RETURNING session_id
                """, new MapSqlParameterSource("now", Timestamp.valueOf(now)).addValue("session", sessionId),
                UUID.class).stream().distinct().toList();
    }

    /** Invites that ended (expired or revoked) before the cutoff. */
    public int deleteInvitesEndedBefore(LocalDateTime cutoff) {
        return jdbc.update("""
                DELETE FROM live_swipe_invites WHERE expires_at < :cutoff OR revoked_at < :cutoff
                """, new MapSqlParameterSource("cutoff", Timestamp.valueOf(cutoff)));
    }
}
