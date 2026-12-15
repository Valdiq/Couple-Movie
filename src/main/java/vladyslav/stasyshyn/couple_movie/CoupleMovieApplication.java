package vladyslav.stasyshyn.couple_movie;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import vladyslav.stasyshyn.couple_movie.ai.AiChatProperties;
import org.springframework.cache.annotation.EnableCaching;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties;

@SpringBootApplication
@EnableCaching
@EnableConfigurationProperties({PlanLimitsProperties.class, AiChatProperties.class})
public class CoupleMovieApplication {
    public static void main(String[] args) {
        SpringApplication.run(CoupleMovieApplication.class, args);
    }
}