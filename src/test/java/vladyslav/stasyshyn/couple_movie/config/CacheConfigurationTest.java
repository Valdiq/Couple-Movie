package vladyslav.stasyshyn.couple_movie.config;

import com.github.benmanes.caffeine.cache.Cache;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Load test: the app caches are bounded and expire (they were plain maps that only the midnight job cleared). */
class CacheConfigurationTest {

    @SuppressWarnings("unchecked")
    private final ObjectProvider<CacheManager> provider = mock(ObjectProvider.class);
    private final CacheConfiguration config = new CacheConfiguration(provider);
    private final CacheManager manager = config.cacheManager(Duration.ofMinutes(15), Duration.ofHours(6));

    private Cache<Object, Object> nativeCache(String name) {
        return ((CaffeineCache) manager.getCache(name)).getNativeCache();
    }

    @Test
    void everyCacheIsBoundedAndExpires() {
        assertThat(nativeCache("recommendations").policy().expireAfterWrite().orElseThrow().getExpiresAfter())
                .isEqualTo(Duration.ofMinutes(15));
        assertThat(nativeCache("groupRecommendations").policy().expireAfterWrite().orElseThrow().getExpiresAfter())
                .isEqualTo(Duration.ofMinutes(15));
        assertThat(nativeCache("trendingMovies").policy().expireAfterWrite().orElseThrow().getExpiresAfter())
                .isEqualTo(Duration.ofHours(6));
        assertThat(nativeCache("recommendations").policy().eviction().orElseThrow().getMaximum()).isEqualTo(10_000);
        assertThat(nativeCache("anyOther").policy().eviction()).isPresent();
    }

    @Test
    void theNightlyJobClearsTheRecommendations() {
        when(provider.getObject()).thenReturn(manager);
        manager.getCache("recommendations").put(1L, "r");
        manager.getCache("groupRecommendations").put(2L, "g");

        config.evictRecommendationsCache();

        assertThat(manager.getCache("recommendations").get(1L)).isNull();
        assertThat(manager.getCache("groupRecommendations").get(2L)).isNull();
    }
}
