package vladyslav.stasyshyn.couple_movie.vote;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * F-11: instant-runoff (ranked choice) count. Each round every ballot counts for its highest-ranked candidate still in
 * the race; a candidate with more than half of the ballots still counting wins, otherwise the last place is
 * eliminated and its ballots move on. A ballot whose ranked candidates are all out is exhausted and leaves the count.
 *
 * <p>A tie for last place is broken, in order, by: fewer first choices (round 1 votes) goes out; then the lower group
 * taste fit (F-06) goes out; then a draw seeded by the vote's recorded seed, so anyone can repeat it. Pure and
 * deterministic: the same input always gives the same rounds.
 */
public final class RankedChoice {

    private RankedChoice() {
    }

    public enum TieBreak { FIRST_CHOICES, TASTE, DRAW }

    /**
     * One round. {@code tallies} keeps the candidates still in the race in ballot order. {@code needed} is the votes a
     * majority needs. Either {@code winner} or {@code eliminated} is set; {@code tied} and {@code tieBreak} only when
     * the last place was shared.
     */
    public record Round(int number, Map<String, Integer> tallies, int continuing, int exhausted, int needed,
                        String winner, String eliminated, List<String> tied, TieBreak tieBreak) {
    }

    /** {@code winner} is null when nobody voted. */
    public record Result(String winner, int ballots, List<Round> rounds) {
    }

    /**
     * @param candidates the candidates in display order
     * @param ballots    each ballot's ranking, first choice first; unknown and repeated entries are ignored
     * @param tasteFit   group taste fit per candidate (missing means 0)
     * @param seed       the vote's recorded seed for the last-resort draw
     */
    public static Result count(List<String> candidates, List<List<String>> ballots, Map<String, Double> tasteFit,
                               long seed) {
        Set<String> known = new LinkedHashSet<>(candidates);
        List<List<String>> clean = new ArrayList<>();
        for (List<String> ballot : ballots) {
            List<String> ranking = new ArrayList<>(new LinkedHashSet<>(ballot.stream().filter(known::contains).toList()));
            clean.add(ranking);
        }
        if (clean.isEmpty() || known.isEmpty()) {
            return new Result(null, clean.size(), List.of());
        }
        Map<String, Integer> firstChoices = null;
        List<String> active = new ArrayList<>(known);
        List<Round> rounds = new ArrayList<>();
        for (int number = 1; ; number++) {
            Map<String, Integer> tallies = new LinkedHashMap<>();
            active.forEach(c -> tallies.put(c, 0));
            int exhausted = 0;
            for (List<String> ballot : clean) {
                String top = ballot.stream().filter(tallies::containsKey).findFirst().orElse(null);
                if (top == null) {
                    exhausted++;
                } else {
                    tallies.merge(top, 1, Integer::sum);
                }
            }
            if (firstChoices == null) {
                firstChoices = Map.copyOf(tallies);
            }
            int continuing = clean.size() - exhausted;
            int needed = continuing / 2 + 1;
            String leader = active.stream().max(Comparator.comparingInt(tallies::get)).orElseThrow();
            if (active.size() == 1 || (continuing > 0 && tallies.get(leader) >= needed)) {
                rounds.add(new Round(number, tallies, continuing, exhausted, needed, leader, null, List.of(), null));
                return new Result(leader, clean.size(), rounds);
            }
            int lowest = tallies.values().stream().min(Integer::compare).orElseThrow();
            List<String> tied = active.stream().filter(c -> tallies.get(c) == lowest).toList();
            String out;
            TieBreak why = null;
            if (tied.size() == 1) {
                out = tied.get(0);
            } else {
                Map<String, Integer> fc = firstChoices;
                List<String> pool = fewest(tied, c -> (double) fc.getOrDefault(c, 0));
                if (pool.size() == 1) {
                    why = TieBreak.FIRST_CHOICES;
                } else {
                    pool = fewest(pool, c -> tasteFit.getOrDefault(c, 0.0));
                    why = pool.size() == 1 ? TieBreak.TASTE : TieBreak.DRAW;
                }
                out = pool.stream().min(Comparator.comparingLong(c -> drawOrder(seed, c))).orElseThrow();
            }
            rounds.add(new Round(number, tallies, continuing, exhausted, needed, null, out,
                    tied.size() == 1 ? List.of() : tied, why));
            active.remove(out);
        }
    }

    /** The candidates sharing the smallest value. */
    private static List<String> fewest(List<String> pool, java.util.function.ToDoubleFunction<String> value) {
        double min = pool.stream().mapToDouble(value).min().orElse(0);
        return pool.stream().filter(c -> value.applyAsDouble(c) == min).toList();
    }

    /** The draw position of a candidate under a seed: the lowest goes out. SHA-256 so the order looks random. */
    static long drawOrder(long seed, String candidate) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((seed + ":" + candidate).getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(hash, 0, Long.BYTES).getLong();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
