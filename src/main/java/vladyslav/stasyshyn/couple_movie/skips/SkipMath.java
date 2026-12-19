package vladyslav.stasyshyn.couple_movie.skips;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * F-09: the arithmetic of the negative-preference model, free of I/O so it is unit-tested directly.
 *
 * <ul>
 *   <li>Decay: a skip weighs {@code 0.5^(age / half-life)}; skipping the same film again adds up.</li>
 *   <li>Neighbours: a candidate close to a skipped film (cosine similarity above {@value #SIM_FLOOR}) is pushed down,
 *   more the closer it is and the heavier the skip; several skipped neighbours compound.</li>
 *   <li>Genres: a genre that makes up much of what was skipped, often, pushes its films down by at most
 *   {@value #GENRE_MAX}, so no genre is ever excluded.</li>
 *   <li>Rerank: a film's place in the original ranking (0 best, 1 worst) plus its penalty (0 to 1); a stable sort, so
 *   without skips the order is unchanged.</li>
 * </ul>
 */
public final class SkipMath {

    static final double SIM_FLOOR = 0.6;
    static final double SIM_MAX = 0.9;
    static final double GENRE_MAX = 0.35;
    static final double GENRE_SATURATION = 4.0;

    private SkipMath() {
    }

    /** The weight of one skip {@code ageDays} old. */
    public static double decay(double ageDays, int halfLifeDays) {
        return Math.pow(0.5, Math.max(0, ageDays) / Math.max(1, halfLifeDays));
    }

    /** Penalty from skipped neighbours; {@code similarity} maps a skipped film to its similarity with the candidate. */
    public static double neighbourPenalty(Map<String, Double> similarity, Map<String, Double> filmWeights) {
        double keep = 1;
        for (Map.Entry<String, Double> e : similarity.entrySet()) {
            double w = Math.min(1, filmWeights.getOrDefault(e.getKey(), 0.0));
            double closeness = Math.max(0, Math.min(1, (e.getValue() - SIM_FLOOR) / (1 - SIM_FLOOR)));
            keep *= 1 - SIM_MAX * w * closeness;
        }
        return 1 - keep;
    }

    /** Penalty from often-skipped genres; {@code genreWeights} are decayed skip weights per lower-case genre. */
    public static double genrePenalty(Set<String> genres, Map<String, Double> genreWeights, double totalWeight) {
        if (genres.isEmpty() || totalWeight <= 0) {
            return 0;
        }
        double worst = 0;
        for (String g : genres) {
            double w = genreWeights.getOrDefault(g, 0.0);
            worst = Math.max(worst, Math.min(1, w / GENRE_SATURATION) * (w / totalWeight));
        }
        return GENRE_MAX * Math.min(1, worst);
    }

    public static double combine(double a, double b) {
        return 1 - (1 - a) * (1 - b);
    }

    /** {@code ranked} (best first) reordered by place plus penalty; films without a penalty keep their order. */
    public static List<String> rerank(List<String> ranked, Map<String, Double> penalty) {
        if (penalty.isEmpty() || ranked.size() < 2) {
            return ranked;
        }
        int n = ranked.size();
        Map<String, Double> score = new HashMap<>();
        for (int i = 0; i < n; i++) {
            score.putIfAbsent(ranked.get(i), (double) i / (n - 1) + penalty.getOrDefault(ranked.get(i), 0.0));
        }
        List<String> out = new ArrayList<>(ranked);
        out.sort(Comparator.comparingDouble(score::get));
        return out;
    }
}
