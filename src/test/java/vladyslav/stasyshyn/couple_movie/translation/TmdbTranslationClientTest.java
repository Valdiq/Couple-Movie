package vladyslav.stasyshyn.couple_movie.translation;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TmdbTranslationClientTest {

    private static final String FAKE_KEY = "fake-tmdb-key-123";

    @Test
    void transportErrorsNeverCarryTheApiKey() {
        // Port 9 (discard) is closed: the call fails before any HTTP answer, with the request URL in the message.
        TranslationProperties props = new TranslationProperties("http://127.0.0.1:9", 40, Duration.ofSeconds(10), 3,
                100, false, "m", 20, 8192, 1000, 0.5, 0.1, 0.4);
        TmdbTranslationClient client = new TmdbTranslationClient(RestClient.builder(), props, FAKE_KEY,
                new WindowRateLimiter(40, Duration.ofSeconds(10)), ms -> { });

        assertThatThrownBy(() -> client.find("tt0111161"))
                .isInstanceOf(IllegalStateException.class)
                .satisfies(e -> {
                    assertThat(e.getMessage()).doesNotContain(FAKE_KEY);
                    assertThat(e.getCause()).isNull();
                });
    }

    @Test
    void retryAfterIsCappedAndBacksOffWithoutIt() {
        assertThat(TmdbTranslationClient.retryAfterMillis("3", 0)).isEqualTo(3000);
        assertThat(TmdbTranslationClient.retryAfterMillis("9999", 0)).isEqualTo(60_000);
        assertThat(TmdbTranslationClient.retryAfterMillis(null, 2)).isEqualTo(4000);
    }
}
