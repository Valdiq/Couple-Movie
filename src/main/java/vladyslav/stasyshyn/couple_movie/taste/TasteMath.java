package vladyslav.stasyshyn.couple_movie.taste;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * F-06: the compatibility math, free of I/O so it can be tested on its own.
 *
 * <p>Every film a person rated, saved or rated on a shared list becomes a preference between -1 and 1: an explicit
 * rating maps 0.5 stars to -1 and 5 stars to 1, an unrated favourite counts as a mild like (0.5). The score of two
 * people is a weighted average of the parts both have data for:</p>
 * <ul>
 *   <li>genre taste (0.35): cosine of their liked-genre weights;</li>
 *   <li>embedding taste (0.35): cosine of their liked films' average catalogue vectors, centred on the catalogue
 *   average so that "both like films" does not count as agreement; 0 maps to 50;</li>
 *   <li>rating agreement (0.20, scaled by how many films both rated): 1 minus the mean star difference / 4.5;</li>
 *   <li>era taste (0.10): cosine of their liked-decade weights.</li>
 * </ul>
 * A group's score is the mean of its members' pair scores.
 */
public final class TasteMath {

    /** Films a person needs before a score means anything (cold start below this). */
    public static final int MIN_FILMS = 5;

    static final double W_GENRE = 0.35;
    static final double W_VECTOR = 0.35;
    static final double W_RATINGS = 0.20;
    static final double W_DECADE = 0.10;
    /** A star rating at or above this is "loved" (bridge suggestions, shared favourites, people). */
    static final double LOVED = 4.0;

    private TasteMath() {
    }

    /** One film as the taste math sees it. */
    public record Film(String imdbId, String title, String poster, String year, List<String> genres,
                       List<String> directors, List<String> actors) {
    }

    /** One person's signal for one film; {@code rating} is null for an unrated favourite. */
    public record Signal(Film film, Double rating) {
        double preference() {
            return TasteMath.preference(rating);
        }

        boolean loved() {
            return rating == null ? false : rating >= LOVED;
        }

        boolean liked() {
            return preference() >= 0.5;
        }
    }

    /**
     * One person. {@code vector} is the centred average catalogue vector of the films they like, or null when the
     * catalogue has no vectors for them (AI features off, or films not embedded yet).
     */
    public record Person(long userId, String name, Map<String, Signal> films, float[] vector) {
        public boolean ready() {
            return films.size() >= MIN_FILMS;
        }
    }

    /** The parts of one pair's score; null parts had no data. */
    public record PairScore(int score, double genre, double decade, Double vector, Double ratings, int coRated) {
    }

    /** Why the score is what it is, as data the UI translates. Unused fields are null. */
    public record Reason(String type, String genre, String decade, Integer count, Integer percent) {
    }

    /** One genre, decade or mood with each member's share of their taste in percent (members in order). */
    public record Share(String key, List<Integer> percents) {
    }

    /** A film one member loved and nobody else has rated or saved yet. */
    public record Bridge(String imdbId, String title, String poster, String year, int lovedBy) {
    }

    /** A director or actor in the liked films of at least two members; {@code counts} per member. */
    public record PersonOverlap(String name, String role, List<Integer> counts) {
    }

    // ------------------------------------------------------------------ preferences and profiles

    public static double preference(Double rating) {
        if (rating == null) {
            return 0.5;
        }
        return Math.max(-1, Math.min(1, (rating - 2.75) / 2.25));
    }

    /** Liked-genre weights: the sum of positive preferences of the films in each genre. */
    public static Map<String, Double> genreWeights(Person p) {
        Map<String, Double> w = new HashMap<>();
        for (Signal s : p.films().values()) {
            double pref = s.preference();
            if (pref > 0) {
                s.film().genres().forEach(g -> w.merge(g, pref, Double::sum));
            }
        }
        return w;
    }

    /** Liked-decade weights ("1990s"). */
    public static Map<String, Double> decadeWeights(Person p) {
        Map<String, Double> w = new HashMap<>();
        for (Signal s : p.films().values()) {
            double pref = s.preference();
            String decade = decade(s.film().year());
            if (pref > 0 && decade != null) {
                w.merge(decade, pref, Double::sum);
            }
        }
        return w;
    }

    /** Mood weights: a mood is the sum of the liked-genre weights of its genres (from the mood to genre map). */
    public static Map<String, Double> moodWeights(Map<String, Double> genres, Map<String, List<String>> moods) {
        Map<String, Double> lower = new HashMap<>();
        genres.forEach((g, v) -> lower.merge(g.toLowerCase(), v, Double::sum));
        Map<String, Double> w = new HashMap<>();
        moods.forEach((mood, gs) -> {
            double sum = gs.stream().mapToDouble(g -> lower.getOrDefault(g.toLowerCase(), 0.0)).sum();
            if (sum > 0) {
                w.put(mood, sum);
            }
        });
        return w;
    }

    static String decade(String year) {
        if (year == null || year.length() < 4 || !year.substring(0, 4).chars().allMatch(Character::isDigit)) {
            return null;
        }
        int y = Integer.parseInt(year.substring(0, 4));
        return y < 1870 ? null : (y / 10 * 10) + "s";
    }

    // ------------------------------------------------------------------ scores

    public static PairScore pair(Person a, Person b) {
        double genre = cosine(genreWeights(a), genreWeights(b));
        double decade = cosine(decadeWeights(a), decadeWeights(b));
        Double vector = a.vector() != null && b.vector() != null
                ? clamp01(0.5 + 0.5 * cosine(a.vector(), b.vector())) : null;
        double diff = 0;
        int n = 0;
        for (Map.Entry<String, Signal> e : a.films().entrySet()) {
            Signal other = b.films().get(e.getKey());
            if (e.getValue().rating() != null && other != null && other.rating() != null) {
                diff += Math.abs(e.getValue().rating() - other.rating());
                n++;
            }
        }
        Double ratings = n == 0 ? null : clamp01(1 - diff / n / 4.5);
        double sum = W_GENRE * genre + W_DECADE * decade;
        double weights = W_GENRE + W_DECADE;
        if (vector != null) {
            sum += W_VECTOR * vector;
            weights += W_VECTOR;
        }
        if (ratings != null) {
            double w = W_RATINGS * n / (n + 3.0);
            sum += w * ratings;
            weights += w;
        }
        int score = (int) Math.round(100 * clamp01(sum / weights));
        return new PairScore(score, genre, decade, vector, ratings, n);
    }

    /** The mean pair score of everyone who is ready; null when fewer than two are. */
    public static Integer groupScore(List<Person> people) {
        List<Person> ready = people.stream().filter(Person::ready).toList();
        if (ready.size() < 2) {
            return null;
        }
        double sum = 0;
        int pairs = 0;
        for (int i = 0; i < ready.size(); i++) {
            for (int j = i + 1; j < ready.size(); j++) {
                sum += pair(ready.get(i), ready.get(j)).score();
                pairs++;
            }
        }
        return (int) Math.round(sum / pairs);
    }

    // ------------------------------------------------------------------ explanation

    /** Up to two reasons, strongest first. */
    public static List<Reason> reasons(List<Person> people) {
        List<Reason> out = new ArrayList<>();
        List<Map<String, Double>> genres = people.stream().map(TasteMath::genreWeights).toList();
        String genre = sharedTop(genres, 0.12);
        if (genre != null) {
            out.add(new Reason("SHARED_GENRE", genre, null, null, null));
        }
        long bothLoved = people.get(0).films().values().stream()
                .filter(s -> s.liked() && people.stream().allMatch(p -> {
                    Signal o = p.films().get(s.film().imdbId());
                    return o != null && o.liked();
                })).count();
        if (bothLoved >= 2) {
            out.add(new Reason("SHARED_FAVOURITES", null, null, (int) bothLoved, null));
        }
        if (people.size() == 2) {
            PairScore p = pair(people.get(0), people.get(1));
            if (p.coRated() >= 3 && p.ratings() >= 0.75) {
                out.add(new Reason("RATING_AGREEMENT", null, null, p.coRated(),
                        (int) Math.round(100 * p.ratings())));
            }
        }
        String decade = sharedTop(people.stream().map(TasteMath::decadeWeights).toList(), 0.25);
        if (decade != null) {
            out.add(new Reason("SHARED_DECADE", null, decade, null, null));
        }
        if (out.isEmpty()) {
            out.add(new Reason("DIFFERENT_TASTES", null, null, null, null));
        }
        return out.size() > 2 ? out.subList(0, 2) : out;
    }

    /** The key whose smallest member share is largest, if that share reaches {@code min}. */
    static String sharedTop(List<Map<String, Double>> weights, double min) {
        List<Map<String, Double>> norm = weights.stream().map(TasteMath::normalise).toList();
        String best = null;
        double bestShare = min;
        for (String key : new TreeSet<>(norm.get(0).keySet())) {
            double least = norm.stream().mapToDouble(m -> m.getOrDefault(key, 0.0)).min().orElse(0);
            if (least >= bestShare) {
                bestShare = least;
                best = key;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ insights

    /** The top {@code limit} keys by combined share, with each member's share in percent. */
    public static List<Share> shares(List<Map<String, Double>> weights, int limit) {
        List<Map<String, Double>> norm = weights.stream().map(TasteMath::normalise).toList();
        Map<String, Double> combined = new HashMap<>();
        norm.forEach(m -> m.forEach((k, v) -> combined.merge(k, v, Double::sum)));
        return combined.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(limit)
                .map(e -> new Share(e.getKey(), norm.stream()
                        .map(m -> (int) Math.round(100 * m.getOrDefault(e.getKey(), 0.0))).toList()))
                .toList();
    }

    // ------------------------------------------------------------------ one person's own profile

    static final int PROFILE_SHARES = 6;
    static final int PROFILE_NAMES = 5;
    /** Each half needs this many films before "how your taste changes" means anything. */
    static final int CHANGE_MIN_FILMS = 5;
    /** The second half has to start this many days after the first, so one big import is not a change of taste. */
    static final int CHANGE_MIN_DAYS = 14;
    static final int CHANGE_MIN_POINTS = 5;

    /** @param savedAt when each film was saved, oldest first (films from other lists are not in it) */
    public static TasteProfile.Full profile(Map<String, Signal> films, Map<String, LocalDateTime> savedAt) {
        Person me = new Person(0, null, films, null);
        return new TasteProfile.Full(own(genreWeights(me)), own(decadeWeights(me)), names(films, Film::directors),
                names(films, Film::actors), changes(films, savedAt));
    }

    private static List<TasteProfile.Share> own(Map<String, Double> weights) {
        return shares(List.of(weights), PROFILE_SHARES).stream()
                .map(s -> new TasteProfile.Share(s.key(), s.percents().get(0))).toList();
    }

    private static List<TasteProfile.Name> names(Map<String, Signal> films, java.util.function.Function<Film, List<String>> of) {
        Map<String, Integer> counts = new HashMap<>();
        films.values().stream().filter(Signal::liked)
                .forEach(s -> of.apply(s.film()).forEach(n -> counts.merge(n, 1, Integer::sum)));
        return counts.entrySet().stream().filter(e -> e.getValue() >= 2)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(PROFILE_NAMES).map(e -> new TasteProfile.Name(e.getKey(), e.getValue())).toList();
    }

    /** Genres whose share moved the most between the first and the second half of the saved films. */
    static List<TasteProfile.Change> changes(Map<String, Signal> films, Map<String, LocalDateTime> savedAt) {
        List<String> order = savedAt.keySet().stream().filter(films::containsKey).toList();
        int half = order.size() / 2;
        if (half < CHANGE_MIN_FILMS || savedAt.get(order.get(half))
                .isBefore(savedAt.get(order.get(0)).plusDays(CHANGE_MIN_DAYS))) {
            return List.of();
        }
        Map<String, Double> before = normalise(genreWeights(part(films, order.subList(0, half))));
        Map<String, Double> now = normalise(genreWeights(part(films, order.subList(half, order.size()))));
        Set<String> genres = new TreeSet<>(before.keySet());
        genres.addAll(now.keySet());
        return genres.stream().map(g -> new TasteProfile.Change(g,
                        (int) Math.round(100 * before.getOrDefault(g, 0.0)), (int) Math.round(100 * now.getOrDefault(g, 0.0))))
                .filter(c -> Math.abs(c.now() - c.before()) >= CHANGE_MIN_POINTS)
                .sorted(Comparator.comparing((TasteProfile.Change c) -> -Math.abs(c.now() - c.before())))
                .limit(4).toList();
    }

    private static Person part(Map<String, Signal> films, List<String> ids) {
        Map<String, Signal> some = new HashMap<>();
        ids.forEach(id -> some.put(id, films.get(id)));
        return new Person(0, null, some, null);
    }

    /** Films one member loved (4 stars or more) that nobody else has a signal for; at most {@code perMember} each. */
    public static List<Bridge> bridges(List<Person> people, int perMember, int limit) {
        List<Bridge> out = new ArrayList<>();
        for (int i = 0; i < people.size(); i++) {
            int me = i;
            people.get(i).films().values().stream()
                    .filter(Signal::loved)
                    .filter(s -> people.stream().filter(p -> p != people.get(me))
                            .noneMatch(p -> p.films().containsKey(s.film().imdbId())))
                    .sorted(Comparator.comparing((Signal s) -> -s.rating())
                            .thenComparing(s -> String.valueOf(s.film().title())))
                    .limit(perMember)
                    .forEach(s -> out.add(new Bridge(s.film().imdbId(), s.film().title(), s.film().poster(),
                            s.film().year(), me)));
        }
        return out.size() > limit ? out.subList(0, limit) : out;
    }

    /** Directors and actors in the liked films of at least two members, most shared first. */
    public static List<PersonOverlap> people(List<Person> people, int limit) {
        List<PersonOverlap> out = new ArrayList<>();
        overlaps(people, "DIRECTOR", Film::directors, out);
        overlaps(people, "ACTOR", Film::actors, out);
        out.sort(Comparator.comparing((PersonOverlap o) -> -o.counts().stream().filter(c -> c > 0).count())
                .thenComparing(o -> -o.counts().stream().mapToInt(Integer::intValue).sum())
                .thenComparing(PersonOverlap::role, Comparator.reverseOrder())
                .thenComparing(PersonOverlap::name));
        return out.size() > limit ? out.subList(0, limit) : out;
    }

    private static void overlaps(List<Person> people, String role, java.util.function.Function<Film, List<String>> names,
                                 List<PersonOverlap> out) {
        List<Map<String, Integer>> counts = people.stream().map(p -> {
            Map<String, Integer> c = new HashMap<>();
            p.films().values().stream().filter(Signal::liked)
                    .forEach(s -> names.apply(s.film()).forEach(n -> c.merge(n, 1, Integer::sum)));
            return c;
        }).toList();
        Set<String> all = new TreeSet<>();
        counts.forEach(c -> all.addAll(c.keySet()));
        for (String name : all) {
            List<Integer> per = counts.stream().map(c -> c.getOrDefault(name, 0)).toList();
            if (per.stream().filter(c -> c > 0).count() >= 2) {
                out.add(new PersonOverlap(name, role, per));
            }
        }
    }

    // ------------------------------------------------------------------ F-14 Surprise Me

    /**
     * Why a picked film suits these people, as data the UI translates. {@code GENRE}: the film's genre with the largest
     * smallest share of everyone's liked genres (at least 10% each). {@code SIMILAR}: a film they liked that shares a
     * director, or at least two genres or actors, with the pick; {@code people} are those who liked it.
     * {@code POPULAR}: nothing personal fits (cold start), the pick is a well-liked film.
     */
    public record Why(String type, String genre, String title, List<Long> people) {
    }

    /** At most two reasons for {@code pick}, strongest first. */
    public static List<Why> why(List<Person> people, Film pick) {
        List<Why> out = new ArrayList<>();
        List<Long> everyone = people.stream().map(Person::userId).toList();
        List<Map<String, Double>> genres = people.stream().map(p -> normalise(genreWeights(p))).toList();
        String genre = null;
        double best = 0.10;
        for (String g : pick.genres()) {
            double least = genres.stream().mapToDouble(m -> m.getOrDefault(g, 0.0)).min().orElse(0);
            if (least >= best) {
                best = least;
                genre = g;
            }
        }
        if (genre != null) {
            out.add(new Why("GENRE", genre, null, everyone));
        }
        Map<String, List<Long>> likedBy = new LinkedHashMap<>();
        Map<String, Film> films = new HashMap<>();
        for (Person p : people) {
            p.films().values().stream().filter(Signal::liked).forEach(s -> {
                likedBy.computeIfAbsent(s.film().imdbId(), k -> new ArrayList<>()).add(p.userId());
                films.putIfAbsent(s.film().imdbId(), s.film());
            });
        }
        likedBy.entrySet().stream()
                .filter(e -> !e.getKey().equals(pick.imdbId()))
                .filter(e -> films.get(e.getKey()).title() != null && similarity(films.get(e.getKey()), pick) >= 2)
                .max(Comparator.<Map.Entry<String, List<Long>>>comparingInt(e -> e.getValue().size())
                        .thenComparingInt(e -> similarity(films.get(e.getKey()), pick))
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                .ifPresent(e -> out.add(new Why("SIMILAR", null, films.get(e.getKey()).title(), e.getValue())));
        if (out.isEmpty()) {
            out.add(new Why("POPULAR", null, null, List.of()));
        }
        return out;
    }

    /** Shared genres and actors count 1 each, a shared director 2. */
    static int similarity(Film a, Film b) {
        return overlap(a.genres(), b.genres()) + 2 * overlap(a.directors(), b.directors()) + overlap(a.actors(), b.actors());
    }

    private static int overlap(List<String> a, List<String> b) {
        return (int) a.stream().filter(b::contains).count();
    }

    // ------------------------------------------------------------------ helpers

    static Map<String, Double> normalise(Map<String, Double> w) {
        double total = w.values().stream().mapToDouble(Double::doubleValue).sum();
        Map<String, Double> out = new LinkedHashMap<>();
        if (total > 0) {
            w.forEach((k, v) -> out.put(k, v / total));
        }
        return out;
    }

    static double cosine(Map<String, Double> a, Map<String, Double> b) {
        double dot = 0;
        for (Map.Entry<String, Double> e : a.entrySet()) {
            dot += e.getValue() * b.getOrDefault(e.getKey(), 0.0);
        }
        double na = Math.sqrt(a.values().stream().mapToDouble(v -> v * v).sum());
        double nb = Math.sqrt(b.values().stream().mapToDouble(v -> v * v).sum());
        return na == 0 || nb == 0 ? 0 : clamp01(dot / (na * nb));
    }

    static double cosine(float[] a, float[] b) {
        if (a.length != b.length) {
            return 0;
        }
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : Math.max(-1, Math.min(1, dot / Math.sqrt(na * nb)));
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }
}
