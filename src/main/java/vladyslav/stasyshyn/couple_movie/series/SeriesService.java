package vladyslav.stasyshyn.couple_movie.series;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.service.AiVectorizationService;
import vladyslav.stasyshyn.couple_movie.service.OmdbService;
import vladyslav.stasyshyn.couple_movie.series.TmdbSeriesClient.TmdbSeries;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * F-10: TV series data from TMDB. Series are catalogue rows like films (type {@code series}); this fills in what
 * only series have (seasons, episodes, status, networks) and adds popular series to the catalogue. Without a TMDB
 * key nothing is fetched and series keep the OMDb data they have.
 */
@Service
@Slf4j
public class SeriesService {

    /** A popular series needs this many TMDB votes to enter the catalogue (keeps out empty, unrated entries). */
    static final int MIN_TMDB_VOTES = 50;

    /** What one import did: counts per outcome, how far it got and why it stopped early (null when it did not). */
    public record ImportResult(int pages, int pagesDone, int seen, int added, int updated, int skipped, int failed,
                               String stopReason) {
    }

    private enum Outcome { ADDED, UPDATED, SKIPPED }

    private final TmdbSeriesClient tmdb;
    private final NamedParameterJdbcTemplate jdbc;
    private final MovieRepository movies;
    private final OmdbService omdb;
    private final Optional<AiVectorizationService> vectors;

    public SeriesService(TmdbSeriesClient tmdb, NamedParameterJdbcTemplate jdbc, MovieRepository movies,
                         OmdbService omdb, Optional<AiVectorizationService> vectors) {
        this.tmdb = tmdb;
        this.jdbc = jdbc;
        this.movies = movies;
        this.omdb = omdb;
        this.vectors = vectors;
    }

    public boolean available() {
        return tmdb.configured();
    }

    /**
     * The series with its seasons, episodes, status and networks, fetched from TMDB once (the first time someone
     * opens it). Films, series already asked and calls without a TMDB key return the row unchanged; a TMDB error
     * also returns it unchanged (and the next view tries again), so a details page never fails because of TMDB.
     */
    public Movie withSeriesData(Movie movie) {
        if (movie == null || !ContentType.isSeries(movie.getType()) || movie.getSeriesSyncedAt() != null
                || !tmdb.configured()) {
            return movie;
        }
        // shortcut: fetched in the request (two TMDB calls, once per series). It shares the TMDB request budget with a
        // running admin import, so during an import the first open of a series can wait a few seconds. Revisit if
        // imports become frequent: fetch in the background and show the data on the next open.
        try {
            Optional<TmdbSeries> series = Optional.empty();
            Optional<Integer> id = tmdb.findSeries(movie.getImdbId());
            if (id.isPresent()) {
                series = tmdb.details(id.get());
            }
            if (series.isEmpty()) {
                jdbc.update("UPDATE movies SET series_synced_at = now() WHERE imdb_id = :id",
                        new MapSqlParameterSource("id", movie.getImdbId()));
                return movie;
            }
            updateSeriesFields(movie.getImdbId(), series.get());
            Movie fresh = movies.findById(movie.getImdbId()).orElse(movie);
            vectors.ifPresent(v -> v.vectorizeMovie(fresh));
            return fresh;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return movie;
        } catch (RuntimeException e) {
            log.warn("Series data for {} not fetched: {}", movie.getImdbId(), e.getMessage());
            return movie;
        }
    }

    /**
     * Adds TMDB's popular series to the catalogue, page by page (20 per page). A series already stored gets its
     * series fields; a new one is taken from OMDb when OMDb has it (IMDb ratings), else from TMDB. Series without an
     * IMDb id, a plot or {@link #MIN_TMDB_VOTES} votes are skipped. Running it again refreshes, never duplicates.
     */
    public ImportResult importPopular(int pages, BooleanSupplier stop, Consumer<ImportResult> progress)
            throws InterruptedException {
        int pagesDone = 0, seen = 0, added = 0, updated = 0, skipped = 0, failed = 0;
        String stopReason = null;
        outer:
        for (int page = 1; page <= pages; page++) {
            List<Integer> ids;
            try {
                ids = tmdb.popular(page);
            } catch (TmdbSeriesClient.TmdbKeyRejectedException e) {
                stopReason = e.getMessage();
                break;
            } catch (RuntimeException e) {
                failed++;
                log.warn("Series import: page {} failed: {}", page, e.getMessage());
                continue;
            }
            if (ids.isEmpty()) {
                break;
            }
            for (int id : ids) {
                if (stop.getAsBoolean()) {
                    stopReason = "Stopped on request.";
                    break outer;
                }
                seen++;
                try {
                    switch (importOne(id)) {
                        case ADDED -> added++;
                        case UPDATED -> updated++;
                        case SKIPPED -> skipped++;
                    }
                } catch (TmdbSeriesClient.TmdbKeyRejectedException e) {
                    stopReason = e.getMessage();
                    break outer;
                } catch (RuntimeException e) {
                    failed++;
                    log.warn("Series import: TMDB series {} failed: {}", id, e.getMessage());
                }
            }
            pagesDone++;
            progress.accept(new ImportResult(pages, pagesDone, seen, added, updated, skipped, failed, null));
        }
        return new ImportResult(pages, pagesDone, seen, added, updated, skipped, failed, stopReason);
    }

    private Outcome importOne(int tmdbId) throws InterruptedException {
        Optional<TmdbSeries> found = tmdb.details(tmdbId);
        if (found.isEmpty()) {
            return Outcome.SKIPPED;
        }
        TmdbSeries s = found.get();
        if (s.imdbId() == null || s.name() == null || s.overview() == null || s.voteCount() < MIN_TMDB_VOTES) {
            return Outcome.SKIPPED;
        }
        boolean existed = movies.existsById(s.imdbId());
        if (!existed) {
            try {
                omdb.getMovieDetails(s.imdbId()); // stores it when OMDb has it with enough votes and a plot
            } catch (RuntimeException e) {
                log.debug("Series import: OMDb lookup for {} failed: {}", s.imdbId(), e.getMessage());
            }
            if (!movies.existsById(s.imdbId())) {
                insertFromTmdb(s);
            }
        }
        updateSeriesFields(s.imdbId(), s);
        movies.findById(s.imdbId()).ifPresent(m -> vectors.ifPresent(v -> v.vectorizeMovie(m)));
        return existed ? Outcome.UPDATED : Outcome.ADDED;
    }

    private void updateSeriesFields(String imdbId, TmdbSeries s) {
        jdbc.update("""
                UPDATE movies SET tmdb_id = :tmdbId, seasons = :seasons, episodes = :episodes,
                       series_status = :status, networks = :networks, series_synced_at = now(),
                       type = coalesce(type, 'series'),
                       plot = CASE WHEN plot IS NULL OR plot IN ('', 'N/A') THEN :plot ELSE plot END,
                       poster = CASE WHEN poster IS NULL OR poster IN ('', 'N/A') THEN :poster ELSE poster END
                 WHERE imdb_id = :id
                """, new MapSqlParameterSource("id", imdbId)
                .addValue("tmdbId", s.tmdbId())
                .addValue("seasons", s.seasons())
                .addValue("episodes", s.episodes())
                .addValue("status", cap(s.status(), 32))
                .addValue("networks", cap(joined(s.networks()), 500))
                .addValue("plot", s.overview())
                .addValue("poster", TmdbSeriesClient.posterUrl(s.posterPath())));
    }

    private void insertFromTmdb(TmdbSeries s) {
        List<String> countries = new ArrayList<>();
        for (String code : s.originCountries()) {
            String name = code.matches("[A-Z]{2}") ? Locale.of("", code).getDisplayCountry(Locale.ENGLISH) : null;
            if (name != null && !name.isBlank()) {
                countries.add(name);
            }
        }
        String language = s.originalLanguage() == null || !s.originalLanguage().matches("[a-z]{2,3}") ? null
                : Locale.of(s.originalLanguage()).getDisplayLanguage(Locale.ENGLISH);
        jdbc.update("""
                INSERT INTO movies (imdb_id, title, year_val, type, poster, genre, writer, plot, runtime, language,
                                    country)
                VALUES (:id, :title, :year, 'series', :poster, :genre, :writer, :plot, :runtime, :language, :country)
                ON CONFLICT (imdb_id) DO NOTHING
                """, new MapSqlParameterSource("id", s.imdbId())
                .addValue("title", cap(s.name(), 255))
                .addValue("year", years(s))
                .addValue("poster", TmdbSeriesClient.posterUrl(s.posterPath()))
                .addValue("genre", cap(joined(s.genres()), 255))
                .addValue("writer", cap(joined(s.createdBy()), 255))
                .addValue("plot", s.overview())
                .addValue("runtime", s.episodeRuntime() == null ? null : s.episodeRuntime() + " min")
                .addValue("language", language == null || language.isBlank() ? null : cap(language, 255))
                .addValue("country", cap(joined(countries), 255)));
    }

    /** OMDb's year style for series: "2008–2013" when it ended, "2019–" while it runs, "2019" for one year. */
    static String years(TmdbSeries s) {
        String first = year(s.firstAirDate());
        if (first == null) {
            return null;
        }
        boolean ended = "Ended".equalsIgnoreCase(s.status()) || "Canceled".equalsIgnoreCase(s.status());
        String last = year(s.lastAirDate());
        if (!ended) {
            return first + "–";
        }
        return last == null || last.equals(first) ? first : first + "–" + last;
    }

    private static String year(String date) {
        return date != null && date.matches("\\d{4}-.*") ? date.substring(0, 4) : null;
    }

    private static String joined(List<String> values) {
        return values == null || values.isEmpty() ? null : String.join(", ", values);
    }

    private static String cap(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
