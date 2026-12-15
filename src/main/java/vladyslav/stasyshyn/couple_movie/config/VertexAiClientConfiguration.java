package vladyslav.stasyshyn.couple_movie.config;

import com.google.api.gax.core.CredentialsProvider;
import com.google.api.gax.rpc.FixedHeaderProvider;
import com.google.cloud.vertexai.Transport;
import com.google.cloud.vertexai.VertexAI;
import com.google.cloud.vertexai.api.PredictionServiceClient;
import com.google.cloud.vertexai.api.PredictionServiceSettings;
import org.springframework.ai.model.vertexai.autoconfigure.gemini.VertexAiGeminiConnectionProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;

/**
 * IMP-11: the Vertex AI client with a deadline on every Gemini call (the SDK default is none, so a stuck
 * call would hold a request thread forever). Not a component: {@link AiConfiguration} imports it before
 * {@code VertexAiGeminiChatAutoConfiguration}, whose own {@code VertexAI} bean is
 * {@code @ConditionalOnMissingBean} and therefore steps aside. Endpoint, credentials and headers are the
 * ones the SDK itself would use.
 */
class VertexAiClientConfiguration {

    @Bean
    VertexAI vertexAi(VertexAiGeminiConnectionProperties properties,
                      @Value("${app.ai.request-timeout:60s}") String requestTimeoutValue) throws IOException {
        Duration requestTimeout = DurationStyle.detectAndParse(requestTimeoutValue);
        // The first instance only resolves endpoint, headers and credentials the way the SDK does.
        VertexAI connection = builder(properties).build();
        return builder(properties)
                .setPredictionClientSupplier(() -> createClient(predictionSettings(connection, requestTimeout)))
                .build();
    }

    static PredictionServiceSettings predictionSettings(VertexAI connection, Duration requestTimeout) {
        try {
            PredictionServiceSettings.Builder settings = connection.getTransport() == Transport.REST
                    ? PredictionServiceSettings.newHttpJsonBuilder()
                    : PredictionServiceSettings.newBuilder();
            CredentialsProvider credentials = connection::getCredentials;
            settings.setEndpoint(connection.getApiEndpoint() + ":443")
                    .setCredentialsProvider(credentials)
                    .setHeaderProvider(FixedHeaderProvider.create(connection.getHeaders()));
            settings.generateContentSettings().setSimpleTimeoutNoRetriesDuration(requestTimeout);
            settings.streamGenerateContentSettings().setSimpleTimeoutNoRetriesDuration(requestTimeout);
            return settings.build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static PredictionServiceClient createClient(PredictionServiceSettings settings) {
        try {
            return PredictionServiceClient.create(settings);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create the Vertex AI client", e);
        }
    }

    private static VertexAI.Builder builder(VertexAiGeminiConnectionProperties properties) throws IOException {
        VertexAI.Builder builder = new VertexAI.Builder()
                .setProjectId(properties.getProjectId())
                .setLocation(properties.getLocation())
                .setTransport(Transport.valueOf(properties.getTransport().name()));
        if (StringUtils.hasText(properties.getApiEndpoint())) {
            builder.setApiEndpoint(properties.getApiEndpoint());
        }
        if (properties.getScopes() != null && !properties.getScopes().isEmpty()) {
            builder.setScopes(properties.getScopes());
        }
        if (properties.getCredentialsUri() != null) {
            try (var in = properties.getCredentialsUri().getInputStream()) {
                builder.setCredentials(com.google.auth.oauth2.GoogleCredentials.fromStream(in));
            }
        }
        return builder;
    }
}
