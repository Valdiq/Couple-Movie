package vladyslav.stasyshyn.couple_movie.series;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** F-10: runs the popular series import in the background, at most one run per instance, with a cooperative stop. */
@Component
@Slf4j
public class SeriesImportRunner {

    /** The current or last run on this instance. {@code finishedAt} is null while it runs. */
    public record Run(SeriesService.ImportResult result, Instant startedAt, Instant finishedAt) {
    }

    private final SeriesService service;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final AtomicReference<Run> last = new AtomicReference<>();

    public SeriesImportRunner(SeriesService service) {
        this.service = service;
    }

    /** Starts an import of {@code pages} pages; false if one is already running on this instance. */
    public boolean start(int pages) {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        stopRequested.set(false);
        Instant started = Instant.now();
        last.set(new Run(new SeriesService.ImportResult(pages, 0, 0, 0, 0, 0, 0, null), started, null));
        Thread worker = new Thread(() -> {
            SeriesService.ImportResult result = null;
            try {
                result = service.importPopular(pages, stopRequested::get,
                        progress -> last.set(new Run(progress, started, null)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Throwable e) {
                log.error("Series import failed", e);
            } finally {
                SeriesService.ImportResult done = result != null ? result : withReason(last.get().result());
                last.set(new Run(done, started, Instant.now()));
                running.set(false);
            }
        }, "series-import");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
        return true;
    }

    public boolean stop() {
        if (!running.get()) {
            return false;
        }
        stopRequested.set(true);
        return true;
    }

    public boolean isRunning() {
        return running.get();
    }

    public Run lastRun() {
        return last.get();
    }

    private static SeriesService.ImportResult withReason(SeriesService.ImportResult r) {
        return new SeriesService.ImportResult(r.pages(), r.pagesDone(), r.seen(), r.added(), r.updated(), r.skipped(),
                r.failed(), "The import failed; see the logs.");
    }
}
