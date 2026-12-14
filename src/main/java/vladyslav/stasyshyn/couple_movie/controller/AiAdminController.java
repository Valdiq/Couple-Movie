package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.service.AiVectorizationService;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Administrative controller for AI background tasks (vector index backfill).
 * ADMIN only (also enforced in {@code SecurityConfiguration}); at most one backfill runs at a time.
 */
@RestController
@RequestMapping("/api/admin/ai")
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@PreAuthorize("hasAuthority('ADMIN')")
@RequiredArgsConstructor
@Slf4j
public class AiAdminController {

    private final AiVectorizationService aiVectorizationService;
    private final AtomicBoolean backfillRunning = new AtomicBoolean(false);

    /**
     * Starts the vector DB backfill in the background. Returns 409 if one is already running.
     * WARNING: drops and rebuilds the vector table; can take many minutes.
     */
    @PostMapping("/backfill-vectors")
    public ResponseEntity<String> triggerVectorBackfill() {
        if (!backfillRunning.compareAndSet(false, true)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("A vectorization backfill is already running.");
        }
        Thread worker = new Thread(() -> {
            try {
                aiVectorizationService.backfillDatabaseWithEmbeddings();
            } catch (Throwable e) {
                log.error("Failed during AI vectorization backfill stream", e);
            } finally {
                backfillRunning.set(false);
            }
        }, "ai-vector-backfill");
        try {
            worker.start();
        } catch (RuntimeException e) {
            backfillRunning.set(false);
            throw e;
        }
        return ResponseEntity.accepted().body("Vectorization started in the background. Check server logs for progress!");
    }
}
