package vladyslav.stasyshyn.couple_movie.watch;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * F-03: where-to-watch settings, bound from {@code app.watch}. The TMDB base URL and key are the F-13 ones.
 *
 * @param cacheTtl           how long a film's providers are served from the database before TMDB is asked again
 * @param catalogTtl         how long a country's provider list and the country list stay in memory
 * @param timeout            connect and read timeout of one TMDB call (a person is waiting for it)
 * @param maxFetchesPerCheck films looked up on TMDB at most when Surprise Me filters by "my services"; the rest of
 *                           the candidates count only when already cached
 * @param maxServices        services one person can pick
 */
@ConfigurationProperties(prefix = "app.watch")
public record WatchProperties(
        @DefaultValue("24h") Duration cacheTtl,
        @DefaultValue("24h") Duration catalogTtl,
        @DefaultValue("3s") Duration timeout,
        @DefaultValue("5") int maxFetchesPerCheck,
        @DefaultValue("30") int maxServices) {
}
