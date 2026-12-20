package vladyslav.stasyshyn.couple_movie.watch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vladyslav.stasyshyn.couple_movie.translation.TmdbRef;
import vladyslav.stasyshyn.couple_movie.translation.TranslationProperties;

import java.util.Optional;

/**
 * F-03: the TMDB calls behind "where to watch". Same base URL and API key as the F-13 translation client, but one
 * attempt with a short timeout and no waiting on rate limits, because a person is waiting; any failure becomes a
 * {@link TmdbUnavailableException} whose message never holds the request URL (the key is in its query string).
 */
@Component
public class TmdbWatchClient {

    /** TMDB could not answer; the message is safe to log and store. */
    public static class TmdbUnavailableException extends RuntimeException {
        public TmdbUnavailableException(String message) {
            super(message);
        }
    }

    private final RestClient restClient;
    private final String apiKey;

    @Autowired
    public TmdbWatchClient(RestClient.Builder builder, TranslationProperties tmdb, WatchProperties props,
                           @Value("${app.tmdb.api-key:placeholder}") String apiKey) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.timeout());
        factory.setReadTimeout(props.timeout());
        this.restClient = builder.clone().baseUrl(tmdb.tmdbBaseUrl()).requestFactory(factory).build();
        this.apiKey = apiKey;
    }

    /** False when no TMDB key is configured (local runs, staging tests): the feature then shows nothing. */
    public boolean enabled() {
        return apiKey != null && !apiKey.isBlank() && !"placeholder".equals(apiKey);
    }

    /** The TMDB entry for an IMDb id (a movie first, else a series), or empty when TMDB has none. */
    public Optional<TmdbRef> find(String imdbId) {
        JsonNode body = get("/find/{id}?external_source=imdb_id&api_key={key}", imdbId);
        for (String[] kind : new String[][]{{"movie_results", "movie"}, {"tv_results", "tv"}}) {
            JsonNode first = body.path(kind[0]).path(0);
            if (first.path("id").canConvertToInt() && first.path("id").asInt() > 0) {
                return Optional.of(new TmdbRef(first.path("id").asInt(), kind[1]));
            }
        }
        return Optional.empty();
    }

    /** The {@code results} object of {@code /{type}/{id}/watch/providers}: one entry per country code. */
    public JsonNode providers(TmdbRef ref) {
        String type = "tv".equals(ref.type()) ? "tv" : "movie";
        return get("/" + type + "/{id}/watch/providers?api_key={key}", String.valueOf(ref.id())).path("results");
    }

    /** The providers TMDB knows in a country ({@code results} array of {@code /watch/providers/movie}). */
    public JsonNode catalog(String country) {
        return get("/watch/providers/movie?watch_region={id}&api_key={key}", country).path("results");
    }

    /** The countries TMDB has provider data for ({@code results} array of {@code /watch/providers/regions}). */
    public JsonNode regions() {
        return get("/watch/providers/regions?api_key={key}", "").path("results");
    }

    private JsonNode get(String uri, String id) {
        if (!enabled()) {
            throw new TmdbUnavailableException("TMDB is not configured");
        }
        try {
            JsonNode body = uri.contains("{id}")
                    ? restClient.get().uri(uri, id, apiKey).retrieve().body(JsonNode.class)
                    : restClient.get().uri(uri, apiKey).retrieve().body(JsonNode.class);
            return body == null ? MissingNode.getInstance() : body;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                return MissingNode.getInstance();
            }
            throw new TmdbUnavailableException("TMDB answered HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            // Transport errors name the request URL, which holds the API key: keep only the error type.
            throw new TmdbUnavailableException("TMDB request failed (" + e.getClass().getSimpleName() + ")");
        }
    }
}
