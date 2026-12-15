package vladyslav.stasyshyn.couple_movie.config;

import org.springframework.ai.model.transformers.autoconfigure.TransformersEmbeddingModelAutoConfiguration;
import org.springframework.ai.model.vertexai.autoconfigure.gemini.VertexAiGeminiChatAutoConfiguration;
import org.springframework.ai.vectorstore.pgvector.autoconfigure.PgVectorStoreAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.google.cloud.vertexai.VertexAI;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;
import vladyslav.stasyshyn.couple_movie.ai.llm.VertexLlmClient;
import org.springframework.context.annotation.Import;

@Configuration
@ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true", matchIfMissing = false)
// Order matters: VertexAiClientConfiguration registers its VertexAI bean (with request timeouts) first,
// so the auto-configuration's @ConditionalOnMissingBean VertexAI bean is skipped.
@Import({
        VertexAiClientConfiguration.class,
        VertexAiGeminiChatAutoConfiguration.class,
        TransformersEmbeddingModelAutoConfiguration.class,
        PgVectorStoreAutoConfiguration.class
})
public class AiConfiguration {

    /** IMP-16: the chat's model client (EU endpoint, deadlines and credentials from the VertexAI bean). */
    @Bean
    LlmClient llmClient(VertexAI vertexAi) {
        return new VertexLlmClient(vertexAi);
    }
}
