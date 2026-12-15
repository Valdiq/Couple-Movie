package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** IMP-05 body cap, with the larger limit for the F-04 import upload. */
class RequestBodyLimitFilterTest {

    private final RequestBodyLimitFilter filter =
            new RequestBodyLimitFilter(100, Map.of("/api/v1/import/preview", 1000L));

    private int status(String path, int length) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setContent(new byte[length]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void theImportUploadHasItsOwnLimitAndEverythingElseKeepsTheDefault() throws Exception {
        assertThat(status("/api/v1/favorites", 100)).isEqualTo(200);
        assertThat(status("/api/v1/favorites", 101)).isEqualTo(413);
        assertThat(status("/api/v1/import/preview", 1000)).isEqualTo(200);
        assertThat(status("/api/v1/import/preview", 1001)).isEqualTo(413);
        assertThat(status("/api/v1/import/x/confirm", 101)).isEqualTo(413);
    }
}
