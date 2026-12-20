package vladyslav.stasyshyn.couple_movie.liveswipe;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * F-02: storage of live swipe sessions (V10). Plain SQL, all values bound. Every change goes through
 * {@link #touch(UUID)}, which bumps the version and sends NOTIFY; PostgreSQL delivers the NOTIFY only when the
 * transaction commits, so listeners never see a change before it is readable.
 */
@Repository
public class LiveSwipeRepository {

    static final String CHANNEL = "live_swipe";

    private final NamedParameterJdbcTemplate jdbc;

    public LiveSwipeRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record SessionRow(UUID id, String kind, long createdBy, Long partnerId, Long groupId, String status,
                             String filters, int cardCount, long version, LocalDateTime createdAt,
                             LocalDateTime expiresAt) {
        boolean open(LocalDateTime now) {
            return "ACTIVE".equals(status) && expiresAt.isAfter(now);
        }
    }

    /** A catalogue film or series (F-10: {@code type} and {@code seasons}) on a card or a match. */
    public record Film(String imdbId, String title, String year, String genre, String poster, String runtime,
                       Double imdbRating, String plot, String type, Integer seasons) {
    }

    /** @param userId null for a guest (F-01) */
    public record ParticipantRow(long id, Long userId, boolean guest, String name, String avatarUrl, int swiped,
                                 LocalDateTime joinedAt) {
    }

    public record MatchRow(Film film, LocalDateTime matchedAt) {
    }

    private static final RowMapper<SessionRow> SESSION = (rs, i) -> new SessionRow(
            rs.getObject("id", UUID.class), rs.getString("kind"), rs.getLong("created_by"),
            (Long) rs.getObject("partner_id"), (Long) rs.getObject("group_id"), rs.getString("status"),
            rs.getString("filters"), rs.getInt("card_count"), rs.getLong("version"),
            rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("expires_at").toLocalDateTime());

    private static final RowMapper<Film> FILM = (rs, i) -> new Film(rs.getString("imdb_id"), rs.getString("title"),
            rs.getString("year_val"), rs.getString("genre"), rs.getString("poster"), rs.getString("runtime"),
            (Double) rs.getObject("imdb_rating"), rs.getString("plot"), rs.getString("type"),
            (Integer) rs.getObject("seasons"));

    private static final String SESSION_COLUMNS = "id, kind, created_by, partner_id, group_id, status, filters, "
            + "card_count, version, created_at, expires_at";

    public void insertSession(SessionRow s) {
        jdbc.update("""
                INSERT INTO live_swipe_sessions (id, kind, created_by, partner_id, group_id, status, filters, card_count,
                                                 version, created_at, expires_at)
                VALUES (:id, :kind, :createdBy, :partnerId, :groupId, 'ACTIVE', :filters, :cards, 0, :createdAt, :expiresAt)
                """, new MapSqlParameterSource()
                .addValue("id", s.id()).addValue("kind", s.kind()).addValue("createdBy", s.createdBy())
                .addValue("partnerId", s.partnerId()).addValue("groupId", s.groupId())
                .addValue("filters", s.filters()).addValue("cards", s.cardCount())
                .addValue("createdAt", Timestamp.valueOf(s.createdAt()))
                .addValue("expiresAt", Timestamp.valueOf(s.expiresAt())));
    }

    public void insertCards(UUID sessionId, List<String> imdbIds) {
        jdbc.update("""
                INSERT INTO live_swipe_cards (session_id, position, imdb_id)
                SELECT :id, c.pos - 1, c.imdb_id FROM unnest(CAST(:ids AS text[])) WITH ORDINALITY AS c(imdb_id, pos)
                """, new MapSqlParameterSource("id", sessionId).addValue("ids", imdbIds.toArray(String[]::new)));
    }

    public Optional<SessionRow> find(UUID id) {
        return jdbc.query("SELECT " + SESSION_COLUMNS + " FROM live_swipe_sessions WHERE id = :id",
                new MapSqlParameterSource("id", id), SESSION).stream().findFirst();
    }

    /** Row lock: joins, swipes and the end of one session run one at a time, so a match is never missed. */
    public Optional<SessionRow> lock(UUID id) {
        return jdbc.query("SELECT " + SESSION_COLUMNS + " FROM live_swipe_sessions WHERE id = :id FOR UPDATE",
                new MapSqlParameterSource("id", id), SESSION).stream().findFirst();
    }

    /** Open sessions the user started, was invited to as the partner, or that run in one of the user's groups. */
    public List<SessionRow> openFor(long userId, Collection<Long> groupIds, LocalDateTime now) {
        return jdbc.query("SELECT " + SESSION_COLUMNS + """
                 FROM live_swipe_sessions
                WHERE status = 'ACTIVE' AND expires_at > :now
                  AND (created_by = :user OR partner_id = :user OR group_id = ANY(CAST(:groups AS bigint[]))
                       OR EXISTS (SELECT 1 FROM live_swipe_participants p
                                  WHERE p.session_id = live_swipe_sessions.id AND p.user_id = :user))
                ORDER BY created_at DESC
                LIMIT 20
                """, new MapSqlParameterSource("user", userId).addValue("now", Timestamp.valueOf(now))
                .addValue("groups", groupIds.toArray(Long[]::new)), SESSION);
    }

    /** Ends the open sessions of the same couple or group before a new one starts there. */
    public List<UUID> endOpenForTarget(Long partnerA, Long partnerB, Long groupId, LocalDateTime now) {
        return jdbc.queryForList("""
                UPDATE live_swipe_sessions SET status = 'ENDED', ended_at = :now, version = version + 1
                WHERE status = 'ACTIVE'
                  AND ((CAST(:group AS bigint) IS NOT NULL AND group_id = CAST(:group AS bigint))
                    OR (CAST(:a AS bigint) IS NOT NULL AND kind = 'COUPLE'
                        AND ((created_by = CAST(:a AS bigint) AND partner_id = CAST(:b AS bigint))
                          OR (created_by = CAST(:b AS bigint) AND partner_id = CAST(:a AS bigint)))))
                RETURNING id
                """, new MapSqlParameterSource("now", Timestamp.valueOf(now)).addValue("group", groupId)
                .addValue("a", partnerA).addValue("b", partnerB), UUID.class);
    }

    public void end(UUID id, LocalDateTime now) {
        jdbc.update("UPDATE live_swipe_sessions SET status = 'ENDED', ended_at = :now WHERE id = :id AND status = 'ACTIVE'",
                new MapSqlParameterSource("id", id).addValue("now", Timestamp.valueOf(now)));
    }

    /** Bumps the version and notifies every instance (delivered on commit). */
    public void touch(UUID id) {
        MapSqlParameterSource p = new MapSqlParameterSource("id", id).addValue("channel", CHANNEL)
                .addValue("payload", id.toString());
        jdbc.update("UPDATE live_swipe_sessions SET version = version + 1 WHERE id = :id", p);
        jdbc.queryForObject("SELECT pg_notify(:channel, :payload)::text", p, String.class);
    }

    public Map<UUID, Long> versions(Collection<UUID> ids) {
        Map<UUID, Long> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        jdbc.query("SELECT id, version FROM live_swipe_sessions WHERE id = ANY(CAST(:ids AS uuid[]))",
                new MapSqlParameterSource("ids", ids.toArray(UUID[]::new)),
                rs -> {
                    out.put(rs.getObject("id", UUID.class), rs.getLong("version"));
                });
        return out;
    }

    // ------------------------------------------------------------------ participants

    /** Adds the user once; returns true when this call added them. */
    public boolean addParticipant(UUID sessionId, long userId, LocalDateTime now) {
        return jdbc.update("""
                INSERT INTO live_swipe_participants (session_id, user_id, joined_at) VALUES (:id, :user, :now)
                ON CONFLICT (session_id, user_id) DO NOTHING
                """, new MapSqlParameterSource("id", sessionId).addValue("user", userId)
                .addValue("now", Timestamp.valueOf(now))) == 1;
    }

    public Optional<Long> participantId(UUID sessionId, long userId) {
        return jdbc.queryForList("SELECT id FROM live_swipe_participants WHERE session_id = :id AND user_id = :user",
                new MapSqlParameterSource("id", sessionId).addValue("user", userId), Long.class).stream().findFirst();
    }

    /** F-01: adds a guest participant and returns its id. */
    public long addGuestParticipant(UUID sessionId, long guestId, LocalDateTime now) {
        return jdbc.queryForObject("""
                INSERT INTO live_swipe_participants (session_id, guest_id, joined_at) VALUES (:id, :guest, :now)
                RETURNING id
                """, new MapSqlParameterSource("id", sessionId).addValue("guest", guestId)
                .addValue("now", Timestamp.valueOf(now)), Long.class);
    }

    public Optional<Long> guestParticipantId(long guestId) {
        return jdbc.queryForList("SELECT id FROM live_swipe_participants WHERE guest_id = :guest",
                new MapSqlParameterSource("guest", guestId), Long.class).stream().findFirst();
    }

    /**
     * F-01: the guest's participant row becomes the user's, swipes included. When the user already takes part in
     * the session, the guest's answers fill only the cards the user has not answered and the guest row goes.
     */
    public void moveGuestToUser(long guestParticipantId, UUID sessionId, long userId) {
        MapSqlParameterSource p = new MapSqlParameterSource("gp", guestParticipantId).addValue("id", sessionId)
                .addValue("user", userId);
        Optional<Long> existing = participantId(sessionId, userId);
        if (existing.isEmpty()) {
            jdbc.update("UPDATE live_swipe_participants SET user_id = :user, guest_id = NULL WHERE id = :gp", p);
            return;
        }
        jdbc.update("""
                INSERT INTO live_swipe_swipes (participant_id, session_id, imdb_id, liked, swiped_at)
                SELECT :mine, session_id, imdb_id, liked, swiped_at FROM live_swipe_swipes WHERE participant_id = :gp
                ON CONFLICT (participant_id, imdb_id) DO NOTHING
                """, p.addValue("mine", existing.get()));
        jdbc.update("DELETE FROM live_swipe_participants WHERE id = :gp", p);
    }

    public List<ParticipantRow> participants(UUID sessionId) {
        return jdbc.query("""
                SELECT p.id, p.user_id, p.guest_id, p.joined_at, u.first_name, u.username, u.avatar_url,
                       g.display_name,
                       (SELECT count(*) FROM live_swipe_swipes s WHERE s.participant_id = p.id) AS swiped
                FROM live_swipe_participants p
                LEFT JOIN users u ON u.id = p.user_id
                LEFT JOIN live_swipe_guests g ON g.id = p.guest_id
                WHERE p.session_id = :id
                ORDER BY p.joined_at, p.id
                """, new MapSqlParameterSource("id", sessionId), (rs, i) -> {
            boolean guest = rs.getObject("guest_id") != null;
            String first = rs.getString("first_name");
            String name = guest ? rs.getString("display_name")
                    : first != null && !first.isBlank() ? first : rs.getString("username");
            return new ParticipantRow(rs.getLong("id"), (Long) rs.getObject("user_id"), guest, name,
                    guest ? null : rs.getString("avatar_url"), rs.getInt("swiped"),
                    rs.getTimestamp("joined_at").toLocalDateTime());
        });
    }

    // ------------------------------------------------------------------ cards, swipes, matches

    /** The deck in order, with film details (a card whose film left the catalogue keeps its id and no details). */
    public List<Film> cards(UUID sessionId) {
        return jdbc.query("""
                SELECT c.imdb_id, m.title, m.year_val, m.genre, m.poster, m.runtime, m.imdb_rating, m.plot, m.type, m.seasons
                FROM live_swipe_cards c LEFT JOIN movies m ON m.imdb_id = c.imdb_id
                WHERE c.session_id = :id ORDER BY c.position
                """, new MapSqlParameterSource("id", sessionId), FILM);
    }

    public boolean isCard(UUID sessionId, String imdbId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM live_swipe_cards WHERE session_id = :id AND imdb_id = :imdb)",
                new MapSqlParameterSource("id", sessionId).addValue("imdb", imdbId), Boolean.class));
    }

    /** Records a swipe; the first answer for a card counts, a repeat returns false and changes nothing. */
    public boolean insertSwipe(long participantId, UUID sessionId, String imdbId, boolean liked, LocalDateTime now) {
        return jdbc.update("""
                INSERT INTO live_swipe_swipes (participant_id, session_id, imdb_id, liked, swiped_at)
                VALUES (:p, :id, :imdb, :liked, :now) ON CONFLICT (participant_id, imdb_id) DO NOTHING
                """, new MapSqlParameterSource("p", participantId).addValue("id", sessionId).addValue("imdb", imdbId)
                .addValue("liked", liked).addValue("now", Timestamp.valueOf(now))) == 1;
    }

    public Map<String, Boolean> swipesOf(long participantId) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        jdbc.query("SELECT imdb_id, liked FROM live_swipe_swipes WHERE participant_id = :p ORDER BY swiped_at",
                new MapSqlParameterSource("p", participantId),
                rs -> {
                    out.put(rs.getString("imdb_id"), rs.getBoolean("liked"));
                });
        return out;
    }

    /** True when at least two people joined and every one of them swiped right on the film. */
    public boolean likedByEveryone(UUID sessionId, String imdbId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT count(*) >= 2 AND bool_and(EXISTS (
                         SELECT 1 FROM live_swipe_swipes s
                         WHERE s.participant_id = p.id AND s.imdb_id = :imdb AND s.liked))
                FROM live_swipe_participants p WHERE p.session_id = :id
                """, new MapSqlParameterSource("id", sessionId).addValue("imdb", imdbId), Boolean.class));
    }

    public boolean insertMatch(UUID sessionId, String imdbId, LocalDateTime now) {
        return jdbc.update("""
                INSERT INTO live_swipe_matches (session_id, imdb_id, matched_at) VALUES (:id, :imdb, :now)
                ON CONFLICT DO NOTHING
                """, new MapSqlParameterSource("id", sessionId).addValue("imdb", imdbId)
                .addValue("now", Timestamp.valueOf(now))) == 1;
    }

    public boolean isMatch(UUID sessionId, String imdbId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM live_swipe_matches WHERE session_id = :id AND imdb_id = :imdb)",
                new MapSqlParameterSource("id", sessionId).addValue("imdb", imdbId), Boolean.class));
    }

    public List<MatchRow> matches(UUID sessionId) {
        return jdbc.query("""
                SELECT x.imdb_id, x.matched_at, m.title, m.year_val, m.genre, m.poster, m.runtime, m.imdb_rating, m.plot, m.type, m.seasons
                FROM live_swipe_matches x LEFT JOIN movies m ON m.imdb_id = x.imdb_id
                WHERE x.session_id = :id ORDER BY x.matched_at, x.imdb_id
                """, new MapSqlParameterSource("id", sessionId),
                (rs, i) -> new MatchRow(FILM.mapRow(rs, i), rs.getTimestamp("matched_at").toLocalDateTime()));
    }

    /** Data retention: sessions (with their cards, swipes and matches) are kept 30 days after they expire. */
    public int deleteExpiredBefore(LocalDateTime cutoff) {
        return jdbc.update("DELETE FROM live_swipe_sessions WHERE expires_at < :cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.valueOf(cutoff)));
    }
}
