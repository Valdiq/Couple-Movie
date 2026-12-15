package vladyslav.stasyshyn.couple_movie.ai.embedding;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import vladyslav.stasyshyn.couple_movie.service.AiVectorizationService;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs {@link AiVectorizationService#reembedCatalogue()} in the background, at most one run per instance.
 * Started by an admin ({@code POST /api/admin/ai/backfill-vectors}) or once at startup when
 * {@code app.ai.embedding.reembed-on-startup} is true.
 */
@Component
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@Slf4j
public class ReembedRunner {

    private final AiVectorizationService vectorization;
    private final EmbeddingProperties properties;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicReference<ReembedResult> lastResult = new AtomicReference<>();

    public ReembedRunner(AiVectorizationService vectorization, EmbeddingProperties properties) {
        this.vectorization = vectorization;
        this.properties = properties;
    }

    /** Starts a run in the background; false if one is already running on this instance. */
    public boolean start() {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        Thread worker = new Thread(() -> {
            try {
                lastResult.set(vectorization.reembedCatalogue());
            } catch (Throwable e) {
                log.error("Re-embed failed", e);
            } finally {
                running.set(false);
            }
        }, "ai-reembed");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
        return true;
    }

    public boolean isRunning() {
        return running.get();
    }

    /** Result of the last finished run on this instance, or null. */
    public ReembedResult lastResult() {
        return lastResult.get();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startOnReadyIfEnabled() {
        if (properties.reembedOnStartup()) {
            log.info("AI_REEMBED_ON_STARTUP is on: starting the catalogue re-embed for model {}.", properties.modelId());
            start();
        }
    }
}
