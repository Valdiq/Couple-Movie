package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.ai.embedding.ReembedResult;
import vladyslav.stasyshyn.couple_movie.ai.embedding.ReembedRunner;
import vladyslav.stasyshyn.couple_movie.service.AiVectorizationService;

/**
 * Administrative controller for the catalogue's vector index.
 * ADMIN only (also enforced in {@code SecurityConfiguration}); at most one re-embed runs per instance.
 */
@RestController
@RequestMapping("/api/admin/ai")
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@PreAuthorize("hasAuthority('ADMIN')")
@RequiredArgsConstructor
public class AiAdminController {

    private final ReembedRunner runner;
    private final AiVectorizationService vectorization;

    /** Current-model coverage of the catalogue. */
    public record EmbeddingStatus(String modelId, long embedded, long pending, boolean running, ReembedResult lastRun) {
    }

    /**
     * Starts the resumable re-embed in the background (only films without a current-model vector). 409 if one is
     * already running. Safe to call again after a stop or a failure: it continues where it left off.
     */
    @PostMapping("/backfill-vectors")
    public ResponseEntity<String> triggerVectorBackfill() {
        if (!runner.start()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("A re-embed is already running.");
        }
        return ResponseEntity.accepted().body("Re-embed started in the background. Progress: GET /api/admin/ai/embeddings.");
    }

    @GetMapping("/embeddings")
    public EmbeddingStatus status() {
        return new EmbeddingStatus(vectorization.modelId(), vectorization.embeddedCount(), vectorization.pendingCount(),
                runner.isRunning(), runner.lastResult());
    }
}
