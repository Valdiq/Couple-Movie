package vladyslav.stasyshyn.couple_movie.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;

/**
 * The app caches. Load test: they were plain maps (no expiry, no size bound), so every user's recommendations stayed
 * in memory until midnight. Now each cache has a size bound and a short time to live; the per-user recommendations
 * are still evicted at once when the user's favourites, couple list, ratings or skips change.
 */
@Configuration
@EnableScheduling
public class CacheConfiguration {

    static final String RECOMMENDATIONS = "recommendations";
    static final String GROUP_RECOMMENDATIONS = "groupRecommendations";
    static final String TRENDING = "trendingMovies";

    private final ObjectProvider<CacheManager> cacheManager;

    public CacheConfiguration(ObjectProvider<CacheManager> cacheManager) {
        this.cacheManager = cacheManager;
    }

    @Bean
    CacheManager cacheManager(@Value("${app.cache.recommendations-ttl:15m}") Duration recommendationsTtl,
                              @Value("${app.cache.trending-ttl:6h}") Duration trendingTtl) {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        // Any other cache name: bounded, one hour.
        manager.setCaffeine(Caffeine.newBuilder().maximumSize(1_000).expireAfterWrite(Duration.ofHours(1)));
        manager.registerCustomCache(RECOMMENDATIONS,
                Caffeine.newBuilder().maximumSize(10_000).expireAfterWrite(recommendationsTtl).build());
        manager.registerCustomCache(GROUP_RECOMMENDATIONS,
                Caffeine.newBuilder().maximumSize(2_000).expireAfterWrite(recommendationsTtl).build());
        manager.registerCustomCache(TRENDING,
                Caffeine.newBuilder().maximumSize(10).expireAfterWrite(trendingTtl).build());
        return manager;
    }

    @Scheduled(cron = "0 0 0 * * *")
    public void evictRecommendationsCache() {
        CacheManager caches = cacheManager.getObject();
        var recommendationsCache = caches.getCache(RECOMMENDATIONS);
        if (recommendationsCache != null) {
            recommendationsCache.clear();
        }
        var groupRecommendationsCache = caches.getCache(GROUP_RECOMMENDATIONS);
        if (groupRecommendationsCache != null) {
            groupRecommendationsCache.clear();
        }
    }
}
