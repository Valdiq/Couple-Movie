package vladyslav.stasyshyn.couple_movie.wrapped;

import vladyslav.stasyshyn.couple_movie.taste.TasteRepository;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedReport.Share;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** F-08: the pure arithmetic behind the Wrapped cards and the fun labels (deterministic rules, no AI). */
public final class WrappedMath {

    private static final Pattern MINUTES = Pattern.compile("^\\s*(\\d{1,3})\\s*min", Pattern.CASE_INSENSITIVE);

    private WrappedMath() {
    }

    /** "123 min" -> 123; anything else (N/A, blank, absurd) -> null. */
    public static Integer minutes(String runtime) {
        if (runtime == null) {
            return null;
        }
        Matcher m = MINUTES.matcher(runtime);
        if (!m.find()) {
            return null;
        }
        int v = Integer.parseInt(m.group(1));
        return v > 0 && v <= 600 ? v : null;
    }

    /** "1999", "1999–2003" -> "1990s"; null when there is no year. */
    public static String decade(String year) {
        if (year == null || year.length() < 4 || !year.substring(0, 4).chars().allMatch(Character::isDigit)) {
            return null;
        }
        int y = Integer.parseInt(year.substring(0, 4));
        return y < 1870 ? null : (y / 10 * 10) + "s";
    }

    public static List<String> genres(WrappedRepository.Film f) {
        return TasteRepository.split(f.genre(), 6);
    }

    /** Genres by how many films have them; percent of all films. */
    public static List<Share> topGenres(List<WrappedRepository.Film> films, int max) {
        Map<String, Integer> counts = new HashMap<>();
        films.forEach(f -> genres(f).forEach(g -> counts.merge(g, 1, Integer::sum)));
        return top(counts, films.size(), max);
    }

    public static List<Share> topDecades(List<WrappedRepository.Film> films, int max) {
        Map<String, Integer> counts = new HashMap<>();
        films.forEach(f -> {
            String d = decade(f.year());
            if (d != null) {
                counts.merge(d, 1, Integer::sum);
            }
        });
        return top(counts, films.size(), max);
    }

    /** A film counts for a mood when one of its genres belongs to that mood (the mood to genre map). */
    public static List<Share> topMoods(List<WrappedRepository.Film> films, Map<String, List<String>> moods, int max) {
        Map<String, Integer> counts = new HashMap<>();
        for (WrappedRepository.Film f : films) {
            Set<String> mine = new HashSet<>();
            genres(f).forEach(g -> mine.add(g.toLowerCase()));
            moods.forEach((mood, gs) -> {
                if (gs.stream().anyMatch(g -> mine.contains(g.toLowerCase()))) {
                    counts.merge(mood, 1, Integer::sum);
                }
            });
        }
        return top(counts, films.size(), max);
    }

    /** Highest count first, then the key, so equal counts always come out in the same order. */
    static List<Share> top(Map<String, Integer> counts, int total, int max) {
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(max)
                .map(e -> new Share(e.getKey(), e.getValue(), total == 0 ? 0 : (int) Math.round(e.getValue() * 100.0 / total)))
                .toList();
    }

    /** The film with the widest spread of ratings, at least two people and a gap above 0; ties go to the latest. */
    public record Spread(String imdbId, String title, String poster, String year, Map<Long, Double> ratings,
                         double gap) {
    }

    public static Spread widestSpread(List<WrappedRepository.Rating> ratings) {
        Map<String, List<WrappedRepository.Rating>> byFilm = new LinkedHashMap<>();
        ratings.forEach(r -> byFilm.computeIfAbsent(r.imdbId(), k -> new ArrayList<>()).add(r));
        Spread best = null;
        java.time.LocalDateTime bestAt = null;
        for (List<WrappedRepository.Rating> rs : byFilm.values()) {
            Map<Long, Double> per = new LinkedHashMap<>();
            rs.forEach(r -> per.put(r.userId(), r.rating()));
            if (per.size() < 2) {
                continue;
            }
            double gap = per.values().stream().mapToDouble(d -> d).max().orElse(0)
                    - per.values().stream().mapToDouble(d -> d).min().orElse(0);
            java.time.LocalDateTime at = rs.stream().map(WrappedRepository.Rating::at)
                    .filter(java.util.Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
            boolean wider = best == null || gap > best.gap()
                    || (gap == best.gap() && at != null && (bestAt == null || at.isAfter(bestAt)));
            if (gap > 0 && wider) {
                WrappedRepository.Rating r = rs.get(0);
                best = new Spread(r.imdbId(), r.title(), r.poster(), r.year(), per, gap);
                bestAt = at;
            }
        }
        return best;
    }

    /** More than this in one evening is a list being filled in later, not a film night. */
    static final int NIGHT_MAX_MINUTES = 10 * 60;
    static final int NIGHT_MAX_FILMS = 4;
    /** An evening ends at this hour (UTC), so a film finished after midnight still belongs to it. */
    static final int NIGHT_ENDS = 4;

    /** The evening with the most film time, the latest one on a tie; null without a film of known length. */
    public static WrappedReport.LongestNight longestNight(List<WrappedRepository.Film> films) {
        Map<LocalDate, List<WrappedRepository.Film>> nights = new TreeMap<>();
        films.stream().filter(f -> f.watchedAt() != null && minutes(f.runtime()) != null)
                .forEach(f -> nights.computeIfAbsent(f.watchedAt().minusHours(NIGHT_ENDS).toLocalDate(),
                        k -> new ArrayList<>()).add(f));
        WrappedReport.LongestNight best = null;
        for (Map.Entry<LocalDate, List<WrappedRepository.Film>> e : nights.entrySet()) {
            int total = e.getValue().stream().mapToInt(f -> minutes(f.runtime())).sum();
            if (e.getValue().size() <= NIGHT_MAX_FILMS && total <= NIGHT_MAX_MINUTES && (best == null || total >= best.minutes())) {
                best = new WrappedReport.LongestNight(e.getKey(), total, e.getValue().stream()
                        .map(f -> new WrappedReport.FilmRef(f.imdbId(), f.title(), f.poster(), f.year())).toList());
            }
        }
        return best;
    }

    /** Ratings a member needs before their average says anything. */
    static final int CRITIC_MIN_RATINGS = 3;

    /** Average rating per member with enough ratings, strictest first; null when nobody is stricter than anybody. */
    public static WrappedReport.Critic critic(List<WrappedRepository.Rating> ratings, List<Long> members) {
        List<WrappedReport.MemberAverage> averages = new ArrayList<>();
        for (int i = 0; i < members.size(); i++) {
            long id = members.get(i);
            List<Double> mine = ratings.stream().filter(r -> r.userId() == id).map(WrappedRepository.Rating::rating).toList();
            if (mine.size() >= CRITIC_MIN_RATINGS) {
                double average = mine.stream().mapToDouble(d -> d).average().orElse(0);
                averages.add(new WrappedReport.MemberAverage(i, Math.round(average * 10) / 10.0, mine.size()));
            }
        }
        averages.sort(Comparator.comparingDouble(WrappedReport.MemberAverage::average));
        if (averages.size() < 2 || averages.get(0).average() == averages.get(averages.size() - 1).average()) {
            return null;
        }
        return new WrappedReport.Critic(averages);
    }

    /** The highest rated film, the latest watched on a tie; null without a rating. */
    public static WrappedReport.FavoriteFilm favorite(List<WrappedRepository.Film> films, Map<String, Double> ratings) {
        WrappedReport.FavoriteFilm best = null;
        for (WrappedRepository.Film f : films) {
            Double r = ratings.get(f.imdbId());
            if (r != null && (best == null || r >= best.rating())) {
                best = new WrappedReport.FavoriteFilm(new WrappedReport.FilmRef(f.imdbId(), f.title(), f.poster(), f.year()), r);
            }
        }
        return best;
    }

    /** The director and the actor seen most, each in at least two films; null when nobody is. */
    public static WrappedReport.People people(List<WrappedRepository.Credits> credits) {
        WrappedReport.Name director = mostSeen(credits.stream().map(WrappedRepository.Credits::director).toList(), 2);
        WrappedReport.Name actor = mostSeen(credits.stream().map(WrappedRepository.Credits::actors).toList(), 4);
        return director == null && actor == null ? null : new WrappedReport.People(director, actor);
    }

    private static WrappedReport.Name mostSeen(List<String> lists, int perFilm) {
        Map<String, Integer> counts = new HashMap<>();
        lists.forEach(l -> new HashSet<>(TasteRepository.split(l, perFilm)).forEach(n -> counts.merge(n, 1, Integer::sum)));
        List<Share> first = top(counts, lists.size(), 1);
        return first.isEmpty() || first.get(0).count() < 2 ? null
                : new WrappedReport.Name(first.get(0).key(), first.get(0).count());
    }

    /** The month with the most films, the latest one on a tie; null when no month has two. */
    public static WrappedReport.BusiestMonth busiestMonth(List<WrappedRepository.Film> films) {
        Map<String, Integer> months = new TreeMap<>();
        films.stream().filter(f -> f.watchedAt() != null)
                .forEach(f -> months.merge(f.watchedAt().toString().substring(0, 7), 1, Integer::sum));
        Map.Entry<String, Integer> best = null;
        for (Map.Entry<String, Integer> e : months.entrySet()) {
            if (best == null || e.getValue() >= best.getValue()) {
                best = e;
            }
        }
        return best == null || best.getValue() < 2 ? null : new WrappedReport.BusiestMonth(best.getKey(), best.getValue(),
                months.entrySet().stream().map(e -> new WrappedReport.MonthCount(e.getKey(), e.getValue())).toList());
    }

    /** The average of a person's own ratings, with enough of them to say anything. */
    public static WrappedReport.OwnRating ownRating(java.util.Collection<Double> ratings) {
        return ratings.size() < CRITIC_MIN_RATINGS ? null : new WrappedReport.OwnRating(
                Math.round(ratings.stream().mapToDouble(d -> d).average().orElse(0) * 10) / 10.0, ratings.size());
    }

    /** First, last and highest score, and the last score of each month; null without any. */
    public static WrappedReport.Compatibility compatibility(List<WrappedRepository.Point> points) {
        if (points.isEmpty()) {
            return null;
        }
        Map<String, Integer> months = new LinkedHashMap<>();
        points.forEach(p -> months.put(p.day().toString().substring(0, 7), p.score()));
        int high = points.stream().mapToInt(WrappedRepository.Point::score).max().orElse(0);
        return new WrappedReport.Compatibility(points.get(0).score(), points.get(points.size() - 1).score(), high,
                months.entrySet().stream().map(e -> new WrappedReport.MonthScore(e.getKey(), e.getValue())).toList());
    }

    /**
     * What the labels look at.
     *
     * @param topGenreShare percent of the films in the top genre
     * @param recentShare   percent of the films released in the period's year or the year before
     * @param lastScore     the last compatibility score in the period, or null
     * @param widestGap     the biggest rating gap, or null
     */
    public record Stats(int films, int minutes, int distinctGenres, int topGenreShare, String topDecade,
                        int recentShare, int matches, int nights, int votes, Integer lastScore, Double widestGap,
                        boolean group) {
    }

    public static final int MAX_LABELS = 3;

    /** Up to three labels by fixed rules, in priority order; always at least one. */
    public static List<String> labels(Stats s) {
        List<String> out = new ArrayList<>();
        if (s.lastScore() != null && s.lastScore() >= 80) {
            out.add(s.group() ? "ONE_MIND" : "TASTE_TWINS");
        }
        if ((s.lastScore() != null && s.lastScore() < 45) || (s.widestGap() != null && s.widestGap() >= 3)) {
            out.add("OPPOSITES_ATTRACT");
        }
        if (s.films() >= 52) {
            out.add("WEEKLY_HABIT");
        }
        if (s.minutes() >= 100 * 60) {
            out.add("MARATHONERS");
        }
        if (s.matches() >= 15) {
            out.add("SWIPE_SYNC");
        }
        if (s.nights() >= 6) {
            out.add("RITUAL_KEEPERS");
        }
        if (s.group() && s.votes() >= 3) {
            out.add("FAIR_DEALERS");
        }
        if (s.films() >= 5 && s.topDecade() != null && decadeStart(s.topDecade()) < 1990) {
            out.add("TIME_TRAVELLERS");
        }
        if (s.films() >= 5 && s.recentShare() >= 50) {
            out.add("FRESH_RELEASES");
        }
        if (s.distinctGenres() >= 10) {
            out.add("GENRE_HOPPERS");
        } else if (s.films() >= 5 && s.topGenreShare() >= 50) {
            out.add("GENRE_LOYALISTS");
        }
        if (out.isEmpty()) {
            out.add(s.films() < 5 ? "FIRST_CHAPTER" : "MOVIE_BUDDIES");
        }
        return out.subList(0, Math.min(MAX_LABELS, out.size()));
    }

    private static int decadeStart(String decade) {
        return Integer.parseInt(decade.substring(0, 4));
    }
}
