package vladyslav.stasyshyn.couple_movie;

import vladyslav.stasyshyn.couple_movie.ai.embedding.EmbeddingProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import vladyslav.stasyshyn.couple_movie.translation.TranslationProperties;
import vladyslav.stasyshyn.couple_movie.ai.AiChatProperties;
import org.springframework.cache.annotation.EnableCaching;
import vladyslav.stasyshyn.couple_movie.history.HistoryImportProperties;
import vladyslav.stasyshyn.couple_movie.skips.SkipProperties;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeProperties;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties;
import vladyslav.stasyshyn.couple_movie.push.PushProperties;
import vladyslav.stasyshyn.couple_movie.loadtest.LoadTestProperties;
import vladyslav.stasyshyn.couple_movie.system.SystemProperties;
import vladyslav.stasyshyn.couple_movie.watch.WatchProperties;

@SpringBootApplication
@EnableCaching
@EnableConfigurationProperties({PlanLimitsProperties.class, AiChatProperties.class, EmbeddingProperties.class,
        HistoryImportProperties.class, LiveSwipeProperties.class, PushProperties.class, SkipProperties.class,
        LoadTestProperties.class, TranslationProperties.class, WatchProperties.class, SystemProperties.class})
public class CoupleMovieApplication {
    public static void main(String[] args) {
        SpringApplication.run(CoupleMovieApplication.class, args);
    }
}