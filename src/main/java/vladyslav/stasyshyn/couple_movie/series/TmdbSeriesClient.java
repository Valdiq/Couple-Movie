package vladyslav.stasyshyn.couple_movie.series;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import vladyslav.stasyshyn.couple_movie.translation.TranslationProperties;
import vladyslav.stasyshyn.couple_movie.translation.WindowRateLimiter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * F-10: the TMDB TV calls: popular series, one series with its IMDb id, and the TMDB id of an IMDb id. Uses the
 * TMDB base URL and request budget of the translation client (F-13). The API key goes in the query string as for
 * the other TMDB calls and is never logged or put into an error message.
 */
@Component
@Slf4j
public class TmdbSeriesClient {

    /** One TMDB series, English data. Blank texts are null; lists are never null. */
    public record TmdbSeries(int tmdbId, String imdbId, String name, String overview, String firstAirDate,
                             String lastAirDate, String status, Integer seasons, Integer episodes,
                             Integer episodeRuntime, List<String> genres, List<String> networks,
                             List<String> createdBy, List<String> originCountries, String originalLanguage,
                             String posterPath, double voteAverage, int voteCount) {
    }

    /** TMDB rejected the API key: no point in going on. */
    public static class TmdbKeyRejectedException extends RuntimeException {
        TmdbKeyRejectedException() {
            super("TMDB rejected the API key (HTTP 401). Check TMDB_API_KEY.");
        }
    }

    static final int MAX_RETRIES_ON_429 = 5;
    static final String POSTER_BASE = "https://image.tmdb.org/t/p/w500";

    /** TMDB's TV genres that differ from the OMDb names the catalogue uses. */
    private static final Map<String, List<String>> GENRES = Map.of(
            "Sci-Fi & Fantasy", List.of("Sci-Fi", "Fantasy"),
            "Action & Adventure", List.of("Action", "Adventure"),
            "War & Politics", List.of("War"),
            "Kids", List.of("Family"),
            "Reality", List.of("Reality-TV"),
            "Talk", List.of("Talk-Show"),
            "Soap", List.of("Drama"));

    private final RestClient restClient;
    private final String apiKey;
    private final WindowRateLimiter limiter;
    private final WindowRateLimiter.Sleeper sleeper;

    @Autowired
    public TmdbSeriesClient(RestClient.Builder builder, TranslationProperties props,
                            @Value("${app.tmdb.api-key:placeholder}") String apiKey) {
        this(builder, props.tmdbBaseUrl(), apiKey, new WindowRateLimiter(props.tmdbMaxRequests(), props.tmdbWindow()),
                Thread::sleep);
    }

    TmdbSeriesClient(RestClient.Builder builder, String baseUrl, String apiKey, WindowRateLimiter limiter,
                     WindowRateLimiter.Sleeper sleeper) {
        this.restClient = builder.baseUrl(baseUrl).build();
        this.apiKey = apiKey;
        this.limiter = limiter;
        this.sleeper = sleeper;
    }

    /** False when no TMDB key is set: series features then work on what the catalogue already has. */
    public boolean configured() {
        return apiKey != null && !apiKey.isBlank() && !"placeholder".equals(apiKey);
    }

    /** TMDB ids of one page (1 to 500) of popular series, most popular first. */
    public List<Integer> popular(int page) throws InterruptedException {
        JsonNode body = get("/tv/popular?language=en-US&page={page}&api_key={key}", String.valueOf(page));
        List<Integer> ids = new ArrayList<>();
        for (JsonNode r : body.path("results")) {
            if (r.path("id").canConvertToInt() && r.path("id").asInt() > 0) {
                ids.add(r.path("id").asInt());
            }
        }
        return ids;
    }

    /** One series with its IMDb id (null when TMDB has none), or empty when TMDB does not know the id. */
    public Optional<TmdbSeries> details(int tmdbId) throws InterruptedException {
        JsonNode b = get("/tv/{id}?language=en-US&append_to_response=external_ids&api_key={key}",
                String.valueOf(tmdbId));
        if (!b.path("id").canConvertToInt()) {
            return Optional.empty();
        }
        String imdbId = text(b.path("external_ids").path("imdb_id"));
        if (imdbId != null && !imdbId.matches("tt\\d{1,10}")) {
            imdbId = null;
        }
        Set<String> genres = new LinkedHashSet<>();
        for (String g : names(b.path("genres"), "name")) {
            genres.addAll(GENRES.getOrDefault(g, List.of(g)));
        }
        List<String> origin = new ArrayList<>();
        b.path("origin_country").forEach(c -> Optional.ofNullable(text(c)).ifPresent(origin::add));
        JsonNode runtime = b.path("episode_run_time").path(0);
        return Optional.of(new TmdbSeries(b.path("id").asInt(), imdbId, text(b.path("name")),
                text(b.path("overview")), text(b.path("first_air_date")), text(b.path("last_air_date")),
                text(b.path("status")), count(b.path("number_of_seasons")), count(b.path("number_of_episodes")),
                runtime.canConvertToInt() && runtime.asInt() > 0 ? runtime.asInt() : null, List.copyOf(genres),
                names(b.path("networks"), "name"), names(b.path("created_by"), "name"), origin,
                text(b.path("original_language")), text(b.path("poster_path")), b.path("vote_average").asDouble(0),
                b.path("vote_count").asInt(0)));
    }

    /** The TMDB id of the series with this IMDb id, or empty (not a series, or unknown to TMDB). */
    public Optional<Integer> findSeries(String imdbId) throws InterruptedException {
        JsonNode first = get("/find/{id}?external_source=imdb_id&api_key={key}", imdbId).path("tv_results").path(0);
        return first.path("id").canConvertToInt() && first.path("id").asInt() > 0
                ? Optional.of(first.path("id").asInt()) : Optional.empty();
    }

    /** A full poster URL for a TMDB poster path, or null. */
    public static String posterUrl(String posterPath) {
        return posterPath == null || !posterPath.matches("/[A-Za-z0-9._-]{1,100}") ? null : POSTER_BASE + posterPath;
    }

    private JsonNode get(String uri, String arg) throws InterruptedException {
        for (int attempt = 0; ; attempt++) {
            limiter.acquire();
            try {
                JsonNode body = restClient.get().uri(uri, arg, apiKey).retrieve().body(JsonNode.class);
                return body == null ? MissingNode.getInstance() : body;
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (status == HttpStatus.UNAUTHORIZED.value()) {
                    throw new TmdbKeyRejectedException();
                }
                if (status == HttpStatus.NOT_FOUND.value()) {
                    return MissingNode.getInstance();
                }
                if (status == HttpStatus.TOO_MANY_REQUESTS.value() && attempt < MAX_RETRIES_ON_429) {
                    String retryAfter = e.getResponseHeaders() == null ? null
                            : e.getResponseHeaders().getFirst("Retry-After");
                    long waitMs = retryAfter != null && retryAfter.strip().matches("\\d{1,4}")
                            ? Math.min(60_000L, Long.parseLong(retryAfter.strip()) * 1000L)
                            : 1000L << Math.min(attempt, 5);
                    log.warn("TMDB rate limit hit; waiting {} ms", waitMs);
                    sleeper.sleep(waitMs);
                    continue;
                }
                throw new IllegalStateException("TMDB answered HTTP " + status);
            } catch (RestClientException e) {
                // Transport errors name the request URL, which holds the API key: keep only the error type.
                throw new IllegalStateException("TMDB request failed (" + e.getClass().getSimpleName() + ")");
            }
        }
    }

    private static List<String> names(JsonNode array, String field) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array) {
            String name = text(n.path(field));
            if (name != null && !out.contains(name)) {
                out.add(name);
            }
        }
        return out;
    }

    private static Integer count(JsonNode node) {
        return node.canConvertToInt() && node.asInt() >= 0 ? node.asInt() : null;
    }

    private static String text(JsonNode node) {
        if (node == null || !node.isTextual()) {
            return null;
        }
        String s = node.asText().strip();
        return s.isEmpty() ? null : s;
    }
}
