package vladyslav.stasyshyn.couple_movie.ai.embedding;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Phase 3 item 5: catalogue embedding settings, bound from {@code app.ai.embedding}. The ONNX model and its
 * tokenizer themselves are Spring AI settings ({@code spring.ai.embedding.transformer.*}).
 *
 * @param modelId           version label stored with every vector ({@code metadata.embedding_model}); change it
 *                          whenever the model or tokenizer changes, so old and new vectors are never compared
 * @param reembedOnStartup  start the resumable re-embed once the app is ready (one instance only)
 * @param batchSize         films embedded and written per batch
 * @param coverageCacheTtl  how long "is the whole catalogue embedded with the current model" is cached
 */
@ConfigurationProperties(prefix = "app.ai.embedding")
public record EmbeddingProperties(
        @DefaultValue("paraphrase-multilingual-MiniLM-L12-v2") String modelId,
        @DefaultValue("false") boolean reembedOnStartup,
        @DefaultValue("64") int batchSize,
        @DefaultValue("5m") Duration coverageCacheTtl) {

    public EmbeddingProperties {
        if (modelId == null || modelId.isBlank()) {
            throw new IllegalArgumentException("app.ai.embedding.model-id must not be blank");
        }
        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException("app.ai.embedding.batch-size must be 1 to 1000");
        }
    }
}
