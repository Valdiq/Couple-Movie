package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** D-02: the app must refuse to start with a missing, weak or publicly known JWT secret. */
public class JwtServiceSecretTest {

    // The published tutorial key that used to be the in-code fallback. Kept only to prove it is rejected.
    public static final String PUBLISHED_FALLBACK_KEY = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970"; // gitleaks:allow

    private static JwtService withSecret(String secret) {
        JwtService service = new JwtService();
        ReflectionTestUtils.setField(service, "secretKey", secret);
        ReflectionTestUtils.setField(service, "jwtExpiration", 60_000L);
        return service;
    }

    @Test
    void rejectsMissingSecret() {
        assertThatThrownBy(() -> withSecret("").validateSecret()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> withSecret(null).validateSecret()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsPublishedFallbackKeyInAnyCase() {
        assertThatThrownBy(() -> withSecret(PUBLISHED_FALLBACK_KEY).validateSecret())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("publicly known");
        assertThatThrownBy(() -> withSecret(PUBLISHED_FALLBACK_KEY.toLowerCase()).validateSecret())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsShortSecret() {
        assertThatThrownBy(() -> withSecret("c2hvcnQ=").validateSecret())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }

    @Test
    void acceptsRandom256BitSecret() {
        assertThatCode(() -> withSecret("dGVzdC1vbmx5LWp3dC1zaWduaW5nLWtleS1ub3QtYS1yZWFsLXNlY3JldCE=").validateSecret())
                .doesNotThrowAnyException();
    }
}
