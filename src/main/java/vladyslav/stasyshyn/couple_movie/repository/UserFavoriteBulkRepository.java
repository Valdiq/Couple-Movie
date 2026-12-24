package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vladyslav.stasyshyn.couple_movie.entity.UserFavorite;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * F-04: batched inserts for the history import. One statement per film is too slow for thousands of films over a
 * remote database; {@code ON CONFLICT DO NOTHING} keeps a film the user added meanwhile as it is.
 */
@Repository
public class UserFavoriteBulkRepository {

    private static final String SQL = "INSERT INTO user_favorites (user_id, imdb_id, title, poster, year_val, genre,"
            + " watch_status, user_rating, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)"
            + " ON CONFLICT (user_id, imdb_id) DO NOTHING";

    private final JdbcTemplate jdbc;

    public UserFavoriteBulkRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return how many rows were inserted */
    public int insertIgnoringDuplicates(Long userId, List<UserFavorite> favorites) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        int[][] counts = jdbc.batchUpdate(SQL, favorites, 500, (ps, f) -> {
            ps.setLong(1, userId);
            ps.setString(2, f.getImdbId());
            ps.setString(3, f.getTitle());
            ps.setString(4, f.getPoster());
            ps.setString(5, f.getYear());
            ps.setString(6, f.getGenre());
            ps.setString(7, f.getWatchStatus().name());
            if (f.getUserRating() == null) {
                ps.setNull(8, Types.DOUBLE);
            } else {
                ps.setDouble(8, f.getUserRating());
            }
            ps.setTimestamp(9, now);
        });
        int inserted = 0;
        for (int[] batch : counts) {
            for (int c : batch) {
                inserted += Math.max(c, 0);
            }
        }
        return inserted;
    }

    /** When these films were watched (null = unknown), for films an import just marked as watched. */
    public void setWatchedOn(Long userId, Map<String, LocalDate> days) {
        jdbc.batchUpdate("UPDATE user_favorites SET watched_at = ? WHERE user_id = ? AND imdb_id = ? AND watch_status = 'WATCHED'",
                List.copyOf(days.entrySet()), 500, (ps, e) -> {
                    // Noon, so the day is the same in every nearby time zone.
                    ps.setTimestamp(1, e.getValue() == null ? null : Timestamp.valueOf(e.getValue().atTime(12, 0)));
                    ps.setLong(2, userId);
                    ps.setString(3, e.getKey());
                });
    }
}
