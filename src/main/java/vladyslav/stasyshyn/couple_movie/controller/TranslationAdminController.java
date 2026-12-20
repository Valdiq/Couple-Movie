package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.translation.ContentLanguage;
import vladyslav.stasyshyn.couple_movie.translation.MovieTranslationRepository;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillRunner;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillService;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillService.RunRequest;
import vladyslav.stasyshyn.couple_movie.translation.TranslationProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * F-13: the translation backfill. ADMIN only (also enforced in {@code SecurityConfiguration} for /api/admin/**);
 * at most one run per instance. Started by the manual {@code staging-translate.yml} workflow.
 */
@RestController
@RequestMapping("/api/admin/translations")
@PreAuthorize("hasAuthority('ADMIN')")
@RequiredArgsConstructor
public class TranslationAdminController {

    static final int MAX_FILMS_LIMIT = 100_000;

    private final TranslationBackfillRunner runner;
    private final TranslationBackfillService service;
    private final MovieTranslationRepository repo;
    private final TranslationProperties props;

    public record TranslationStatus(List<String> languages, long movies, Map<String, Long> films, long pendingTmdb,
                                    Map<String, Map<String, Long>> translations, boolean aiAvailable, boolean running,
                                    TranslationBackfillService.RunResult lastRun) {
    }

    /**
     * Starts the resumable backfill in the background. 409 if one is already running on this instance. Safe to call
     * again after a stop or a failure: films already done are skipped.
     *
     * @param languages comma-separated tags for the AI gap fill (TMDB data is stored for every language anyway);
     *                  empty means all
     * @param maxFilms  films per phase (and per language in the AI phase), 1 to 100,000
     * @param ai        also translate missing plots with the model (needs AI_ENABLED)
     */
    @PostMapping("/backfill")
    public ResponseEntity<String> start(@RequestParam(name = "languages", defaultValue = "") String languages,
                                        @RequestParam(name = "maxFilms", defaultValue = "1000") int maxFilms,
                                        @RequestParam(name = "ai", defaultValue = "true") boolean ai) {
        if (maxFilms < 1 || maxFilms > MAX_FILMS_LIMIT) {
            throw new BadRequestException("maxFilms must be 1 to " + MAX_FILMS_LIMIT);
        }
        List<String> tags = new ArrayList<>();
        for (String part : languages.split(",")) {
            if (part.isBlank()) {
                continue;
            }
            String tag = ContentLanguage.parse(part)
                    .orElseThrow(() -> new BadRequestException("languages must be among " + ContentLanguage.TRANSLATED));
            if (!tags.contains(tag)) {
                tags.add(tag);
            }
        }
        if (tags.isEmpty()) {
            tags.addAll(ContentLanguage.TRANSLATED);
        }
        if (!runner.start(new RunRequest(tags, maxFilms, ai))) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("A translation backfill is already running.");
        }
        return ResponseEntity.accepted()
                .body("Translation backfill started in the background. Progress: GET /api/admin/translations/status.");
    }

    /** Asks the running backfill to stop after the current film or batch. */
    @PostMapping("/stop")
    public ResponseEntity<String> stop() {
        return runner.stop()
                ? ResponseEntity.accepted().body("Stopping after the current film or batch.")
                : ResponseEntity.status(HttpStatus.CONFLICT).body("No translation backfill is running on this instance.");
    }

    @GetMapping("/status")
    public TranslationStatus status() {
        return new TranslationStatus(ContentLanguage.TRANSLATED, repo.movieCount(), repo.syncCounts(),
                repo.pendingTmdbCount(props.maxAttempts()), repo.languageCounts(), service.aiAvailable(),
                runner.isRunning(), runner.lastRun());
    }
}
