package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.series.SeriesImportRunner;
import vladyslav.stasyshyn.couple_movie.series.SeriesService;

/**
 * F-10: imports TMDB's popular series into the catalogue. ADMIN only (also enforced in
 * {@code SecurityConfiguration} for /api/admin/**); at most one run per instance. Started by the manual
 * {@code staging-import-series.yml} workflow.
 */
@RestController
@RequestMapping("/api/admin/series")
@PreAuthorize("hasAuthority('ADMIN')")
@RequiredArgsConstructor
public class SeriesAdminController {

    static final int MAX_PAGES = 50;

    private final SeriesImportRunner runner;
    private final SeriesService service;
    private final JdbcTemplate jdbc;

    /** @param series series in the catalogue; withSeriesData those with seasons, status and networks from TMDB */
    public record SeriesStatus(boolean tmdbConfigured, boolean running, long series, long withSeriesData,
                               SeriesImportRunner.Run lastRun) {
    }

    /**
     * Starts the import in the background: 202, 409 if one is already running, 503 without a TMDB key.
     *
     * @param pages pages of TMDB's popular series (20 each), 1 to 50
     */
    @PostMapping("/import")
    public ResponseEntity<String> start(@RequestParam(name = "pages", defaultValue = "5") int pages) {
        if (pages < 1 || pages > MAX_PAGES) {
            throw new BadRequestException("pages must be 1 to " + MAX_PAGES);
        }
        if (!service.available()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("TMDB_API_KEY is not set.");
        }
        if (!runner.start(pages)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("A series import is already running.");
        }
        return ResponseEntity.accepted().body("Series import started. Progress: GET /api/admin/series/status.");
    }

    @PostMapping("/stop")
    public ResponseEntity<String> stop() {
        return runner.stop()
                ? ResponseEntity.accepted().body("Stopping after the current series.")
                : ResponseEntity.status(HttpStatus.CONFLICT).body("No series import is running on this instance.");
    }

    @GetMapping("/status")
    public SeriesStatus status() {
        Long series = jdbc.queryForObject("SELECT count(*) FROM movies WHERE lower(type) = 'series'", Long.class);
        Long synced = jdbc.queryForObject(
                "SELECT count(*) FROM movies WHERE lower(type) = 'series' AND tmdb_id IS NOT NULL", Long.class);
        return new SeriesStatus(service.available(), runner.isRunning(), series == null ? 0 : series,
                synced == null ? 0 : synced, runner.lastRun());
    }
}
