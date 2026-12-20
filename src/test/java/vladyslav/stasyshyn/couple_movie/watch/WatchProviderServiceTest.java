package vladyslav.stasyshyn.couple_movie.watch;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.translation.TranslationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WatchProviderServiceTest {

    private static final WatchProperties PROPS = new WatchProperties(Duration.ofHours(24), Duration.ofHours(24),
            Duration.ofSeconds(3), 5, 30);
    private static final TranslationProperties TMDB = new TranslationProperties("http://127.0.0.1:9", 40,
            Duration.ofSeconds(10), 3, 100, false, "m", 20, 8192, 1000, 0.5, 0.1, 0.4);

    @Test
    void withoutATmdbKeyNothingIsFetchedAndTheFilmShowsNoProviders() {
        WatchProviderRepository repo = mock(WatchProviderRepository.class);
        TmdbWatchClient client = mock(TmdbWatchClient.class);
        when(client.enabled()).thenReturn(false);
        when(repo.movieExists("tt0111161")).thenReturn(true);
        when(repo.find(anyString(), anyString())).thenReturn(Optional.empty());
        WatchProviderService service = new WatchProviderService(repo, client, PROPS, new ObjectMapper());

        var answer = service.forFilm("tt0111161", null, "pl");
        assertThat(answer.available()).isFalse();
        assertThat(answer.country()).isEqualTo("PL");
        assertThat(service.catalog(user(), null).available()).isFalse();
        verify(client, never()).find(anyString());
        verify(client, never()).providers(any());
        verify(client, never()).catalog(anyString());
    }

    @Test
    void placeholderOrBlankKeyMeansDisabledAndTransportErrorsNeverCarryTheKey() {
        assertThat(new TmdbWatchClient(RestClient.builder(), TMDB, PROPS, "placeholder").enabled()).isFalse();
        assertThat(new TmdbWatchClient(RestClient.builder(), TMDB, PROPS, "").enabled()).isFalse();
        TmdbWatchClient client = new TmdbWatchClient(RestClient.builder(), TMDB, PROPS, "fake-key-xyz");
        assertThat(client.enabled()).isTrue();
        // Port 9 is closed: a transport error whose own message would name the URL with the key.
        assertThatThrownBy(() -> client.find("tt0111161"))
                .isInstanceOf(TmdbWatchClient.TmdbUnavailableException.class)
                .satisfies(e -> {
                    assertThat(e.getMessage()).doesNotContain("fake-key-xyz");
                    assertThat(e.getCause()).isNull();
                });
    }

    @Test
    void onlyTmdbLinksAndLogoPathsAreKept() {
        assertThat(WatchProviderService.safeLink("https://www.themoviedb.org/movie/1/watch?locale=US")).isNotNull();
        assertThat(WatchProviderService.safeLink("https://evil.example/")).isNull();
        assertThat(WatchProviderService.safeLink("javascript:alert(1)")).isNull();
        assertThat(WatchProviderService.logoUrl("/abc_DEF-1.jpg")).isEqualTo("https://image.tmdb.org/t/p/w92/abc_DEF-1.jpg");
        assertThat(WatchProviderService.logoUrl("/../x.jpg")).isNull();
        assertThat(WatchProviderService.logoPath("https://image.tmdb.org/t/p/w92/a.png")).isEqualTo("/a.png");
        assertThat(WatchProviderService.logoPath("https://evil.example/a.png")).isNull();
    }

    @Test
    void myServicesFilterKeepsEverythingWhenThePersonHasNoServices() {
        WatchProviderRepository repo = mock(WatchProviderRepository.class);
        when(repo.services(1L)).thenReturn(List.of());
        WatchProviderService service = new WatchProviderService(repo, mock(TmdbWatchClient.class), PROPS,
                new ObjectMapper());
        assertThat(service.available(List.of("tt1", "tt2"), user(), null)).containsExactly("tt1", "tt2");
    }

    private static User user() {
        User u = new User();
        u.setId(1L);
        return u;
    }
}
