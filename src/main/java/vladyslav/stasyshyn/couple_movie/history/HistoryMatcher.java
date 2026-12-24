package vladyslav.stasyshyn.couple_movie.history;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.history.HistoryMatchRepository.Candidate;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.MovieSearchRepository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * F-04: matches imported rows to the catalogue, with no outside calls. Rows for the same film (by IMDb id, else by
 * title and year) are merged first: seen wins over watchlist and the last rating wins. Then:
 * <ol>
 * <li>an IMDb id is looked up directly; an id the catalogue lacks is "not found" (the id is authoritative);</li>
 * <li>a title without an id matches the exact normalised title, year within one. One film, or one film with the
 * exact year, is a match; several are "ambiguous" and the user picks;</li>
 * <li>a title with no exact match goes through the typo-tolerant search, capped at
 * {@link HistoryImportProperties#maxFuzzyLookups()} titles. Its hits are always "ambiguous", with the hit of the
 * same year suggested when there is exactly one.</li>
 * </ol>
 */
@Component
public class HistoryMatcher {

    private final HistoryMatchRepository matches;
    private final MovieRepository movies;
    private final MovieSearchRepository search;
    private final HistoryImportProperties properties;

    public HistoryMatcher(HistoryMatchRepository matches, MovieRepository movies, MovieSearchRepository search,
                          HistoryImportProperties properties) {
        this.matches = matches;
        this.movies = movies;
        this.search = search;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public List<HistoryEntry> match(List<HistoryRow> rows) {
        List<Draft> drafts = merge(rows);
        matchIds(drafts);
        List<Draft> titleOnly = drafts.stream().filter(d -> d.sourceImdbId == null).toList();
        matchExactTitles(titleOnly);
        matchFuzzy(titleOnly.stream().filter(d -> d.imdbId == null && d.candidates.isEmpty()).toList());
        List<HistoryEntry> out = new ArrayList<>(drafts.size());
        for (int i = 0; i < drafts.size(); i++) {
            out.add(drafts.get(i).toEntry(i));
        }
        return out;
    }

    private static List<Draft> merge(List<HistoryRow> rows) {
        Map<String, Draft> byKey = new LinkedHashMap<>();
        for (HistoryRow row : rows) {
            String key = row.imdbId() != null ? "id:" + row.imdbId()
                    : "t:" + row.title().toLowerCase(Locale.ROOT) + "|" + row.year();
            Draft d = byKey.computeIfAbsent(key, k -> new Draft(row));
            d.watched |= row.watched();
            if (row.rating() != null) {
                d.rating = row.rating();
            }
            if (row.seenOn() != null && (d.seenOn == null || row.seenOn().isBefore(d.seenOn))) {
                d.seenOn = row.seenOn(); // logged first, rated later
            }
        }
        return new ArrayList<>(byKey.values());
    }

    private void matchIds(List<Draft> drafts) {
        List<String> ids = drafts.stream().map(d -> d.sourceImdbId).filter(Objects::nonNull).toList();
        Map<String, Movie> found = new HashMap<>();
        for (int start = 0; start < ids.size(); start += HistoryMatchRepository.CHUNK) {
            movies.findByImdbIdIn(ids.subList(start, Math.min(ids.size(), start + HistoryMatchRepository.CHUNK)))
                    .forEach(m -> found.put(m.getImdbId(), m));
        }
        for (Draft d : drafts) {
            Movie m = d.sourceImdbId == null ? null : found.get(d.sourceImdbId);
            if (m != null) {
                d.matched(new Candidate(m.getImdbId(), m.getTitle(), m.getYear(), m.getPoster(), 0));
            }
        }
    }

    private void matchExactTitles(List<Draft> drafts) {
        Map<Integer, List<Candidate>> hits = matches.exactTitle(
                drafts.stream().map(d -> d.title).toList(),
                drafts.stream().map(d -> d.year).toList(),
                properties.maxCandidates());
        hits.forEach((i, candidates) -> {
            Draft d = drafts.get(i);
            List<Candidate> sameYear = d.year == null ? List.of()
                    : candidates.stream().filter(c -> c.yearNum() == d.year).toList();
            if (candidates.size() == 1) {
                d.matched(candidates.get(0));
            } else if (sameYear.size() == 1) {
                d.matched(sameYear.get(0));
            } else {
                d.candidates = candidates;
            }
        });
    }

    private void matchFuzzy(List<Draft> drafts) {
        int limit = properties.maxCandidates();
        for (Draft d : drafts.subList(0, Math.min(drafts.size(), properties.maxFuzzyLookups()))) {
            List<String> ids = search.searchText(d.title, false, limit * 2, 0).ids();
            if (ids.isEmpty()) {
                continue;
            }
            Map<String, Movie> byId = movies.findByImdbIdIn(ids).stream()
                    .collect(Collectors.toMap(Movie::getImdbId, Function.identity(), (a, b) -> a));
            List<Candidate> candidates = ids.stream().map(byId::get).filter(Objects::nonNull)
                    .map(m -> new Candidate(m.getImdbId(), m.getTitle(), m.getYear(), m.getPoster(), yearOf(m)))
                    .filter(c -> d.year == null || (c.yearNum() >= d.year - 1 && c.yearNum() <= d.year + 1))
                    .limit(limit).toList();
            d.candidates = candidates;
            List<Candidate> sameYear = d.year == null ? List.of()
                    : candidates.stream().filter(c -> c.yearNum() == d.year).toList();
            d.suggested = sameYear.size() == 1 ? sameYear.get(0).imdbId() : null;
        }
    }

    private static int yearOf(Movie m) {
        String y = m.getYear();
        return y != null && y.matches("\\d{4}.*") ? Integer.parseInt(y.substring(0, 4)) : 0;
    }

    private static final class Draft {
        final String sourceImdbId;
        final String title;
        final Integer year;
        boolean watched;
        Double rating;
        LocalDate seenOn;
        String imdbId;
        String matchedTitle;
        String matchedYear;
        String poster;
        List<Candidate> candidates = List.of();
        String suggested;

        Draft(HistoryRow row) {
            this.sourceImdbId = row.imdbId();
            this.title = row.title() != null ? row.title() : row.imdbId();
            this.year = row.year();
        }

        void matched(Candidate c) {
            imdbId = c.imdbId();
            matchedTitle = c.title();
            matchedYear = c.year();
            poster = c.poster();
        }

        HistoryEntry toEntry(int id) {
            List<HistoryEntry.Option> options = candidates.stream()
                    .map(c -> new HistoryEntry.Option(c.imdbId(), c.title(), c.year(), c.poster())).toList();
            return new HistoryEntry(id, title, year, watched, rating, imdbId, matchedTitle, matchedYear, poster,
                    options, suggested, seenOn);
        }
    }
}
