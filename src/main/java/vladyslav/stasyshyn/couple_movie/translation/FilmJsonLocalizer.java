package vladyslav.stasyshyn.couple_movie.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.AbstractJackson2HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import vladyslav.stasyshyn.couple_movie.controller.GroupVoteController;
import vladyslav.stasyshyn.couple_movie.controller.GuestSessionController;
import vladyslav.stasyshyn.couple_movie.controller.InviteController;
import vladyslav.stasyshyn.couple_movie.controller.LiveSwipeController;
import vladyslav.stasyshyn.couple_movie.controller.MovieNightController;
import vladyslav.stasyshyn.couple_movie.controller.SealedRatingController;
import vladyslav.stasyshyn.couple_movie.controller.TasteController;
import vladyslav.stasyshyn.couple_movie.controller.WatchGroupController;
import vladyslav.stasyshyn.couple_movie.controller.WrappedController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * F-13: translated film titles (and plots) for the pages whose answers hold films deep inside other data: group list,
 * live swipe, votes, movie nights, sealed ratings, taste and Wrapped. Every JSON object with an {@code imdbId} and a
 * {@code title} counts as a film. Works on a copy, so cached reports stay English; one query per response.
 */
@RestControllerAdvice(assignableTypes = {WatchGroupController.class, LiveSwipeController.class,
        GuestSessionController.class, InviteController.class, GroupVoteController.class, MovieNightController.class,
        SealedRatingController.class, TasteController.class, WrappedController.class})
@RequiredArgsConstructor
@Slf4j
public class FilmJsonLocalizer implements ResponseBodyAdvice<Object> {

    private final MovieLocalizer localizer;
    private final ObjectMapper json;

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return AbstractJackson2HttpMessageConverter.class.isAssignableFrom(converterType);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request,
                                  ServerHttpResponse response) {
        return localize(body, ContentLanguage.current());
    }

    /** The body as JSON with translated films, or the body itself when there is nothing to translate. */
    public Object localize(Object body, String language) {
        if (body == null || !ContentLanguage.isTranslated(language)) {
            return body;
        }
        JsonNode tree = json.valueToTree(body);
        List<ObjectNode> films = new ArrayList<>();
        collect(tree, films);
        if (films.isEmpty()) {
            return body;
        }
        Map<String, MovieTranslation> translations = find(films, language);
        if (translations == null) {
            return body;
        }
        localizer.preparePlots(films.stream().filter(f -> f.hasNonNull("plot")).map(f -> f.get("imdbId").asText())
                .filter(id -> !translations.containsKey(id) || translations.get(id).overview() == null).toList(), language);
        for (ObjectNode film : films) {
            MovieTranslation t = translations.get(film.get("imdbId").asText());
            if (t == null) {
                continue;
            }
            // Recommendations are already translated by their controller and keep their English originalTitle.
            if (!film.hasNonNull("originalTitle")) {
                MovieLocalizer.Titles titles = MovieLocalizer.titles(film.get("title").textValue(), t);
                film.put("title", titles.title());
                if (titles.originalTitle() != null) {
                    film.put("originalTitle", titles.originalTitle());
                }
            }
            if (film.has("plot") && t.overview() != null) {
                film.put("plot", t.overview());
            }
        }
        return tree;
    }

    private Map<String, MovieTranslation> find(List<ObjectNode> films, String language) {
        try {
            return localizer.translations(films.stream().map(f -> f.get("imdbId").asText()).toList(), language);
        } catch (DataAccessException e) {
            log.warn("Film titles stay English: {}", e.getMessage());
            return null;
        }
    }

    private static void collect(JsonNode node, List<ObjectNode> films) {
        if (node instanceof ObjectNode object && object.path("imdbId").isTextual() && object.has("title")) {
            films.add(object);
        }
        node.forEach(child -> collect(child, films));
    }
}
