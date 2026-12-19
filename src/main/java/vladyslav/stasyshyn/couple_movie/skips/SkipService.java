package vladyslav.stasyshyn.couple_movie.skips;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * F-09: recommendations that learn from skips. A per-user negative-preference model built on read from the user's own
 * skip events (live swipe left swipes, Surprise Me "another one", "Not for me", imported low ratings):
 *
 * <ul>
 *   <li>A skipped film stays out of recommendations, the live swipe deck and Surprise Me for the user's
 *   {@code skip_hide_days} (a Profile setting, 0 to 365, default 30); the AI chat's search only ranks it last, because
 *   there the user asked.</li>
 *   <li>Films near skipped ones (embedding distance) and films of genres skipped often are ranked lower
 *   ({@link SkipMath}); nothing is excluded for its genre.</li>
 *   <li>Skips fade with a half-life and are deleted after {@code app.skips.max-age-days}.</li>
 * </ul>
 *
 * Only the caller's own skips are ever read, also for picks shared with a partner or a group, so nobody's skips shape
 * or reveal anything to anyone else.
 */
@Service
public class SkipService {

    private static final Logger log = LoggerFactory.getLogger(SkipService.class);
    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,10}");
    /** Skipped films compared by embedding per ranking, heaviest first. */
    static final int MAX_NEIGHBOUR_SEEDS = 50;

    private final SkipRepository repo;
    private final SkipProperties props;
    private final MovieRepository movies;
    private final CacheManager caches;

    public SkipService(SkipRepository repo, SkipProperties props, MovieRepository movies, CacheManager caches) {
        this.repo = repo;
        this.props = props;
        this.movies = movies;
        this.caches = caches;
    }

    /** What the model knows about one user. */
    public record Profile(Set<String> hidden, Map<String, Double> filmWeights, Map<String, Double> genreWeights,
                          double totalWeight) {
        public static final Profile EMPTY = new Profile(Set.of(), Map.of(), Map.of(), 0);

        public boolean isEmpty() {
            return filmWeights.isEmpty();
        }
    }

    /** The Profile panel: how many skips the model learns from (within the max age), per source, and the setting. */
    public record Summary(int total, Map<String, Integer> bySource, int hideDays) {
    }

    /** Every field may be absent. */
    public record Settings(Integer hideDays) {
    }

    // ------------------------------------------------------------------ the model

    public Profile profile(long userId) {
        Instant now = Instant.now();
        List<SkipRepository.Event> events = repo.recent(userId, now.minus(Duration.ofDays(props.maxAgeDays())),
                props.maxEvents());
        if (events.isEmpty()) {
            return Profile.EMPTY;
        }
        Instant hideFrom = now.minus(Duration.ofDays(repo.hideDays(userId)));
        Set<String> hidden = new HashSet<>();
        Map<String, Double> films = new HashMap<>();
        Map<String, Double> genres = new HashMap<>();
        double total = 0;
        for (SkipRepository.Event e : events) {
            double w = SkipMath.decay(Duration.between(e.at(), now).toMinutes() / 1440.0, props.halfLifeDays());
            films.merge(e.imdbId(), w, Double::sum);
            e.genres().forEach(g -> genres.merge(g, w, Double::sum));
            total += w;
            if (e.at().isAfter(hideFrom)) {
                hidden.add(e.imdbId());
            }
        }
        return new Profile(Set.copyOf(hidden), Map.copyOf(films), Map.copyOf(genres), total);
    }

    /** {@code ranked} (best first) without the user's hidden films, skipped neighbours and genres ranked lower. */
    public List<String> apply(long userId, List<String> ranked) {
        Profile p = profile(userId);
        return rerank(p, ranked.stream().filter(id -> !p.hidden().contains(id)).toList());
    }

    /** {@code ranked} reordered by the penalties of {@code p}; nothing is removed. */
    public List<String> rerank(Profile p, List<String> ranked) {
        if (p.isEmpty() || ranked.size() < 2) {
            return ranked;
        }
        return SkipMath.rerank(ranked, penalties(p, ranked));
    }

    /** Penalty (0 to 1) per candidate; hidden films get the full penalty, so where they are kept they come last. */
    Map<String, Double> penalties(Profile p, Collection<String> candidates) {
        List<String> seeds = p.filmWeights().entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(MAX_NEIGHBOUR_SEEDS).map(Map.Entry::getKey).toList();
        Map<String, Map<String, Double>> sims = repo.similarities(new HashSet<>(candidates), seeds);
        Map<String, Set<String>> genres = repo.genres(new HashSet<>(candidates));
        Map<String, Double> out = new LinkedHashMap<>();
        for (String id : candidates) {
            double penalty = p.hidden().contains(id) ? 1
                    : SkipMath.combine(SkipMath.neighbourPenalty(sims.getOrDefault(id, Map.of()), p.filmWeights()),
                    SkipMath.genrePenalty(genres.getOrDefault(id, Set.of()), p.genreWeights(), p.totalWeight()));
            if (penalty > 0) {
                out.put(id, penalty);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ signals

    /** Records one skip of a signed-in user; the caller has validated the film id. */
    public void record(long userId, String imdbId, SkipSource source) {
        repo.insert(userId, imdbId, source, Instant.now());
        evictRecommendations(userId);
    }

    /** F-04: imported ratings at or below {@code app.skips.low-rating}; ratings maps film to rating (may be null). */
    public void recordLowRatings(long userId, Map<String, Double> ratings) {
        List<String> low = ratings.entrySet().stream()
                .filter(e -> e.getValue() != null && e.getValue() > 0 && e.getValue() <= props.lowRating())
                .map(Map.Entry::getKey).toList();
        if (!low.isEmpty()) {
            repo.insertOnce(userId, low, SkipSource.IMPORT, Instant.now());
            evictRecommendations(userId);
        }
    }

    /** "Not for me" on a recommendation card. 404 for a film outside the catalogue. */
    @Transactional
    public void notForMe(User user, String imdbId) {
        String id = validId(imdbId);
        if (!movies.existsById(id)) {
            throw new ResourceNotFoundException("Movie not found");
        }
        repo.delete(user.getId(), id, SkipSource.NOT_FOR_ME);
        record(user.getId(), id, SkipSource.NOT_FOR_ME);
    }

    /** Undo of "Not for me": removes that signal only (other skips of the film stay). */
    @Transactional
    public void undoNotForMe(User user, String imdbId) {
        repo.delete(user.getId(), validId(imdbId), SkipSource.NOT_FOR_ME);
        evictRecommendations(user.getId());
    }

    /** "Reset what you've taught us": deletes every skip of the user. The setting stays. */
    @Transactional
    public Summary reset(User user) {
        int removed = repo.deleteAll(user.getId());
        evictRecommendations(user.getId());
        log.info("Skip history reset for user {} ({} signals)", user.getId(), removed);
        return summary(user);
    }

    public Summary summary(User user) {
        Map<String, Integer> counts = repo.countsBySource(user.getId(),
                Instant.now().minus(Duration.ofDays(props.maxAgeDays())));
        Map<String, Integer> bySource = new LinkedHashMap<>();
        for (SkipSource s : SkipSource.values()) {
            bySource.put(s.name(), counts.getOrDefault(s.name(), 0));
        }
        return new Summary(bySource.values().stream().mapToInt(Integer::intValue).sum(), bySource,
                repo.hideDays(user.getId()));
    }

    @Transactional
    public Summary updateSettings(User user, Settings settings) {
        if (settings != null && settings.hideDays() != null) {
            if (settings.hideDays() < 0 || settings.hideDays() > 365) {
                throw new BadRequestException("hideDays must be between 0 and 365");
            }
            repo.setHideDays(user.getId(), settings.hideDays());
            evictRecommendations(user.getId());
        }
        return summary(user);
    }

    /** Skips older than the max age no longer count; delete them once a night. */
    @Scheduled(cron = "${app.skips.cleanup-cron:0 30 3 * * *}")
    public void deleteExpired() {
        int removed = repo.deleteOlderThan(Instant.now().minus(Duration.ofDays(props.maxAgeDays())));
        if (removed > 0) {
            log.info("Deleted {} expired skip signals", removed);
        }
    }

    public static boolean isImdbId(String id) {
        return id != null && IMDB_ID.matcher(id).matches();
    }

    private static String validId(String imdbId) {
        if (!isImdbId(imdbId)) {
            throw new BadRequestException("imdbId must be an IMDb id");
        }
        return imdbId;
    }

    private void evictRecommendations(long userId) {
        Cache cache = caches.getCache("recommendations");
        if (cache != null) {
            cache.evict(userId);
        }
    }
}
