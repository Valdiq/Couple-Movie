package vladyslav.stasyshyn.couple_movie.translation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import vladyslav.stasyshyn.couple_movie.series.TmdbSeriesClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * F-13: the two TMDB calls of the translation backfill, behind the shared rate limiter. {@code /find} maps an IMDb id
 * to a TMDB movie or series; {@code /{type}/{id}/translations} returns every language at once. The API key goes in
 * the query string, as for the existing TMDB calls, and is never logged.
 */
@Component
@Slf4j
public class TmdbTranslationClient {

    /** One language of a TMDB translations answer. Blank fields are null. */
    public record TmdbTranslation(String language, String region, String title, String overview, String tagline) {
    }

    /** TMDB rejected the API key: no point in going on. */
    public static class TmdbAuthException extends RuntimeException {
        TmdbAuthException() {
            super("TMDB rejected the API key (HTTP 401). Check TMDB_API_KEY.");
        }
    }

    static final int MAX_RETRIES_ON_429 = 5;

    private final RestClient restClient;
    private final String apiKey;
    private final WindowRateLimiter limiter;
    private final WindowRateLimiter.Sleeper sleeper;

    @Autowired
    public TmdbTranslationClient(RestClient.Builder builder, TranslationProperties props,
                                 @Value("${app.tmdb.api-key:placeholder}") String apiKey) {
        this(builder, props, apiKey, new WindowRateLimiter(props.tmdbMaxRequests(), props.tmdbWindow()), Thread::sleep);
    }

    TmdbTranslationClient(RestClient.Builder builder, TranslationProperties props, String apiKey,
                          WindowRateLimiter limiter, WindowRateLimiter.Sleeper sleeper) {
        this.restClient = builder.baseUrl(props.tmdbBaseUrl()).build();
        this.apiKey = apiKey;
        this.limiter = limiter;
        this.sleeper = sleeper;
    }

    /** The TMDB entry for an IMDb id (a movie first, else a series), or empty when TMDB has none. */
    public Optional<TmdbRef> find(String imdbId) throws InterruptedException {
        JsonNode body = get("/find/{id}?external_source=imdb_id&api_key={key}", imdbId);
        for (String[] kind : new String[][]{{"movie_results", "movie"}, {"tv_results", "tv"}}) {
            JsonNode first = body.path(kind[0]).path(0);
            if (first.path("id").canConvertToInt() && first.path("id").asInt() > 0) {
                return Optional.of(new TmdbRef(first.path("id").asInt(), kind[1]));
            }
        }
        return Optional.empty();
    }

    /** TMDB's poster for an IMDb id, or empty when it has none. */
    public Optional<String> findPoster(String imdbId) throws InterruptedException {
        JsonNode body = get("/find/{id}?external_source=imdb_id&api_key={key}", imdbId);
        for (String results : new String[]{"movie_results", "tv_results"}) {
            String poster = TmdbSeriesClient.posterUrl(text(body.path(results).path(0).path("poster_path")));
            if (poster != null) {
                return Optional.of(poster);
            }
        }
        return Optional.empty();
    }

    /** Every translation TMDB has for the entry. Series name their title {@code name}. */
    public List<TmdbTranslation> translations(TmdbRef ref) throws InterruptedException {
        String type = "tv".equals(ref.type()) ? "tv" : "movie";
        JsonNode body = get("/" + type + "/{id}/translations?api_key={key}", String.valueOf(ref.id()));
        List<TmdbTranslation> out = new ArrayList<>();
        for (JsonNode t : body.path("translations")) {
            JsonNode data = t.path("data");
            out.add(new TmdbTranslation(text(t.path("iso_639_1")), text(t.path("iso_3166_1")),
                    Optional.ofNullable(text(data.path("title"))).orElse(text(data.path("name"))),
                    text(data.path("overview")), text(data.path("tagline"))));
        }
        return out;
    }

    private JsonNode get(String uri, String id) throws InterruptedException {
        for (int attempt = 0; ; attempt++) {
            limiter.acquire();
            try {
                JsonNode body = restClient.get().uri(uri, id, apiKey).retrieve().body(JsonNode.class);
                if (body == null) {
                    throw new IllegalStateException("TMDB returned an empty body");
                }
                return body;
            } catch (RestClientResponseException e) {
                HttpStatusCode status = e.getStatusCode();
                if (status.value() == HttpStatus.UNAUTHORIZED.value()) {
                    throw new TmdbAuthException();
                }
                if (status.value() == HttpStatus.NOT_FOUND.value()) {
                    // The entry was removed on TMDB: same as having no translations.
                    return MissingNode.getInstance();
                }
                if (status.value() == HttpStatus.TOO_MANY_REQUESTS.value() && attempt < MAX_RETRIES_ON_429) {
                    long waitMs = retryAfterMillis(e.getResponseHeaders() == null ? null
                            : e.getResponseHeaders().getFirst("Retry-After"), attempt);
                    log.warn("TMDB rate limit hit; waiting {} ms", waitMs);
                    sleeper.sleep(waitMs);
                    continue;
                }
                throw new IllegalStateException("TMDB answered HTTP " + status.value());
            } catch (RestClientException e) {
                // Transport errors name the request URL, which holds the API key: keep only the error type.
                throw new IllegalStateException("TMDB request failed (" + e.getClass().getSimpleName() + ")");
            }
        }
    }

    /** Retry-After in seconds when given (capped at a minute), else 1 s, 2 s, 4 s... */
    static long retryAfterMillis(String retryAfter, int attempt) {
        if (retryAfter != null && retryAfter.strip().matches("\\d{1,4}")) {
            return Math.min(60_000L, Long.parseLong(retryAfter.strip()) * 1000L);
        }
        return 1000L << Math.min(attempt, 5);
    }

    private static String text(JsonNode node) {
        if (node == null || !node.isTextual()) {
            return null;
        }
        String s = node.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
