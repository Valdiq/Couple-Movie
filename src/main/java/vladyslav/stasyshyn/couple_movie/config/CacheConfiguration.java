package vladyslav.stasyshyn.couple_movie.config;

import lombok.RequiredArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@RequiredArgsConstructor
public class CacheConfiguration {

    private final CacheManager cacheManager;

    @Scheduled(cron = "0 0 0 * * *")
    public void evictRecommendationsCache() {
        var recommendationsCache = cacheManager.getCache("recommendations");
        if (recommendationsCache != null) {
            recommendationsCache.clear();
        }
        var groupRecommendationsCache = cacheManager.getCache("groupRecommendations");
        if (groupRecommendationsCache != null) {
            groupRecommendationsCache.clear();
        }
    }
}
