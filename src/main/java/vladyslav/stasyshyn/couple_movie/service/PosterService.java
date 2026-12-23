package vladyslav.stasyshyn.couple_movie.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vladyslav.stasyshyn.couple_movie.dto.omdb.OmdbMovieDetails;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.translation.TmdbTranslationClient;

import java.net.URI;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A working poster for a film whose stored one is missing or no longer loads. The card asks when that happens. TMDB
 * comes first (free, stable links), then OMDb. The answer replaces the stored poster when that one is really gone, so
 * the next person gets it with the list.
 */
@Service
@Slf4j
public class PosterService {

    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,10}");
    /** Only these are ever requested from the server; the catalogue's posters come from them. */
    private static final Set<String> POSTER_HOSTS = Set.of("m.media-amazon.com", "images-na.ssl-images-amazon.com",
            "ia.media-imdb.com", "image.tmdb.org");
    private static final int MAX_REMEMBERED = 5000;

    private final MovieRepository movies;
    private final TmdbTranslationClient tmdb;
    private final OmdbService omdb;
    private final RestClient images;
    /** Answers of this instance, "no poster anywhere" included, so a film is looked up once. */
    private final Map<String, Optional<String>> known = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Optional<String>> eldest) {
            return size() > MAX_REMEMBERED;
        }
    });

    public PosterService(MovieRepository movies, TmdbTranslationClient tmdb, OmdbService omdb) {
        this.movies = movies;
        this.tmdb = tmdb;
        this.omdb = omdb;
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(3000);
        http.setReadTimeout(3000);
        this.images = RestClient.builder().requestFactory(http).build();
    }

    /** The poster to show instead of the stored one, or empty when neither TMDB nor OMDb has one. */
    public Optional<String> find(String imdbId) {
        if (imdbId == null || !IMDB_ID.matcher(imdbId).matches()) {
            throw new BadRequestException("Not a valid IMDb id.");
        }
        Optional<String> answer = known.get(imdbId);
        if (answer != null) {
            return answer;
        }
        String stored = movies.findPosterByImdbId(imdbId);
        try {
            Optional<String> fresh = tmdb.findPoster(imdbId).or(() -> fromOmdb(imdbId));
            known.put(imdbId, fresh);
            fresh.filter(url -> !url.equals(stored) && (!usable(stored) || isGone(stored)))
                    .ifPresent(url -> movies.updatePoster(imdbId, url));
            return fresh;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (RuntimeException e) {
            // Not remembered: the next card may have more luck.
            log.warn("No poster lookup for {}: {}", imdbId, e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<String> fromOmdb(String imdbId) {
        OmdbMovieDetails details;
        try {
            details = omdb.getMovieDetails(imdbId);
        } catch (RestClientException e) {
            // The message can hold the request URL with the key.
            throw new IllegalStateException("OMDb request failed (" + e.getClass().getSimpleName() + ")");
        }
        return Optional.ofNullable(details).map(OmdbMovieDetails::poster).filter(PosterService::usable);
    }

    static boolean usable(String poster) {
        return poster != null && !poster.isBlank() && !"N/A".equals(poster);
    }

    /** Whether the image host itself says the picture is not there; a timeout or a server error proves nothing. */
    private boolean isGone(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return true;
        }
        if (uri.getHost() == null || !POSTER_HOSTS.contains(uri.getHost())) {
            return false;
        }
        try {
            HttpStatusCode status = images.head().uri(uri).retrieve()
                    .onStatus(HttpStatusCode::isError, (request, response) -> { }).toBodilessEntity().getStatusCode();
            return status.is4xxClientError() && status.value() != 429;
        } catch (ResourceAccessException e) {
            return e.getCause() instanceof UnknownHostException;
        } catch (RestClientException e) {
            return false;
        }
    }
}
