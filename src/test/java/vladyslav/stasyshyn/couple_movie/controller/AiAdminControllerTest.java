package vladyslav.stasyshyn.couple_movie.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import vladyslav.stasyshyn.couple_movie.ai.embedding.EmbeddingProperties;
import vladyslav.stasyshyn.couple_movie.ai.embedding.ReembedResult;
import vladyslav.stasyshyn.couple_movie.ai.embedding.ReembedRunner;
import vladyslav.stasyshyn.couple_movie.service.AiVectorizationService;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** D-01, Phase 3 item 5: the re-embed is single-flight; a second call while one runs gets 409 and starts nothing. */
class AiAdminControllerTest {

    private static EmbeddingProperties props(boolean onStartup) {
        return new EmbeddingProperties("m@1", onStartup, 64, Duration.ofMinutes(5));
    }

    @Test
    void secondBackfillWhileRunningIsRejected() throws Exception {
        AiVectorizationService service = mock(AiVectorizationService.class);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        ReembedResult done = new ReembedResult("m@1", 3, 0, 0, true);
        doAnswer(inv -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return done;
        }).doAnswer(inv -> {
            finished.countDown();
            return done;
        }).when(service).reembedCatalogue();

        ReembedRunner runner = new ReembedRunner(service, props(false));
        AiAdminController controller = new AiAdminController(runner, service);

        assertThat(controller.triggerVectorBackfill().getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(controller.triggerVectorBackfill().getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        release.countDown();
        // Once the first run ends, a new one is allowed again.
        HttpStatus next = null;
        for (int i = 0; i < 50 && next != HttpStatus.ACCEPTED; i++) {
            next = (HttpStatus) controller.triggerVectorBackfill().getStatusCode();
            if (next != HttpStatus.ACCEPTED) {
                Thread.sleep(50);
            }
        }
        assertThat(next).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        verify(service, times(2)).reembedCatalogue();
        assertThat(runner.lastResult()).isEqualTo(done);
    }

    @Test
    void statusReportsCoverageOfTheCurrentModel() {
        AiVectorizationService service = mock(AiVectorizationService.class);
        when(service.modelId()).thenReturn("m@1");
        when(service.embeddedCount()).thenReturn(40L);
        when(service.pendingCount()).thenReturn(10L);
        AiAdminController controller = new AiAdminController(new ReembedRunner(service, props(false)), service);

        assertThat(controller.status()).isEqualTo(new AiAdminController.EmbeddingStatus("m@1", 40, 10, false, null));
    }

    @Test
    void startupFlagStartsOneRunAndIsOffByDefault() throws Exception {
        AiVectorizationService service = mock(AiVectorizationService.class);
        CountDownLatch ran = new CountDownLatch(1);
        doAnswer(inv -> {
            ran.countDown();
            return null;
        }).when(service).reembedCatalogue();

        new ReembedRunner(service, props(false)).startOnReadyIfEnabled();
        Thread.sleep(100);
        verify(service, times(0)).reembedCatalogue();

        new ReembedRunner(service, props(true)).startOnReadyIfEnabled();
        assertThat(ran.await(5, TimeUnit.SECONDS)).isTrue();
    }
}
