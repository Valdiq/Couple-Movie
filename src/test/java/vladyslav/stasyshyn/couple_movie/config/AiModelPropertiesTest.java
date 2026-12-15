package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    void embeddingModelTokenizerAndModelIdComeFromEnvironmentVariables() throws Exception {
        StandardEnvironment env = environment(Map.of(
                "AI_EMBEDDING_MODEL_URI", "file:/app/models/x/model.onnx",
                "AI_EMBEDDING_TOKENIZER_URI", "file:/app/models/x/tokenizer.json",
                "AI_EMBEDDING_MODEL_ID", "x@1",
                "AI_REEMBED_ON_STARTUP", "true"));
        assertThat(env.getProperty("spring.ai.embedding.transformer.onnx.model-uri")).isEqualTo("file:/app/models/x/model.onnx");
        assertThat(env.getProperty("spring.ai.embedding.transformer.tokenizer.uri")).isEqualTo("file:/app/models/x/tokenizer.json");
        assertThat(env.getProperty("app.ai.embedding.model-id")).isEqualTo("x@1");
        assertThat(env.getProperty("app.ai.embedding.reembed-on-startup")).isEqualTo("true");
    }

    /** Phase 3 item 5: the defaults, the Dockerfile and the stored model label all name the same pinned revision. */
    @Test
    void embeddingDefaultsArePinnedToTheDockerfileRevision() throws Exception {
        String dockerfile = Files.readString(Path.of("Dockerfile"));
        Matcher m = Pattern.compile("(?m)^ARG EMBEDDING_MODEL_REVISION=([0-9a-f]{40})$").matcher(dockerfile);
        assertThat(m.find()).as("Dockerfile pins a 40-char commit").isTrue();
        String revision = m.group(1);
        assertThat(dockerfile).contains("AI_EMBEDDING_MODEL_ID=paraphrase-multilingual-MiniLM-L12-v2@${EMBEDDING_MODEL_REVISION}");

        StandardEnvironment env = environment(Map.of());
        String base = "https://huggingface.co/sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2/resolve/" + revision;
        assertThat(env.getProperty("spring.ai.embedding.transformer.onnx.model-uri")).isEqualTo(base + "/onnx/model.onnx");
        assertThat(env.getProperty("spring.ai.embedding.transformer.tokenizer.uri")).isEqualTo(base + "/tokenizer.json");
        assertThat(env.getProperty("app.ai.embedding.model-id")).isEqualTo("paraphrase-multilingual-MiniLM-L12-v2@" + revision);
        assertThat(env.getProperty("app.ai.embedding.reembed-on-startup")).isEqualTo("false");
        // Same vector size as vector_store.embedding (V1), so the column stays.
        assertThat(env.getProperty("spring.ai.vectorstore.pgvector.dimensions")).isEqualTo("384");
        assertThat(env.getProperty("spring.ai.embedding.transformer.tokenizer.options.maxLength")).isEqualTo("128");
        assertThat(env.getProperty("spring.ai.embedding.transformer.tokenizer.options.truncation")).isEqualTo("true");
    }
}
