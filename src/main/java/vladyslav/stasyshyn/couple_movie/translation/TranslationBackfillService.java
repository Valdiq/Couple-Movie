package vladyslav.stasyshyn.couple_movie.translation;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.ai.SpendGuard;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;
import vladyslav.stasyshyn.couple_movie.translation.MovieTranslationRepository.AiGap;
import vladyslav.stasyshyn.couple_movie.translation.TmdbTranslationClient.TmdbAuthException;
import vladyslav.stasyshyn.couple_movie.translation.TmdbTranslationClient.TmdbTranslation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * F-13: the resumable translation backfill. Phase 1 asks TMDB (free) for every film not looked up yet, most voted
 * first: {@code /find} by IMDb id, then all translations in one call, stored for every supported language. Phase 2
 * machine-translates the plots TMDB lacks, only for the requested languages, within the run's token budget and the
 * daily AI budget (shared with the chat). Progress lives in the database, so a stopped run continues where it ended.
 */
@Service
@Slf4j
public class TranslationBackfillService {

    /** What to do in one run. */
    public record RunRequest(List<String> languages, int maxFilms, boolean ai) {
        public RunRequest {
            languages = List.copyOf(languages);
        }
    }

    /** Live counters of a run; {@link #snapshot()} is what the status endpoint shows. */
    public static final class RunStats {
        private final RunRequest request;
        private final Instant startedAt = Instant.now();
        private final AtomicInteger tmdbFilms = new AtomicInteger();
        private final AtomicInteger tmdbNotFound = new AtomicInteger();
        private final AtomicInteger tmdbFailed = new AtomicInteger();
        private final AtomicInteger translationsStored = new AtomicInteger();
        private final AtomicInteger aiPlots = new AtomicInteger();
        private final AtomicLong aiInputTokens = new AtomicLong();
        private final AtomicLong aiOutputTokens = new AtomicLong();
        private final AtomicReference<Double> aiEstimatedUsd = new AtomicReference<>(0.0);
        private final AtomicReference<String> phase = new AtomicReference<>("TMDB");
        private final AtomicReference<String> stopReason = new AtomicReference<>();
        private final AtomicReference<Instant> finishedAt = new AtomicReference<>();
        private volatile boolean complete;

        public RunStats(RunRequest request) {
            this.request = request;
        }

        public RunResult snapshot(TranslationProperties p) {
            long in = aiInputTokens.get();
            long out = aiOutputTokens.get();
            return new RunResult(startedAt, finishedAt.get(), request.languages(), request.maxFilms(), request.ai(),
                    phase.get(), tmdbFilms.get(), tmdbNotFound.get(), tmdbFailed.get(), translationsStored.get(),
                    aiPlots.get(), in + out, aiEstimatedUsd.get(), usd(p, in, out), complete, stopReason.get());
        }
    }

    /**
     * @param aiEstimatedUsd estimate made at the start for the AI gaps this run may fill
     * @param aiSpentUsd     from the tokens actually used, at the configured list prices
     * @param complete       nothing left to do for the requested languages
     * @param stopReason     why the run ended early (budget, stop, TMDB key), or null
     */
    public record RunResult(Instant startedAt, Instant finishedAt, List<String> languages, int maxFilms, boolean ai,
                            String phase, int tmdbFilms, int tmdbNotFound, int tmdbFailed, int translationsStored,
                            int aiPlots, long aiTokens, double aiEstimatedUsd, double aiSpentUsd, boolean complete,
                            String stopReason) {
    }

    private static final int MAX_CONSECUTIVE_AI_FAILURES = 3;

    private final MovieTranslationRepository repo;
    private final TmdbTranslationClient tmdb;
    private final TranslationProperties props;
    private final ObjectProvider<LlmClient> llm;
    private final SpendGuard spend;
    private final ObjectMapper json;

    public TranslationBackfillService(MovieTranslationRepository repo, TmdbTranslationClient tmdb,
                                      TranslationProperties props, ObjectProvider<LlmClient> llm, SpendGuard spend,
                                      ObjectMapper json) {
        this.repo = repo;
        this.tmdb = tmdb;
        this.props = props;
        this.llm = llm;
        this.spend = spend;
        this.json = json;
    }

    /** True when missing plots can be machine-translated (TRANSLATION_AI_ENABLED and AI_ENABLED, model available). */
    public boolean aiAvailable() {
        return props.aiEnabled() && llm.getIfAvailable() != null;
    }

    /** Runs to the end, a stop request, a budget or {@code maxFilms} per phase (and per language for the AI phase). */
    public void run(RunStats stats, BooleanSupplier stopRequested) {
        RunRequest req = stats.request;
        log.info("Translation backfill started: languages={} maxFilms={} ai={}", req.languages(), req.maxFilms(), req.ai());
        try {
            tmdbPhase(stats, stopRequested);
            boolean aiWanted = req.ai() && stats.stopReason.get() == null;
            if (aiWanted && !aiAvailable()) {
                stats.stopReason.set("AI gap fill skipped: AI is disabled (AI_ENABLED / TRANSLATION_AI_ENABLED)");
            } else if (aiWanted) {
                aiPhase(stats, stopRequested);
            }
            if (stats.stopReason.get() == null) {
                stats.complete = repo.pendingTmdbCount(props.maxAttempts()) == 0
                        && (!req.ai() || req.languages().stream()
                        .allMatch(l -> repo.aiGapSize(l, props.maxAttempts())[0] == 0));
            }
        } catch (TmdbAuthException e) {
            stats.stopReason.set(e.getMessage());
            log.error("Translation backfill stopped: {}", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stats.stopReason.set("interrupted");
        } finally {
            stats.phase.set("FINISHED");
            stats.finishedAt.set(Instant.now());
            RunResult r = stats.snapshot(props);
            log.info("Translation backfill finished: tmdbFilms={} notFound={} failed={} stored={} aiPlots={} "
                            + "aiTokens={} aiSpentUsd={} complete={} stopReason={}", r.tmdbFilms(), r.tmdbNotFound(),
                    r.tmdbFailed(), r.translationsStored(), r.aiPlots(), r.aiTokens(),
                    String.format(Locale.ROOT, "%.4f", r.aiSpentUsd()), r.complete(), r.stopReason());
        }
    }

    private void tmdbPhase(RunStats stats, BooleanSupplier stop) throws InterruptedException {
        int processed = 0;
        int max = stats.request.maxFilms();
        while (processed < max) {
            List<String> ids = repo.pendingTmdb(Math.min(props.batchSize(), max - processed), props.maxAttempts());
            if (ids.isEmpty()) {
                return;
            }
            for (String id : ids) {
                if (stop.getAsBoolean()) {
                    stats.stopReason.set("stopped by an admin");
                    return;
                }
                syncOne(id, stats);
                processed++;
            }
        }
    }

    private void syncOne(String imdbId, RunStats stats) throws InterruptedException {
        TmdbRef ref = repo.knownTmdbRef(imdbId);
        try {
            if (ref == null) {
                Optional<TmdbRef> found = tmdb.find(imdbId);
                if (found.isEmpty()) {
                    repo.markSync(imdbId, null, null, "NOT_FOUND", null);
                    stats.tmdbNotFound.incrementAndGet();
                    return;
                }
                ref = found.get();
            }
            List<TmdbTranslation> all = tmdb.translations(ref);
            List<MovieTranslation> rows = new ArrayList<>();
            for (String language : ContentLanguage.TRANSLATED) {
                pick(imdbId, language, all).ifPresent(rows::add);
            }
            repo.saveTmdb(rows);
            repo.markSync(imdbId, ref.id(), ref.type(), "DONE", null);
            stats.tmdbFilms.incrementAndGet();
            stats.translationsStored.addAndGet(rows.size());
        } catch (TmdbAuthException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("TMDB translations failed for {}: {}", imdbId, e.getMessage());
            repo.markSync(imdbId, ref == null ? null : ref.id(), ref == null ? null : ref.type(), "FAILED",
                    e.getClass().getSimpleName() + ": " + e.getMessage());
            stats.tmdbFailed.incrementAndGet();
        }
    }

    /**
     * The translation for one of our languages: the preferred region first (es-ES), each field filled from
     * other regions of the same language when blank there. Empty when TMDB has nothing for the language.
     */
    static Optional<MovieTranslation> pick(String imdbId, String language, List<TmdbTranslation> all) {
        ContentLanguage.TmdbCode code = ContentLanguage.tmdbCode(language);
        List<TmdbTranslation> candidates = all.stream()
                .filter(t -> code.language().equalsIgnoreCase(t.language()))
                .sorted(Comparator.comparing(t -> !code.region().equalsIgnoreCase(t.region())))
                .toList();
        String title = candidates.stream().map(TmdbTranslation::title).filter(s -> s != null).findFirst().orElse(null);
        String overview = candidates.stream().map(TmdbTranslation::overview).filter(s -> s != null).findFirst().orElse(null);
        String tagline = candidates.stream().map(TmdbTranslation::tagline).filter(s -> s != null).findFirst().orElse(null);
        if (title == null && overview == null && tagline == null) {
            return Optional.empty();
        }
        return Optional.of(new MovieTranslation(imdbId, language, title, overview, tagline,
                MovieTranslation.Source.TMDB));
    }

    private void aiPhase(RunStats stats, BooleanSupplier stop) {
        stats.phase.set("AI");
        RunRequest req = stats.request;
        long films = 0;
        long chars = 0;
        for (String language : req.languages()) {
            long[] size = repo.aiGapSize(language, props.maxAttempts());
            long n = Math.min(size[0], req.maxFilms());
            films += n;
            chars += size[0] == 0 ? 0 : size[1] * n / size[0];
        }
        long estimatedTokens = AiPlotTranslator.estimateTokens(chars, films);
        double estimate = usd(props, estimatedTokens * 2 / 5, estimatedTokens * 3 / 5);
        stats.aiEstimatedUsd.set(estimate);
        log.info("Translation backfill AI phase: {} plots to translate ({} chars) in {}, about {} tokens, "
                        + "estimated cost USD {} (run budget {} tokens; the daily AI budget also applies)",
                films, chars, req.languages(), estimatedTokens, String.format(Locale.ROOT, "%.2f", estimate),
                props.aiRunTokenBudget());

        AiPlotTranslator translator = new AiPlotTranslator(llm.getObject(), json, props.aiModel(),
                props.aiMaxOutputTokens());
        int failures = 0;
        for (String language : req.languages()) {
            Set<String> tried = new HashSet<>();
            while (tried.size() < req.maxFilms()) {
                if (stop.getAsBoolean()) {
                    stats.stopReason.set("stopped by an admin");
                    return;
                }
                if (stats.aiInputTokens.get() + stats.aiOutputTokens.get() >= props.aiRunTokenBudget()) {
                    stats.stopReason.set("AI run token budget reached");
                    return;
                }
                if (!spend.hasBudget(props.aiDailyBudgetShare())) {
                    stats.stopReason.set("daily AI budget reached");
                    return;
                }
                List<AiGap> gaps = repo.aiGaps(language,
                        Math.min(props.aiBatchSize(), req.maxFilms() - tried.size()), props.maxAttempts(), tried);
                if (gaps.isEmpty()) {
                    break;
                }
                gaps.forEach(g -> tried.add(g.imdbId()));
                try {
                    AiPlotTranslator.Batch batch = translator.translate(language, gaps);
                    spend.record(props.aiModel(), batch.inputTokens(), batch.outputTokens());
                    stats.aiInputTokens.addAndGet(batch.inputTokens());
                    stats.aiOutputTokens.addAndGet(batch.outputTokens());
                    batch.plots().forEach((id, plot) -> repo.saveAiOverview(id, language, plot));
                    stats.aiPlots.addAndGet(batch.plots().size());
                    failures = 0;
                } catch (RuntimeException e) {
                    log.warn("Plot translation into {} failed: {}", language, e.getMessage());
                    if (++failures >= MAX_CONSECUTIVE_AI_FAILURES) {
                        stats.stopReason.set("model failed " + failures + " times in a row");
                        return;
                    }
                }
            }
        }
    }

    static double usd(TranslationProperties p, long inputTokens, long outputTokens) {
        return inputTokens * p.aiInputUsdPerMillion() / 1_000_000d + outputTokens * p.aiOutputUsdPerMillion() / 1_000_000d;
    }
}
