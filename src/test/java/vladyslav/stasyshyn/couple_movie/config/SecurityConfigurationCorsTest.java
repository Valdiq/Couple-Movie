package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityConfigurationCorsTest {

    @Test
    void onlyTheAppAddressMayCallTheApi() {
        assertThat(allowedOrigins("")).containsExactly("https://new.example");
    }

    @Test
    void thePreviousAddressKeepsWorkingWhileTheAppMoves() {
        assertThat(allowedOrigins("https://old.example")).containsExactly("https://new.example", "https://old.example");
    }

    private static List<String> allowedOrigins(String previousUrl) {
        SecurityConfiguration security = new SecurityConfiguration(null, null, null, null, null, null);
        ReflectionTestUtils.setField(security, "frontendUrl", "https://new.example");
        ReflectionTestUtils.setField(security, "previousFrontendUrl", previousUrl);
        return security.corsConfigurationSource().getCorsConfiguration(new MockHttpServletRequest("GET", "/api/v1/movies"))
                .getAllowedOrigins();
    }
}
