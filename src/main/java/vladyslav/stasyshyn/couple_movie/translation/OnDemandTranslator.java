package vladyslav.stasyshyn.couple_movie.translation;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import vladyslav.stasyshyn.couple_movie.ai.SpendGuard;
import vladyslav.stasyshyn.couple_movie.ai.llm.LlmClient;
import vladyslav.stasyshyn.couple_movie.translation.MovieTranslationRepository.AiGap;
import vladyslav.stasyshyn.couple_movie.translation.TmdbTranslationClient.TmdbAuthException;
import vladyslav.stasyshyn.couple_movie.translation.TmdbTranslationClient.TmdbTranslation;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Translates the films people actually look at, the first time they are shown, instead of the whole catalogue at once
 * (the backfill), which would not fit the free database. Titles and plots come from TMDB (free); a plot TMDB lacks is
 * translated by the model, under the same budget share as the backfill. Results are stored, so each film is done once.
 * The request waits a short while; what is not ready by then shows in English and is there the next time.
 */
@Component
@Slf4j
public class OnDemandTranslator {

    /** Films looked up for one response; long lists (up to 1,000 films) fill in as pages are opened. */
    static final int MAX_FILMS = 40;
    /** Lookups mostly wait for TMDB; few enough that their short queries never crowd out the 5 database connections. */
    private static final int PARALLEL_LOOKUPS = 6;
    private static final int MAX_REMEMBERED = 2000;

    private final MovieTranslationRepository repo;
    private final TmdbTranslationClient tmdb;
    private final TranslationProperties props;
    private final ObjectProvider<LlmClient> llm;
    private final SpendGuard spend;
    private final ObjectMapper json;
    private final boolean enabled;
    private final Duration wait;

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore lookups = new Semaphore(PARALLEL_LOOKUPS);
    private final Map<String, CompletableFuture<Void>> running = new ConcurrentHashMap<>();
    /** Results the database refused (storage full): still shown, for as long as this instance lives. */
    private final Map<String, MovieTranslation> unsaved = remembered();
    /** Plots asked for on this instance, so an answer the parser dropped is not paid for again and again. */
    private final Map<String, Boolean> triedPlots = remembered();

    public OnDemandTranslator(MovieTranslationRepository repo, TmdbTranslationClient tmdb, TranslationProperties props,
                              ObjectProvider<LlmClient> llm, SpendGuard spend, ObjectMapper json,
                              @Value("${app.translation.on-demand:true}") boolean enabled,
                              @Value("${app.translation.on-demand-wait:3s}") Duration wait,
                              @Value("${app.tmdb.api-key:placeholder}") String apiKey) {
        this.repo = repo;
        this.tmdb = tmdb;
        this.props = props;
        this.llm = llm;
        this.spend = spend;
        this.json = json;
        this.enabled = enabled && !apiKey.isBlank() && !"placeholder".equals(apiKey);
        this.wait = wait;
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    /** {@code found} plus the translations of the other films, as far as they arrive in time. */
    Map<String, MovieTranslation> addMissing(Collection<String> imdbIds, String language,
                                             Map<String, MovieTranslation> found) {
        if (!enabled) {
            return found;
        }
        List<String> missing = imdbIds.stream().filter(id -> !found.containsKey(id)).limit(MAX_FILMS).toList();
        if (missing.isEmpty()) {
            return found;
        }
        try {
            List<CompletableFuture<Void>> jobs = repo.pendingTmdbAmong(missing, props.maxAttempts()).stream()
                    .filter(id -> !unsaved.containsKey(key(language, id)))
                    .map(id -> start("tmdb:" + id, () -> lookUp(id)))
                    .toList();
            Map<String, MovieTranslation> all = new HashMap<>(found);
            if (!jobs.isEmpty()) {
                await(jobs);
                all.putAll(repo.find(missing, language));
            }
            for (String id : missing) {
                MovieTranslation t = unsaved.get(key(language, id));
                if (t != null) {
                    all.putIfAbsent(id, t);
                }
            }
            return all;
        } catch (DataAccessException e) {
            log.warn("On-demand translation skipped: {}", e.getMessage());
            return found;
        }
    }

    /**
     * Starts the model on the plots these films lack in the language, once their TMDB lookup is done, and returns the
     * plots that arrive in time.
     *
     * @param waitForThem false to only start the work (long lists); the plots are there the next time
     */
    Map<String, String> plots(Collection<String> imdbIds, String language, boolean waitForThem) {
        if (!enabled || !props.aiEnabled() || imdbIds.isEmpty()) {
            return Map.of();
        }
        Map<String, String> out = new HashMap<>();
        try {
            List<AiGap> gaps = new ArrayList<>();
            List<CompletableFuture<Void>> jobs = new ArrayList<>();
            for (AiGap gap : repo.aiGapsAmong(imdbIds.stream().limit(MAX_FILMS).toList(), language, props.maxAttempts())) {
                MovieTranslation kept = unsaved.get(key(language, gap.imdbId()));
                CompletableFuture<Void> job = running.get(plotKey(language, gap.imdbId()));
                if (kept != null && kept.overview() != null) {
                    out.put(gap.imdbId(), kept.overview());
                } else if (job != null) {
                    jobs.add(job);
                } else if (!triedPlots.containsKey(key(language, gap.imdbId()))) {
                    gaps.add(gap);
                }
            }
            LlmClient model = gaps.isEmpty() ? null : llm.getIfAvailable();
            if (model != null && spend.hasBudget(props.aiDailyBudgetShare())) {
                for (int i = 0; i < gaps.size(); i += props.aiBatchSize()) {
                    List<AiGap> batch = List.copyOf(gaps.subList(i, Math.min(gaps.size(), i + props.aiBatchSize())));
                    jobs.add(startPlots(model, language, batch));
                }
            }
            if (waitForThem && !jobs.isEmpty()) {
                await(jobs);
                List<String> ids = List.copyOf(imdbIds);
                repo.find(ids, language).values().stream().filter(t -> t.overview() != null)
                        .forEach(t -> out.put(t.imdbId(), t.overview()));
                for (String id : ids) {
                    MovieTranslation t = unsaved.get(key(language, id));
                    if (t != null && t.overview() != null) {
                        out.putIfAbsent(id, t.overview());
                    }
                }
            }
        } catch (DataAccessException e) {
            log.warn("On-demand plots skipped: {}", e.getMessage());
        }
        return out;
    }

    private void lookUp(String imdbId) throws InterruptedException {
        lookups.acquire();
        TmdbRef ref = null;
        try {
            ref = repo.knownTmdbRef(imdbId);
            if (ref == null) {
                Optional<TmdbRef> hit = tmdb.find(imdbId);
                if (hit.isEmpty()) {
                    repo.markSync(imdbId, null, null, "NOT_FOUND", null);
                    return;
                }
                ref = hit.get();
            }
            List<TmdbTranslation> all = tmdb.translations(ref);
            List<MovieTranslation> rows = ContentLanguage.TRANSLATED.stream()
                    .flatMap(l -> TranslationBackfillService.pick(imdbId, l, all).stream()).toList();
            try {
                repo.saveTmdb(rows);
                repo.markSync(imdbId, ref.id(), ref.type(), "DONE", null);
            } catch (DataAccessException e) {
                log.warn("Translations of {} not stored: {}", imdbId, e.getMessage());
                rows.forEach(r -> unsaved.put(key(r.language(), imdbId), r));
            }
        } catch (TmdbAuthException e) {
            log.error("On-demand translation: {}", e.getMessage());
        } catch (RuntimeException e) {
            log.warn("TMDB translations failed for {}: {}", imdbId, e.getMessage());
            repo.markSync(imdbId, ref == null ? null : ref.id(), ref == null ? null : ref.type(), "FAILED",
                    e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            lookups.release();
        }
    }

    private CompletableFuture<Void> startPlots(LlmClient model, String language, List<AiGap> batch) {
        batch.forEach(g -> triedPlots.put(key(language, g.imdbId()), true));
        CompletableFuture<Void> job = CompletableFuture.runAsync(() -> translatePlots(model, language, batch), executor);
        batch.forEach(g -> running.put(plotKey(language, g.imdbId()), job));
        job.whenComplete((v, e) -> batch.forEach(g -> running.remove(plotKey(language, g.imdbId()), job)));
        return job;
    }

    private void translatePlots(LlmClient model, String language, List<AiGap> batch) {
        try {
            AiPlotTranslator.Batch result = new AiPlotTranslator(model, json, props.aiModel(), props.aiMaxOutputTokens())
                    .translate(language, batch);
            spend.record(props.aiModel(), result.inputTokens(), result.outputTokens());
            result.plots().forEach((id, plot) -> {
                try {
                    repo.saveAiOverview(id, language, plot);
                } catch (DataAccessException e) {
                    log.warn("Plot of {} in {} not stored: {}", id, language, e.getMessage());
                    unsaved.merge(key(language, id), new MovieTranslation(id, language, null, plot, null,
                            MovieTranslation.Source.AI), (old, now) -> new MovieTranslation(id, language, old.title(),
                            plot, old.tagline(), MovieTranslation.Source.AI));
                }
            });
        } catch (RuntimeException e) {
            // The model failed, not the plot: let the next view try again.
            batch.forEach(g -> triedPlots.remove(key(language, g.imdbId())));
            log.warn("On-demand plot translation into {} failed: {}", language, e.getMessage());
        }
    }

    private interface Job {
        void run() throws InterruptedException;
    }

    /** One job per key at a time; people opening the same page share it. */
    private CompletableFuture<Void> start(String key, Job job) {
        CompletableFuture<Void> mine = new CompletableFuture<>();
        CompletableFuture<Void> other = running.putIfAbsent(key, mine);
        if (other != null) {
            return other;
        }
        executor.execute(() -> {
            try {
                job.run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                log.warn("On-demand translation {} failed: {}", key, e.getMessage());
            } finally {
                running.remove(key, mine);
                mine.complete(null);
            }
        });
        return mine;
    }

    private void await(List<CompletableFuture<Void>> jobs) {
        try {
            CompletableFuture.allOf(jobs.toArray(CompletableFuture[]::new)).get(wait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (TimeoutException | ExecutionException e) {
            log.debug("On-demand translations not all ready in {}", wait);
        }
    }

    private static String key(String language, String imdbId) {
        return language + ":" + imdbId;
    }

    private static String plotKey(String language, String imdbId) {
        return "plot:" + key(language, imdbId);
    }

    private static <V> Map<String, V> remembered() {
        return Collections.synchronizedMap(new LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > MAX_REMEMBERED;
            }
        });
    }
}
