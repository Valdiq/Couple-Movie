package vladyslav.stasyshyn.couple_movie.translation;

import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.dto.CoupleMovieResponse;
import vladyslav.stasyshyn.couple_movie.dto.FavoriteResponse;
import vladyslav.stasyshyn.couple_movie.dto.RecommendationResponse;
import vladyslav.stasyshyn.couple_movie.dto.SearchPageResponse;
import vladyslav.stasyshyn.couple_movie.entity.Movie;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * F-13: puts film data into the user's language at the response boundary. Returns copies (entities and cached lists
 * are never changed): the translated title, plot and tagline where there are translations, English otherwise, and
 * the English title as {@code originalTitle} when the shown one differs. One query per response, not per film.
 */
@Service
public class MovieLocalizer {

    private final MovieTranslationRepository repo;
    private final OnDemandTranslator onDemand;

    public MovieLocalizer(MovieTranslationRepository repo, OnDemandTranslator onDemand) {
        this.repo = repo;
        this.onDemand = onDemand;
    }

    /** Translations of these films in the language (empty for English). */
    public Map<String, MovieTranslation> translations(Collection<String> imdbIds, String language) {
        if (!ContentLanguage.isTranslated(language)) {
            return Map.of();
        }
        List<String> ids = imdbIds.stream().filter(Objects::nonNull).distinct().toList();
        return onDemand.addMissing(ids, language, repo.find(ids, language));
    }

    /** Starts translating the plots these films still lack, for pages that show plots; they appear the next time. */
    public void preparePlots(Collection<String> imdbIds, String language) {
        if (ContentLanguage.isTranslated(language)) {
            onDemand.plots(imdbIds, language, false);
        }
    }

    /** One film for its details page: like {@link #movie}, and a plot TMDB lacks is translated by the model. */
    public Movie details(Movie movie, String language) {
        if (movie == null || movie.getImdbId() == null || !ContentLanguage.isTranslated(language)) {
            return movie;
        }
        String id = movie.getImdbId();
        MovieTranslation t = translations(List.of(id), language).get(id);
        if (t == null || t.overview() == null) {
            String plot = onDemand.plots(List.of(id), language, true).get(id);
            if (plot != null) {
                t = new MovieTranslation(id, language, t == null ? null : t.title(), plot,
                        t == null ? null : t.tagline(), MovieTranslation.Source.AI);
            }
        }
        return apply(movie, t);
    }

    /** Suggestions while typing: only what is already stored, never a wait. */
    public List<Movie> storedOnly(List<Movie> movies, String language) {
        if (movies == null || movies.isEmpty() || !ContentLanguage.isTranslated(language)) {
            return movies;
        }
        Map<String, MovieTranslation> t = repo.find(movies.stream().map(Movie::getImdbId).toList(), language);
        return movies.stream().map(m -> apply(m, t.get(m.getImdbId()))).toList();
    }

    public List<Movie> movies(List<Movie> movies, String language) {
        if (movies == null || movies.isEmpty() || !ContentLanguage.isTranslated(language)) {
            return movies;
        }
        Map<String, MovieTranslation> t = translations(movies.stream().map(Movie::getImdbId).toList(), language);
        return movies.stream().map(m -> apply(m, t.get(m.getImdbId()))).toList();
    }

    public Movie movie(Movie movie, String language) {
        if (movie == null) {
            return null;
        }
        return movies(List.of(movie), language).get(0);
    }

    public SearchPageResponse page(SearchPageResponse page, String language) {
        if (page == null) {
            return null;
        }
        return new SearchPageResponse(movies(page.movies(), language), page.totalHits(), page.page(), page.size());
    }

    /** A copy of the recommendations with every group's films localised. */
    public RecommendationResponse recommendations(RecommendationResponse response, String language) {
        if (response == null || response.getGroups() == null || !ContentLanguage.isTranslated(language)) {
            return response;
        }
        List<RecommendationResponse.RecommendationGroup> groups = response.getGroups().stream()
                .map(g -> new RecommendationResponse.RecommendationGroup(g.getReason(), movies(g.getMovies(), language),
                        g.getSeedTitle()))
                .toList();
        return new RecommendationResponse(groups, response.getMessage(), response.getMessageCode());
    }

    public List<FavoriteResponse> favorites(List<FavoriteResponse> list, String language) {
        if (list == null || list.isEmpty() || !ContentLanguage.isTranslated(language)) {
            return list;
        }
        Map<String, MovieTranslation> t = translations(list.stream().map(FavoriteResponse::imdbId).toList(), language);
        return list.stream().map(f -> {
            Titles titles = titles(f.title(), t.get(f.imdbId()));
            return t.containsKey(f.imdbId()) ? f.withTitles(titles.title(), titles.originalTitle()) : f;
        }).toList();
    }

    public List<CoupleMovieResponse> coupleMovies(List<CoupleMovieResponse> list, String language) {
        if (list == null || list.isEmpty() || !ContentLanguage.isTranslated(language)) {
            return list;
        }
        Map<String, MovieTranslation> t = translations(list.stream().map(CoupleMovieResponse::imdbId).toList(), language);
        return list.stream().map(c -> {
            Titles titles = titles(c.title(), t.get(c.imdbId()));
            return t.containsKey(c.imdbId()) ? c.withTitles(titles.title(), titles.originalTitle()) : c;
        }).toList();
    }

    /** The title to show and the English one, which is null when they are the same. */
    public record Titles(String title, String originalTitle) {
    }

    public static Titles titles(String englishTitle, MovieTranslation translation) {
        String translated = translation == null ? null : translation.title();
        if (translated == null || translated.isBlank()) {
            return new Titles(englishTitle, null);
        }
        boolean same = englishTitle != null && translated.strip().toLowerCase(Locale.ROOT)
                .equals(englishTitle.strip().toLowerCase(Locale.ROOT));
        return new Titles(translated, same ? null : englishTitle);
    }

    static Movie apply(Movie m, MovieTranslation t) {
        if (m == null || t == null) {
            return m;
        }
        Titles titles = titles(m.getTitle(), t);
        return m.toBuilder()
                .title(titles.title())
                .originalTitle(titles.originalTitle())
                .plot(t.overview() != null ? t.overview() : m.getPlot())
                .tagline(t.tagline())
                .translationSource(t.source() == null ? null : t.source().name())
                .build();
    }
}
