package vladyslav.stasyshyn.couple_movie.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.series.ContentType;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Movie search in Postgres (IMP-11, F-15), replacing Meilisearch. Relies on the columns and indexes from
 * {@code V5__postgres_search.sql}: {@code title_norm} (trigram GIN), {@code search_tsv} (full-text GIN),
 * {@code genre_list}, {@code year_num}, {@code imdb_votes_num} and {@code has_win_award}.
 * Every user value is a bind parameter; the SQL text only ever contains constant fragments.
 */
@Repository
public class MovieSearchRepository {

    /**
     * Minimum {@code word_similarity} for a title to match. 0.4 keeps one swapped letter in a word ("Incpetion" scores
     * 0.43 against "Inception") while dropping unrelated titles; the pg_trgm default of 0.6 is too strict for typos.
     */
    static final String WORD_SIMILARITY_THRESHOLD = "0.4";

    /**
     * {@code word_similarity} from which a title counts as a strong match and ranks above weak ones: the whole query
     * appears as a word ("The Dark Knight" in "Batman: The Dark Knight Returns") or with one typo ("incepton" 0.67,
     * "inceptoin" 0.6). Weak matches such as "redemption" for "inception" (0.4) stay in the results, but last.
     */
    static final String STRONG_TITLE_MATCH = "0.6";

    /**
     * {@code similarity} of whole titles, both without spaces and punctuation, from which the query is taken to be that
     * title with a typo ("lalalnd" / "lalaland" 0.56, "incepton" / "inception" 0.58).
     */
    static final String SAME_TITLE = "0.5";

    /**
     * An unfinished title: the query, without spaces, is the start of the title and at least 70% of it ("lalalan" of
     * "lalaland"). Shorter queries are words, not titles: "dark" does not mean one film.
     */
    private static final String UNFINISHED_TITLE =
            "(length(p.tc) >= 5 AND starts_with(c.ctn, p.tc) AND length(p.tc) >= 0.7 * length(c.ctn))";

    /** Two letters swapped ("star wras"): the same letters in another order, which trigrams see as a different word. */
    private static final String SWAPPED_LETTERS = "(length(p.tc) >= 5 AND length(p.tc) = length(c.ctn)"
            + " AND " + sortedLetters("p.tc") + " = " + sortedLetters("c.ctn") + " AND similarity(p.t, c.tn) >= 0.3)";

    /** The match tier of a whole title with a typo; only there does closeness to the title come before the rest. */
    private static final int TYPO_TIER = 3;

    /** One page of movie IDs in result order, plus the total number of matches. */
    public record IdPage(List<String> ids, long total) {
    }

    private static final String QUERY_CTE = """
            WITH q AS (
                SELECT lower(public.immutable_unaccent(:query)) AS t,
                       websearch_to_tsquery('english'::regconfig, public.immutable_unaccent(:query)) AS ts
            ), p AS (
                SELECT t, ts, public.title_compact(t) AS tc,
                       replace(replace(replace(t, '\\', '\\\\'), '%', '\\%'), '_', '\\_') || '%' AS prefix FROM q
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public MovieSearchRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Typo-tolerant title search. With {@code fullText} the full-text vector (title, genres, director, actors, plot)
     * also matches, for descriptive queries such as "dream heist thriller". Results are ordered by match tier
     * (exact title, also without its spaces; the start of a title; the whole title with a typo; a strong match on some
     * of its words; everything else), then by relevance
     * (rounded, so near-equal matches fall back to popularity), then IMDb votes, then rating. Popularity never
     * lifts a weak match ("The Shawshank Redemption" for "inception") above a better title match.
     *
     * <p>F-13: for a translated {@code language} the film's title and plot in that language match too ("Skazani na
     * Shawshank" finds The Shawshank Redemption), with the same tiers; a film counts once, with its best match.
     *
     * @param query    a non-blank query, already trimmed and length-capped by the caller
     * @param language a {@link ContentLanguage} tag; English (or anything untranslated) searches the catalogue only
     */
    @Transactional(readOnly = true)
    public IdPage searchText(String query, boolean fullText, int limit, long offset, String language) {
        return searchText(query, fullText, limit, offset, language, ContentType.ALL);
    }

    /** F-10: the same, limited to films or series. */
    @Transactional(readOnly = true)
    public IdPage searchText(String query, boolean fullText, int limit, long offset, String language,
                             ContentType type) {
        useOurThresholds();

        boolean translated = ContentLanguage.isTranslated(language);
        String typeCondition = type.sqlCondition();
        String candidates = "SELECT m.imdb_id, m.title_norm AS tn, public.title_compact(m.title_norm) AS ctn,"
                + " m.search_tsv AS tsv, p.ts AS ts FROM movies m CROSS JOIN p WHERE " + match("m", "p.ts", fullText)
                + (translated
                ? " UNION ALL SELECT t.imdb_id, t.title_norm, public.title_compact(t.title_norm), t.search_tsv, p.ts_lang"
                + " FROM movie_translations t CROSS JOIN p WHERE t.language = :language AND ("
                + match("t", "p.ts_lang", fullText) + ")"
                : "");
        String tier = "CASE WHEN c.tn = p.t THEN 0"
                + " WHEN c.ctn <> '' AND c.ctn = p.tc THEN 1"
                + " WHEN c.tn LIKE p.prefix ESCAPE '\\' OR " + UNFINISHED_TITLE + " THEN 2"
                + " WHEN similarity(p.tc, c.ctn) >= " + SAME_TITLE + " THEN " + TYPO_TIER
                + " WHEN word_similarity(p.t, c.tn) >= " + STRONG_TITLE_MATCH + " THEN 4 ELSE 5 END";
        String score = "word_similarity(p.t, c.tn)" + (fullText ? " + ts_rank(c.tsv, c.ts)" : "");
        String best = queryCte(translated) + ", c AS (" + candidates + "), best AS ("
                + " SELECT c.imdb_id, min(" + tier + ") AS tier, max(round((" + score + ")::numeric, 2)) AS score,"
                + " max(round(similarity(p.tc, c.ctn)::numeric, 1)) AS same"
                + " FROM c CROSS JOIN p GROUP BY c.imdb_id)";
        String sql = best
                + " SELECT b.imdb_id, count(*) OVER () AS total FROM best b JOIN movies m ON m.imdb_id = b.imdb_id"
                + (typeCondition == null ? "" : " WHERE " + typeCondition)
                + " ORDER BY b.tier, CASE WHEN b.tier = " + TYPO_TIER + " THEN b.same END DESC, b.score DESC,"
                + " m.imdb_votes_num DESC, m.imdb_rating DESC NULLS LAST, m.imdb_id"
                + " LIMIT :limit OFFSET :offset";
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("query", query)
                .addValue("language", translated ? language : ContentLanguage.ENGLISH)
                .addValue("limit", limit)
                .addValue("offset", offset);
        IdPage page = run(sql, params);
        if (page.ids().isEmpty() && offset > 0) {
            Long total = jdbc.queryForObject(best + " SELECT count(*) FROM best b JOIN movies m ON m.imdb_id = b.imdb_id"
                    + (typeCondition == null ? "" : " WHERE " + typeCondition), params, Long.class);
            return new IdPage(List.of(), total == null ? 0 : total);
        }
        return page;
    }

    /** English-only search (callers outside a user request, such as the history import). */
    @Transactional(readOnly = true)
    public IdPage searchText(String query, boolean fullText, int limit, long offset) {
        return searchText(query, fullText, limit, offset, ContentLanguage.ENGLISH);
    }

    /**
     * Films whose title is the query itself, not just contains a word of it: equal once spaces and punctuation are
     * dropped ("Lalaland" is "La La Land"), nearly equal (a typo or the last letters missing), or starting with a query
     * of two or more words
     * ("harry potter"). Titles in {@code language} count too. Best first, then most voted.
     */
    @Transactional(readOnly = true)
    public List<String> titleMatches(String query, String language, ContentType type, int limit) {
        useOurThresholds();
        String candidates = "SELECT m.imdb_id, m.title_norm AS tn, public.title_compact(m.title_norm) AS ctn FROM movies m"
                + " CROSS JOIN p WHERE " + match("m", null, false)
                + " UNION ALL SELECT t.imdb_id, t.title_norm, public.title_compact(t.title_norm) FROM movie_translations t"
                + " CROSS JOIN p WHERE t.language = :language AND (" + match("t", null, false) + ")";
        String sql = QUERY_CTE + ", c AS (" + candidates + "), r AS (SELECT c.imdb_id, min(CASE WHEN c.ctn = p.tc THEN 0"
                + " WHEN " + UNFINISHED_TITLE + " OR similarity(p.tc, c.ctn) >= " + SAME_TITLE
                + " OR similarity(p.t, c.tn) >= " + SAME_TITLE + " OR " + SWAPPED_LETTERS + " THEN 1"
                + " WHEN p.t LIKE '% %' AND c.tn LIKE p.prefix ESCAPE '\\' THEN 2 END) AS tier,"
                + " max(round(similarity(p.tc, c.ctn)::numeric, 1)) AS same"
                + " FROM c CROSS JOIN p WHERE c.ctn <> '' GROUP BY c.imdb_id)"
                + " SELECT r.imdb_id FROM r JOIN movies m ON m.imdb_id = r.imdb_id WHERE r.tier IS NOT NULL"
                + (type.sqlCondition() == null ? "" : " AND " + type.sqlCondition())
                + " ORDER BY r.tier, CASE WHEN r.tier = 1 THEN r.same END DESC, m.imdb_votes_num DESC, m.imdb_id LIMIT :limit";
        return jdbc.queryForList(sql, new MapSqlParameterSource("query", query)
                .addValue("language", language).addValue("limit", limit), String.class);
    }

    private static String sortedLetters(String text) {
        return "(SELECT string_agg(l, '' ORDER BY l) FROM regexp_split_to_table(" + text + ", '') l)";
    }

    /** The match condition on alias {@code a} (movies or movie_translations, both have title_norm and search_tsv). */
    private static String match(String a, String tsQuery, boolean fullText) {
        return "p.t <% " + a + ".title_norm OR p.tc % public.title_compact(" + a + ".title_norm) OR "
                + a + ".title_norm LIKE p.prefix ESCAPE '\\'"
                + (fullText ? " OR " + a + ".search_tsv @@ " + tsQuery : "");
    }

    /** Transaction-local, so the GIN indexes serve "<%" and "%" with our thresholds and pooled connections are untouched. */
    private void useOurThresholds() {
        jdbc.getJdbcTemplate().queryForObject("SELECT set_config('pg_trgm.word_similarity_threshold', ?, true)"
                + " || set_config('pg_trgm.similarity_threshold', ?, true)", String.class,
                WORD_SIMILARITY_THRESHOLD, SAME_TITLE);
    }

    private static String queryCte(boolean translated) {
        if (!translated) {
            return QUERY_CTE;
        }
        return """
                WITH q AS (
                    SELECT lower(public.immutable_unaccent(:query)) AS t,
                           websearch_to_tsquery('english'::regconfig, public.immutable_unaccent(:query)) AS ts,
                           websearch_to_tsquery(public.movie_translation_regconfig(:language),
                                                public.immutable_unaccent(:query)) AS ts_lang
                ), p AS (
                    SELECT t, ts, ts_lang, public.title_compact(t) AS tc,
                           replace(replace(replace(t, '\\', '\\\\'), '%', '\\%'), '_', '\\_') || '%' AS prefix
                    FROM q
                )
                """;
    }

    /**
     * Filters, ordered by IMDb votes. All given conditions must hold.
     *
     * @param genreGroups each group is "any of these genres" (lower case); an empty group matches nothing
     * @param nostalgicMaxYear when set: released in or before this year, rated above 8.5, over 50,000 votes
     * @param awarded only movies that won at least one award
     */
    public IdPage filter(List<? extends Collection<String>> genreGroups, Integer nostalgicMaxYear, boolean awarded,
                         int limit, long offset) {
        return filter(genreGroups, nostalgicMaxYear, awarded, ContentType.ALL, limit, offset);
    }

    /** F-10: the same, limited to films or series. */
    public IdPage filter(List<? extends Collection<String>> genreGroups, Integer nostalgicMaxYear, boolean awarded,
                         ContentType type, int limit, long offset) {
        List<String> where = new ArrayList<>();
        if (type.sqlCondition() != null) {
            where.add(type.sqlCondition());
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("limit", limit)
                .addValue("offset", offset);
        for (int i = 0; i < genreGroups.size(); i++) {
            Collection<String> group = genreGroups.get(i);
            if (group.isEmpty()) {
                where.add("FALSE");
            } else {
                where.add("m.genre_list && CAST(:g" + i + " AS text[])");
                params.addValue("g" + i, group.toArray(String[]::new));
            }
        }
        if (nostalgicMaxYear != null) {
            where.add("m.year_num BETWEEN 1 AND :maxYear AND m.imdb_rating > 8.5 AND m.imdb_votes_num > 50000");
            params.addValue("maxYear", nostalgicMaxYear);
        }
        if (awarded) {
            where.add("m.has_win_award");
        }
        String condition = where.isEmpty() ? "TRUE" : String.join(" AND ", where);
        String sql = "SELECT m.imdb_id, count(*) OVER () AS total FROM movies m WHERE " + condition
                + " ORDER BY m.imdb_votes_num DESC, m.imdb_id LIMIT :limit OFFSET :offset";
        IdPage page = run(sql, params);
        if (page.ids().isEmpty() && offset > 0) {
            Long total = jdbc.queryForObject("SELECT count(*) FROM movies m WHERE " + condition, params, Long.class);
            return new IdPage(List.of(), total == null ? 0 : total);
        }
        return page;
    }

    private IdPage run(String sql, MapSqlParameterSource params) {
        List<String> ids = new ArrayList<>();
        long[] total = {0};
        jdbc.query(sql, params, rs -> {
            ids.add(rs.getString("imdb_id"));
            total[0] = rs.getLong("total");
        });
        return new IdPage(ids, total[0]);
    }
}
