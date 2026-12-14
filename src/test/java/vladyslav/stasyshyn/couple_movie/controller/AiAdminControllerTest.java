package vladyslav.stasyshyn.couple_movie.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import vladyslav.stasyshyn.couple_movie.service.AiVectorizationService;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** D-01: the backfill is single-flight; a second call while one runs gets 409 and starts nothing. */
class AiAdminControllerTest {

    @Test
    void secondBackfillWhileRunningIsRejected() throws Exception {
        AiVectorizationService service = mock(AiVectorizationService.class);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        doAnswer(inv -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return null;
        }).doAnswer(inv -> {
            finished.countDown();
            return null;
        }).when(service).backfillDatabaseWithEmbeddings();

        AiAdminController controller = new AiAdminController(service);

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
        verify(service, times(2)).backfillDatabaseWithEmbeddings();
    }
}
