package vladyslav.stasyshyn.couple_movie.translation;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillService.RunRequest;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillService.RunResult;
import vladyslav.stasyshyn.couple_movie.translation.TranslationBackfillService.RunStats;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** F-13: runs the translation backfill in the background, at most one run per instance, with a cooperative stop. */
@Component
@Slf4j
public class TranslationBackfillRunner {

    private final TranslationBackfillService service;
    private final TranslationProperties props;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final AtomicReference<RunStats> current = new AtomicReference<>();

    public TranslationBackfillRunner(TranslationBackfillService service, TranslationProperties props) {
        this.service = service;
        this.props = props;
    }

    /** Starts a run in the background; false if one is already running on this instance. */
    public boolean start(RunRequest request) {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        stopRequested.set(false);
        RunStats stats = new RunStats(request);
        current.set(stats);
        Thread worker = new Thread(() -> {
            try {
                service.run(stats, stopRequested::get);
            } catch (Throwable e) {
                log.error("Translation backfill failed", e);
            } finally {
                running.set(false);
            }
        }, "translation-backfill");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
        return true;
    }

    /** Asks the running backfill to stop after the current film or batch; false when none is running. */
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

    /** The current or last run on this instance, or null. */
    public RunResult lastRun() {
        RunStats stats = current.get();
        return stats == null ? null : stats.snapshot(props);
    }
}
