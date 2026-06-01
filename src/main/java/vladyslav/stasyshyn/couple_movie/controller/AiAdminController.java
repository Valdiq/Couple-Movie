package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.service.AiVectorizationService;

/**
 * Administrative controller responsible for managing AI-related background tasks.
 * Currently provides endpoints for executing massive, asynchronous vectorization operations
 * to populate the pgvector index with ONNX-generated embeddings.
 */
@RestController
@RequestMapping("/api/admin/ai")
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@RequiredArgsConstructor
@Slf4j
public class AiAdminController {

    private final AiVectorizationService aiVectorizationService;

    /**
     * Endpoint to manually trigger the backfilling of the Vector DB.
     * Accessible only by administrators or natively permitted contexts.
     * WARNING: Can take many minutes to complete for large databases.
     *
     * @return Status message indicating that the backfill has started.
     */
    @PostMapping("/backfill-vectors")
    public ResponseEntity<String> triggerVectorBackfill() {
        new Thread(() -> {
            try {
                aiVectorizationService.backfillDatabaseWithEmbeddings();
            } catch (Throwable e) {
                log.error("Failed during AI vectorization backfill stream", e);
            }
        }).start();

        return ResponseEntity.ok("Vectorization started in the background. Check server logs for progress!");
    }
}
