package vladyslav.stasyshyn.couple_movie.config;

import org.springframework.ai.autoconfigure.transformers.TransformersEmbeddingModelAutoConfiguration;
import org.springframework.ai.autoconfigure.vectorstore.pgvector.PgVectorStoreAutoConfiguration;
import org.springframework.ai.autoconfigure.vertexai.gemini.VertexAiGeminiAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
@Import({
        VertexAiGeminiAutoConfiguration.class,
        TransformersEmbeddingModelAutoConfiguration.class,
        PgVectorStoreAutoConfiguration.class
})
public class AiConfiguration {
}
