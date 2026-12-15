package vladyslav.stasyshyn.couple_movie.history;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * F-04: exact title matching for imports, in batches. Uses the {@code title_norm} column of V5 (lower case, accents
 * removed), so "Amelie" finds "Amélie". A year within one either side counts, since release years differ between
 * festival and theatrical dates. All values are bind parameters.
 */
@Repository
public class HistoryMatchRepository {

    static final int CHUNK = 1000;

    private static final String SQL = """
            SELECT i.idx, m.imdb_id, m.title, m.year_val, m.poster, m.year_num
            FROM unnest(CAST(:titles AS text[]), CAST(:years AS int[])) WITH ORDINALITY AS i(title, yr, idx)
            JOIN movies m ON m.title_norm = lower(public.immutable_unaccent(i.title))
             AND (i.yr IS NULL OR m.year_num BETWEEN i.yr - 1 AND i.yr + 1)
            ORDER BY i.idx, abs(m.year_num - coalesce(i.yr, m.year_num)), m.imdb_votes_num DESC, m.imdb_id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public HistoryMatchRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A catalogue film offered for an imported row. {@code yearNum} is 0 when the catalogue has no year. */
    public record Candidate(String imdbId, String title, String year, String poster, int yearNum) {
    }

    /**
     * @return for each position in {@code titles} that has matches, the films with that exact title, closest year
     *         first, at most {@code maxPerTitle}
     */
    public Map<Integer, List<Candidate>> exactTitle(List<String> titles, List<Integer> years, int maxPerTitle) {
        Map<Integer, List<Candidate>> out = new HashMap<>();
        for (int start = 0; start < titles.size(); start += CHUNK) {
            int end = Math.min(titles.size(), start + CHUNK);
            int offset = start;
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("titles", titles.subList(start, end).toArray(String[]::new))
                    .addValue("years", years.subList(start, end).toArray(Integer[]::new));
            jdbc.query(SQL, params, rs -> {
                int idx = offset + rs.getInt("idx") - 1;
                List<Candidate> list = out.computeIfAbsent(idx, k -> new ArrayList<>());
                if (list.size() < maxPerTitle) {
                    list.add(new Candidate(rs.getString("imdb_id"), rs.getString("title"), rs.getString("year_val"),
                            rs.getString("poster"), rs.getInt("year_num")));
                }
            });
        }
        return out;
    }
}
