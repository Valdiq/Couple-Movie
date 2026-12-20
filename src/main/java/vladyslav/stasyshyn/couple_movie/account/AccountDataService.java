package vladyslav.stasyshyn.couple_movie.account;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.postgresql.util.PGobject;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.User;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * IMP-13 (P7.1): the GDPR rights on the caller's own account: a JSON export of everything stored about them
 * (Art. 15 and 20) and self-serve account deletion (Art. 17). {@link UserDataMap} lists where the data lives.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountDataService {

    static final int EXPORT_VERSION = 1;

    private final NamedParameterJdbcTemplate jdbc;
    private final CacheManager cacheManager;

    /** Every row linked to the user, per "table.column", secrets left out. Read-only, one consistent snapshot. */
    @Transactional(readOnly = true)
    public Map<String, Object> export(User user) {
        MapSqlParameterSource p = params(user);
        Map<String, Object> data = new LinkedHashMap<>();
        for (UserDataMap.Link link : UserDataMap.LINKS) {
            if (!link.export()) continue;
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT * FROM " + link.table() + " WHERE " + link.where(), p);
            rows.forEach(AccountDataService::clean);
            data.put(link.key(), rows);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("format", "couple-movie-export");
        out.put("version", EXPORT_VERSION);
        out.put("exportedAt", Instant.now().toString());
        out.put("note", "All data stored about your account. Shared lists include your partner's or group's entries "
                + "on them. Passwords, sign-in tokens and push keys are left out.");
        out.put("data", data);
        return out;
    }

    /**
     * Deletes the account and everything linked to it, in one transaction. Same rules as leaving by hand: a group the
     * user hosts is dissolved, in other groups their films and ratings go, the partner is unlinked and the couple's
     * shared list, nights and sealed ratings go with the couple. Group votes and nights the user started elsewhere
     * stay for the others without a creator ({@code ON DELETE SET NULL}).
     */
    @Transactional
    public void delete(User user) {
        MapSqlParameterSource p = params(user);
        jdbc.queryForList("SELECT id FROM users WHERE id = :id FOR UPDATE", p);

        List<Long> owned = jdbc.queryForList("SELECT id FROM watch_groups WHERE owner_id = :id", p, Long.class);
        List<Long> memberOf = jdbc.queryForList("SELECT group_id FROM watch_group_members WHERE user_id = :id", p, Long.class);
        if (!owned.isEmpty()) {
            p.addValue("owned", owned).addValue("ownedKeys", owned.stream().map(g -> "g:" + g).toList());
            jdbc.update("""
                    DELETE FROM watch_group_movie_ratings
                     WHERE group_movie_id IN (SELECT id FROM watch_group_movies WHERE group_id IN (:owned))""", p);
            jdbc.update("DELETE FROM watch_group_movies WHERE group_id IN (:owned)", p);
            jdbc.update("DELETE FROM watch_group_members WHERE group_id IN (:owned)", p);
            jdbc.update("DELETE FROM watch_group_requests WHERE group_id IN (:owned)", p);
            jdbc.update("DELETE FROM wrapped_notices WHERE subject_key IN (:ownedKeys)", p);
            jdbc.update("DELETE FROM watch_groups WHERE id IN (:owned)", p); // votes, nights, sessions cascade
        }
        jdbc.update("""
                DELETE FROM watch_group_movie_ratings
                 WHERE user_id = :id OR group_movie_id IN (SELECT id FROM watch_group_movies WHERE added_by_user_id = :id)""", p);
        jdbc.update("DELETE FROM watch_group_movies WHERE added_by_user_id = :id", p);
        jdbc.update("DELETE FROM watch_group_members WHERE user_id = :id", p);
        jdbc.update("DELETE FROM watch_group_requests WHERE user_id = :id", p);

        jdbc.update("UPDATE users SET partner_id = NULL WHERE partner_id = :id", p);
        jdbc.update("DELETE FROM couple_movies WHERE " + UserDataMap.coupleKey("couple_key")
                + " OR user1_id = :id OR user2_id = :id OR added_by_user_id = :id", p);
        jdbc.update("DELETE FROM movie_nights WHERE " + UserDataMap.coupleKey("couple_key"), p);
        jdbc.update("DELETE FROM wrapped_notices WHERE " + UserDataMap.coupleSubject("subject_key"), p);
        jdbc.update("DELETE FROM couple_requests WHERE sender_id = :id OR receiver_email = lower(:email)", p);

        jdbc.update("DELETE FROM user_favorites WHERE user_id = :id", p);
        jdbc.update("DELETE FROM auth_tokens WHERE user_id = :id", p);
        // Every other table references users ON DELETE CASCADE or SET NULL (UserDataMap lists them).
        jdbc.update("DELETE FROM users WHERE id = :id", p);

        evict("recommendations", user.getId());
        owned.forEach(g -> evict("groupRecommendations", g));
        memberOf.forEach(g -> evict("groupRecommendations", g));
        log.info("Account {} deleted on request", user.getId());
    }

    private void evict(String cacheName, Long key) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache != null) cache.evict(key);
    }

    private static MapSqlParameterSource params(User user) {
        return new MapSqlParameterSource("id", user.getId())
                .addValue("idText", String.valueOf(user.getId()))
                .addValue("email", user.getEmail());
    }

    private static void clean(Map<String, Object> row) {
        UserDataMap.REDACTED.forEach(row::remove);
        row.replaceAll((k, v) -> v instanceof PGobject pg ? pg.getValue() : v);
    }
}
