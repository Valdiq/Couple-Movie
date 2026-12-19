package vladyslav.stasyshyn.couple_movie.push;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.ServiceUnavailableException;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** F-05: without VAPID keys push is off cleanly: nothing is sent, nothing stored, and the browser is told why. */
class PushDisabledTest {

    private final PushProperties off = new PushProperties("", "", "", List.of("fcm.googleapis.com"), 10,
            Duration.ofHours(1), Duration.ofSeconds(1), false);

    @Test
    void noKeysMeansNoSubscribeAndNoSend() {
        PushRepository repo = mock(PushRepository.class);
        PushGateway gateway = mock(PushGateway.class);
        PushService service = new PushService(repo, off);

        assertThat(service.config()).isEqualTo(new PushService.Config(false, null));
        assertThatThrownBy(() -> service.subscribe(new User(), new PushService.SubscribeRequest(
                "https://fcm.googleapis.com/x", new PushService.SubscribeRequest.Keys("a", "b"), "en")))
                .isInstanceOf(ServiceUnavailableException.class);

        new PushNotifier(repo, gateway, off, new ObjectMapper())
                .notify(1L, PushCategory.LIVE_MATCH, Map.of("title", "x"), "/", null);
        verifyNoInteractions(repo, gateway);
    }

    @Test
    void onlyAllowedPushServiceHostsAreAccepted() {
        PushProperties props = new PushProperties("k", "k", "mailto:a@b.c",
                List.of("fcm.googleapis.com", ".push.services.mozilla.com"), 10, Duration.ofHours(1), Duration.ofSeconds(1), false);
        assertThat(props.allowsEndpoint("https://fcm.googleapis.com/fcm/send/abc")).isTrue();
        assertThat(props.allowsEndpoint("https://FCM.googleapis.com:443/x")).isTrue();
        assertThat(props.allowsEndpoint("https://updates.push.services.mozilla.com/wpush/v2/x")).isTrue();
        assertThat(props.allowsEndpoint("https://push.services.mozilla.com/x")).isFalse();
        assertThat(props.allowsEndpoint("https://evilpush.services.mozilla.com.example/x")).isFalse();
        assertThat(props.allowsEndpoint("https://169.254.169.254/latest")).isFalse();
        assertThat(props.allowsEndpoint(null)).isFalse();
        assertThat(props.allowsEndpoint("https://fcm.googleapis.com/" + "a".repeat(1100))).isFalse();
    }

    @Test
    void keysAndLanguagesAreNormalised() {
        assertThat(PushService.key("AAAAAAAAAAAAAAAAAAAAAA==", 16)).isEqualTo("AAAAAAAAAAAAAAAAAAAAAA");
        assertThat(PushService.key("AAAA", 16)).isNull();
        assertThat(PushService.key("***", 16)).isNull();
        assertThat(PushService.language("pt-PT")).isEqualTo("pt-BR");
        assertThat(PushService.language("uk-UA")).isEqualTo("uk");
        assertThat(PushService.language("zz")).isEqualTo("en");
        assertThat(PushService.language(null)).isEqualTo("en");
    }
}
