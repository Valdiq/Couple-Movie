package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** IMP-06: Vertex location and model names come from AI_CHAT_MODEL, AI_ROUTER_MODEL and VERTEX_AI_LOCATION. */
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
    void defaultsKeepTheCurrentModel() throws Exception {
        StandardEnvironment env = environment(Map.of());
        assertThat(env.getProperty("spring.ai.vertex.ai.gemini.chat.options.model")).isEqualTo("gemini-2.5-flash");
        assertThat(env.getProperty("app.ai.router-model")).isEqualTo("gemini-2.5-flash-lite");
    }
}
