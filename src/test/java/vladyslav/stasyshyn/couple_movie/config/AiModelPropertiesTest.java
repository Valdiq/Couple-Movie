package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** IMP-06, IMP-11: Vertex location, endpoint and model names come from AI_CHAT_MODEL, AI_ROUTER_MODEL and VERTEX_AI_LOCATION. */
class AiModelPropertiesTest {

    private static StandardEnvironment environment(Map<String, Object> overrides) throws Exception {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("overrides", overrides));
        // The first document of application.yml holds the defaults; later documents are profile-specific.
        env.getPropertySources().addLast(new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml")).get(0));
        return env;
    }

    @Test
    void overridesComeFromEnvironmentVariables() throws Exception {
        StandardEnvironment env = environment(Map.of(
                "AI_CHAT_MODEL", "chat-model-x", "AI_ROUTER_MODEL", "router-model-y", "VERTEX_AI_LOCATION", "eu"));
        assertThat(env.getProperty("spring.ai.vertex.ai.gemini.chat.options.model")).isEqualTo("chat-model-x");
        assertThat(env.getProperty("app.ai.router-model")).isEqualTo("router-model-y");
        assertThat(env.getProperty("spring.ai.vertex.ai.gemini.location")).isEqualTo("eu");
    }

    @Test
    void defaultsUseTheEuMultiRegionAndGemini35() throws Exception {
        StandardEnvironment env = environment(Map.of());
        assertThat(env.getProperty("spring.ai.vertex.ai.gemini.location")).isEqualTo("eu");
        assertThat(env.getProperty("spring.ai.vertex.ai.gemini.api-endpoint")).isEqualTo("aiplatform.eu.rep.googleapis.com");
        assertThat(env.getProperty("spring.ai.vertex.ai.gemini.chat.options.model")).isEqualTo("gemini-3.5-flash");
        assertThat(env.getProperty("app.ai.router-model")).isEqualTo("gemini-3.5-flash-lite");
        assertThat(env.getProperty("app.ai.request-timeout")).isEqualTo("60s");
    }

    @Test
    void endpointAndTimeoutAreOverridable() throws Exception {
        StandardEnvironment env = environment(Map.of(
                "VERTEX_AI_LOCATION", "europe-west4", "VERTEX_AI_API_ENDPOINT", "", "AI_REQUEST_TIMEOUT", "5s"));
        assertThat(env.getProperty("spring.ai.vertex.ai.gemini.location")).isEqualTo("europe-west4");
        // Empty endpoint: the SDK derives <location>-aiplatform.googleapis.com itself.
        assertThat(env.getProperty("spring.ai.vertex.ai.gemini.api-endpoint")).isEmpty();
        assertThat(env.getProperty("app.ai.request-timeout")).isEqualTo("5s");
    }

    @Test
    void embeddingModelComesFromTheImagePathAndTokenizerFromTheClasspath() throws Exception {
        StandardEnvironment env = environment(Map.of(
                "AI_EMBEDDING_MODEL_URI", "file:/app/models/all-MiniLM-L6-v2/model.onnx"));
        assertThat(env.getProperty("spring.ai.embedding.transformer.onnx.model-uri"))
                .isEqualTo("file:/app/models/all-MiniLM-L6-v2/model.onnx");
        String tokenizer = env.getProperty("spring.ai.embedding.transformer.tokenizer.uri");
        assertThat(tokenizer).startsWith("classpath:");
        assertThat(new ClassPathResource(tokenizer.substring("classpath:".length())).exists()).isTrue();
    }

    @Test
    void embeddingModelDefaultIsPinnedToTheSpringAiRelease() throws Exception {
        // Same file the Dockerfile bakes in (sha256 checked there), so stored vectors stay compatible.
        assertThat(environment(Map.of()).getProperty("spring.ai.embedding.transformer.onnx.model-uri"))
                .contains("/spring-ai/v1.1.8/").endsWith("all-MiniLM-L6-v2/model.onnx");
    }
}
