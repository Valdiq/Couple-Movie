package vladyslav.stasyshyn.couple_movie.loadtest;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.config.JwtService;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * IMP-17: creates, signs in and removes the synthetic users of the staging load test. Exists only when
 * {@code app.loadtest.seed-enabled=true}, and refuses to start on a Cloud Run service whose name says production.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.loadtest.seed-enabled", havingValue = "true")
public class LoadTestSeedService {

    static final int FAVORITES_PER_USER = 8;
    static final int FILM_POOL_SIZE = 300;
    private static final int MIN_PASSWORD = 12;
    private static final int MAX_PASSWORD = 72; // BCrypt ignores anything longer

    public record SeedRequest(Integer users, Integer groups, Integer groupSize, String password) {
    }

    public record SeedResult(int users, int couples, int groups, int favorites) {
    }

    /** One signed-in load-test user: its number, partner number, and group (null when in none). */
    public record LoadTestUser(int n, long id, String token, Long partnerId, Long groupId, String groupKey) {
    }

    /** Tokens for every load-test user, plus films whose details are complete in our database (no OMDb call). */
    public record TokensResponse(List<LoadTestUser> users, List<String> films) {
    }

    public record CleanupResult(int users) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final LoadTestProperties properties;

    public LoadTestSeedService(NamedParameterJdbcTemplate jdbc, PasswordEncoder passwordEncoder, JwtService jwtService,
                               UserRepository userRepository, LoadTestProperties properties,
                               @Value("${K_SERVICE:}") String cloudRunService) {
        if (cloudRunService.toLowerCase(Locale.ROOT).contains("production")) {
            throw new IllegalStateException("LOADTEST_SEED_ENABLED must never be set on " + cloudRunService);
        }
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.properties = properties;
        log.warn("Load-test seeding is ON (app.loadtest.seed-enabled). Staging only; never in production.");
    }

    /**
     * Idempotent: creates or resets users 1..N (verified, role USER, Duo plan, the given password), links them as
     * couples (1+2, 3+4, ...), puts the first groups*groupSize users into groups whose hosts have a Group plan, and
     * gives each user a few rated favourites so recommendations and compatibility have data to work on.
     */
    @Transactional
    public SeedResult seed(SeedRequest request) {
        int count = request.users() == null ? 120 : request.users();
        int groups = request.groups() == null ? 4 : request.groups();
        int groupSize = request.groupSize() == null ? 6 : request.groupSize();
        String password = request.password();
        if (count < 2 || count > properties.maxUsers() || count % 2 != 0) {
            throw new BadRequestException("users must be an even number from 2 to " + properties.maxUsers());
        }
        if (groupSize < 2 || groupSize > 10 || groups < 0 || groups * groupSize > count) {
            throw new BadRequestException("groups * groupSize must fit in users, with groupSize 2 to 10");
        }
        if (password == null || password.length() < MIN_PASSWORD || password.length() > MAX_PASSWORD) {
            throw new BadRequestException("password must be " + MIN_PASSWORD + " to " + MAX_PASSWORD + " characters");
        }

        String hash = passwordEncoder.encode(password);
        List<Long> ids = new ArrayList<>(count);
        for (int n = 1; n <= count; n++) {
            ids.add(jdbc.queryForObject("""
                    insert into users (email, password, first_name, last_name, role, is_verified, subscription_plan,
                                       created_date)
                    values (:email, :hash, 'Load', :last, 'USER', true, 'DUO', now())
                    on conflict (email) do update set password = excluded.password, first_name = excluded.first_name,
                        last_name = excluded.last_name, role = 'USER', is_verified = true, subscription_plan = 'DUO',
                        google_id = null, group_plan_slots = null
                    returning id""",
                    new MapSqlParameterSource().addValue("email", LoadTestUsers.email(n)).addValue("hash", hash)
                            .addValue("last", String.format(Locale.ROOT, "Test %03d", n)), Long.class));
        }

        Map<String, Object> all = Map.of("ids", ids);
        jdbc.update("update users set partner_id = null where id in (:ids) or partner_id in (:ids)", all);
        for (int i = 0; i + 1 < ids.size(); i += 2) {
            link(ids.get(i), ids.get(i + 1));
            link(ids.get(i + 1), ids.get(i));
        }

        jdbc.update("delete from watch_group_members where user_id in (:ids)", all);
        for (int g = 0; g < groups; g++) {
            long host = ids.get(g * groupSize);
            jdbc.update("update users set group_plan_slots = :slots where id = :id",
                    Map.of("slots", Math.max(groupSize, 6), "id", host));
            long groupId = groupOf(host, "Load test group " + (g + 1));
            for (int m = 0; m < groupSize; m++) {
                jdbc.update("insert into watch_group_members (group_id, user_id, joined_at) values (:g, :u, now())",
                        Map.of("g", groupId, "u", ids.get(g * groupSize + m)));
            }
        }

        List<String> pool = filmPool();
        int favorites = 0;
        if (!pool.isEmpty()) {
            for (int i = 0; i < ids.size(); i++) {
                for (int j = 0; j < FAVORITES_PER_USER; j++) {
                    String film = pool.get((i * FAVORITES_PER_USER + j * 7) % pool.size());
                    favorites += jdbc.update("""
                            insert into user_favorites (user_id, imdb_id, title, genre, poster, year_val, user_rating,
                                                        watch_status, created_at)
                            select :u, imdb_id, left(title, 255), left(genre, 255), left(poster, 255), left(year_val, 255),
                                   :rating, 'WATCHED', now()
                            from movies where imdb_id = :film
                            on conflict (user_id, imdb_id) do nothing""",
                            Map.of("u", ids.get(i), "film", film, "rating", 2.0 + (i + j) % 4));
                }
            }
        }
        log.info("Load-test seed: {} users, {} groups", count, groups);
        return new SeedResult(count, count / 2, groups, favorites);
    }

    /** A fresh token for every load-test user, so the test does not hammer login (which is limited per IP). */
    @Transactional(readOnly = true)
    public TokensResponse tokens() {
        List<Long> ids = jdbc.queryForList("select id from users where email like :p order by email",
                Map.of("p", LoadTestUsers.EMAIL_LIKE), Long.class);
        Map<Long, long[]> memberships = new HashMap<>();
        Map<Long, String> groupKeys = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.query("""
                    select m.user_id, g.id, g.group_key from watch_group_members m join watch_groups g on g.id = m.group_id
                    where m.user_id in (:ids)""", Map.of("ids", ids), rs -> {
                memberships.put(rs.getLong(1), new long[]{rs.getLong(2)});
                groupKeys.put(rs.getLong(2), rs.getString(3));
            });
        }
        List<LoadTestUser> result = new ArrayList<>();
        for (User user : userRepository.findAllById(ids)) {
            if (!LoadTestUsers.isLoadTestEmail(user.getEmail()) || !user.isVerified()) {
                continue;
            }
            int n = Integer.parseInt(user.getEmail().substring("loadtest+".length(), user.getEmail().indexOf('@')));
            long[] group = memberships.get(user.getId());
            Long groupId = group == null ? null : group[0];
            result.add(new LoadTestUser(n, user.getId(), jwtService.generateToken(user), user.getPartnerId(), groupId,
                    groupId == null ? null : groupKeys.get(groupId)));
        }
        result.sort((a, b) -> Integer.compare(a.n(), b.n()));
        return new TokensResponse(result, filmPool());
    }

    /** Deletes every load-test user and everything they created. Real users are never touched. */
    @Transactional
    public CleanupResult cleanup() {
        List<Long> ids = jdbc.queryForList("select id from users where email like :p",
                Map.of("p", LoadTestUsers.EMAIL_LIKE), Long.class);
        if (ids.isEmpty()) {
            return new CleanupResult(0);
        }
        Map<String, Object> all = Map.of("ids", ids, "p", LoadTestUsers.EMAIL_LIKE);
        List<String> coupleKeys = jdbc.query("select id, partner_id from users where id in (:ids) and partner_id is not null",
                all, (rs, i) -> CoupleMovie.buildCoupleKey(rs.getLong(1), rs.getLong(2)));
        if (!coupleKeys.isEmpty()) {
            Map<String, Object> keys = Map.of("keys", coupleKeys, "ids", ids);
            jdbc.update("delete from movie_nights where couple_key in (:keys)", keys);
            jdbc.update("delete from couple_movies where couple_key in (:keys)", keys);
        }
        jdbc.update("delete from couple_movies where user1_id in (:ids) or user2_id in (:ids)", all);

        List<Long> groups = jdbc.queryForList("select id from watch_groups where owner_id in (:ids)", all, Long.class);
        if (!groups.isEmpty()) {
            Map<String, Object> g = Map.of("g", groups);
            jdbc.update("delete from watch_group_movie_ratings where group_movie_id in "
                    + "(select id from watch_group_movies where group_id in (:g))", g);
            jdbc.update("delete from watch_group_movies where group_id in (:g)", g);
            jdbc.update("delete from watch_group_requests where group_id in (:g)", g);
            jdbc.update("delete from watch_group_members where group_id in (:g)", g);
            jdbc.update("delete from watch_groups where id in (:g)", g); // cascades votes, nights, sessions, history
        }
        jdbc.update("delete from watch_group_movie_ratings where user_id in (:ids) or group_movie_id in "
                + "(select id from watch_group_movies where added_by_user_id in (:ids))", all);
        jdbc.update("delete from watch_group_movies where added_by_user_id in (:ids)", all);
        jdbc.update("delete from watch_group_requests where user_id in (:ids)", all);
        jdbc.update("delete from watch_group_members where user_id in (:ids)", all);
        jdbc.update("delete from user_favorites where user_id in (:ids)", all);
        jdbc.update("delete from auth_tokens where user_id in (:ids)", all);
        jdbc.update("delete from couple_requests where sender_id in (:ids) or receiver_email like :p", all);
        jdbc.update("update users set partner_id = null where partner_id in (:ids)", all);
        int deleted = jdbc.update("delete from users where id in (:ids)", all); // the rest cascades
        log.info("Load-test cleanup: {} users deleted", deleted);
        return new CleanupResult(deleted);
    }

    private void link(long user, long partner) {
        jdbc.update("update users set partner_id = :p where id = :u", Map.of("p", partner, "u", user));
    }

    private long groupOf(long host, String name) {
        List<Long> existing = jdbc.queryForList("select id from watch_groups where owner_id = :o and name = :n order by id",
                Map.of("o", host, "n", name), Long.class);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        return jdbc.queryForObject("""
                insert into watch_groups (owner_id, name, group_key, created_at) values (:o, :n, :k, now())
                returning id""", Map.of("o", host, "n", name, "k", UUID.randomUUID().toString()), Long.class);
    }

    /** Well-rated films whose details are complete here, so opening them never falls back to OMDb. */
    private List<String> filmPool() {
        return jdbc.queryForList("""
                select imdb_id from movies
                where imdb_rating >= 6.5 and director is not null and plot is not null and genre is not null
                  and writer is not null
                order by imdb_id limit :n""", Map.of("n", FILM_POOL_SIZE), String.class);
    }
}
