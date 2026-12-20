package vladyslav.stasyshyn.couple_movie.watch;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.translation.TmdbRef;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** F-03: the where-to-watch cache and each person's country and services. */
@Repository
public class WatchProviderRepository {

    /** A cached film: its TMDB entry (null when TMDB has none) and the compact JSON of one or all countries. */
    public record Cached(TmdbRef ref, String json, Instant fetchedAt) {
    }

    /** A service someone has; {@code logo} is the TMDB logo path. */
    public record ServiceRow(int id, String name, String logo) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public WatchProviderRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean movieExists(String imdbId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM movies WHERE imdb_id = :i)",
                Map.of("i", imdbId), Boolean.class));
    }

    /** The TMDB entry the F-13 translation backfill already found, if any. */
    public Optional<TmdbRef> syncedRef(String imdbId) {
        return jdbc.query("SELECT tmdb_id, tmdb_type FROM movie_tmdb_sync WHERE imdb_id = :i AND tmdb_id IS NOT NULL"
                        + " AND tmdb_type IS NOT NULL", Map.of("i", imdbId),
                (rs, n) -> new TmdbRef(rs.getInt(1), rs.getString(2))).stream().findFirst();
    }

    /** One film with the offers of one country only ({@code json} is null when that country has none). */
    public Optional<Cached> find(String imdbId, String country) {
        return jdbc.query("SELECT tmdb_id, tmdb_type, regions -> :c AS region, fetched_at FROM movie_watch_providers"
                + " WHERE imdb_id = :i", new MapSqlParameterSource("i", imdbId).addValue("c", country), (rs, n) -> {
            int id = rs.getInt(1);
            TmdbRef ref = rs.wasNull() ? null : new TmdbRef(id, rs.getString(2));
            return new Cached(ref, rs.getString(3), rs.getTimestamp(4).toInstant());
        }).stream().findFirst();
    }

    /** Several films, one country each; films without a cache row are absent from the map. */
    public Map<String, Cached> findAll(List<String> imdbIds, String country) {
        Map<String, Cached> out = new HashMap<>();
        if (imdbIds.isEmpty()) {
            return out;
        }
        jdbc.query("SELECT imdb_id, regions -> :c AS region, fetched_at FROM movie_watch_providers"
                        + " WHERE imdb_id IN (:ids)", new MapSqlParameterSource("ids", imdbIds).addValue("c", country),
                rs -> {
                    out.put(rs.getString(1), new Cached(null, rs.getString(2), rs.getTimestamp(3).toInstant()));
                });
        return out;
    }

    /** Stores a TMDB answer. Its own transaction, so a cached answer survives when the caller's work rolls back. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void save(String imdbId, TmdbRef ref, String regionsJson) {
        jdbc.update("""
                INSERT INTO movie_watch_providers (imdb_id, tmdb_id, tmdb_type, regions, fetched_at)
                VALUES (:i, :id, :t, CAST(:r AS jsonb), now())
                ON CONFLICT (imdb_id) DO UPDATE SET tmdb_id = EXCLUDED.tmdb_id, tmdb_type = EXCLUDED.tmdb_type,
                    regions = EXCLUDED.regions, fetched_at = EXCLUDED.fetched_at
                """, new MapSqlParameterSource("i", imdbId).addValue("id", ref == null ? null : ref.id())
                .addValue("t", ref == null ? null : ref.type()).addValue("r", regionsJson));
    }

    public String country(long userId) {
        List<String> rows = jdbc.queryForList("SELECT watch_country FROM users WHERE id = :u", Map.of("u", userId),
                String.class);
        return rows.isEmpty() ? null : rows.get(0); // the element itself is null when no country is saved
    }

    public List<ServiceRow> services(long userId) {
        return jdbc.query("SELECT provider_id, name, logo FROM user_watch_services WHERE user_id = :u ORDER BY name",
                Map.of("u", userId), (rs, n) -> new ServiceRow(rs.getInt(1), rs.getString(2), rs.getString(3)));
    }

    @Transactional
    public void saveSettings(long userId, String country, List<ServiceRow> services) {
        jdbc.update("UPDATE users SET watch_country = :c WHERE id = :u",
                new MapSqlParameterSource("u", userId).addValue("c", country));
        jdbc.update("DELETE FROM user_watch_services WHERE user_id = :u", Map.of("u", userId));
        for (ServiceRow s : services) {
            jdbc.update("INSERT INTO user_watch_services (user_id, provider_id, name, logo) VALUES (:u, :p, :n, :l)"
                    + " ON CONFLICT (user_id, provider_id) DO NOTHING",
                    new MapSqlParameterSource("u", userId).addValue("p", s.id()).addValue("n", s.name())
                            .addValue("l", s.logo()));
        }
    }
}
