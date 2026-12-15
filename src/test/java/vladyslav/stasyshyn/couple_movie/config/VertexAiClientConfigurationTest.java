package vladyslav.stasyshyn.couple_movie.config;

import com.google.cloud.vertexai.VertexAI;
import com.google.cloud.vertexai.api.PredictionServiceSettings;
import org.junit.jupiter.api.Test;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.ai.model.vertexai.autoconfigure.gemini.VertexAiGeminiChatAutoConfiguration;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryAutoConfiguration;
import org.springframework.ai.vertexai.gemini.VertexAiGeminiChatModel;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** IMP-11: the Vertex AI client used by the chat model has the EU endpoint and a deadline on every call. */
class VertexAiClientConfigurationTest {

    /** Same import order as {@link AiConfiguration} (the embedding and vector store parts need a model and a DB). */
    @Configuration(proxyBeanMethods = false)
    @Import({VertexAiClientConfiguration.class, VertexAiGeminiChatAutoConfiguration.class})
    static class GeminiOnly {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ToolCallingAutoConfiguration.class, SpringAiRetryAutoConfiguration.class))
            .withUserConfiguration(GeminiOnly.class)
            .withPropertyValues(
                    "spring.ai.vertex.ai.gemini.project-id=test-project",
                    "spring.ai.vertex.ai.gemini.location=eu",
                    "spring.ai.vertex.ai.gemini.api-endpoint=aiplatform.eu.rep.googleapis.com",
                    "spring.ai.vertex.ai.gemini.chat.options.model=gemini-3.5-flash",
                    "app.ai.request-timeout=7s");

    @Test
    void ourClientReplacesTheAutoConfiguredOne() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(VertexAI.class);
            assertThat(context).hasSingleBean(VertexAiGeminiChatModel.class);
            String beanName = context.getBeanNamesForType(VertexAI.class)[0];
            assertThat(context.getBeanFactory().getBeanDefinition(beanName).getResourceDescription())
                    .contains(VertexAiClientConfiguration.class.getSimpleName());
            VertexAI vertexAi = context.getBean(VertexAI.class);
            assertThat(vertexAi.getLocation()).isEqualTo("eu");
            assertThat(vertexAi.getApiEndpoint()).isEqualTo("aiplatform.eu.rep.googleapis.com");
        });
    }

    @Test
    void everyGeminiCallHasTheConfiguredDeadline() {
        runner.run(context -> {
            PredictionServiceSettings settings = VertexAiClientConfiguration.predictionSettings(
                    context.getBean(VertexAI.class), Duration.ofSeconds(7));
            assertThat(settings.getEndpoint()).isEqualTo("aiplatform.eu.rep.googleapis.com:443");
            assertThat(settings.generateContentSettings().getRetrySettings().getTotalTimeoutDuration())
                    .isEqualTo(Duration.ofSeconds(7));
            assertThat(settings.streamGenerateContentSettings().getRetrySettings().getTotalTimeoutDuration())
                    .isEqualTo(Duration.ofSeconds(7));
        });
    }
}
