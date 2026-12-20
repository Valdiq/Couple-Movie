package vladyslav.stasyshyn.couple_movie.translation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * F-13: translation backfill settings, bound from {@code app.translation}.
 *
 * @param tmdbBaseUrl           TMDB API v3 base URL (a fake server in tests)
 * @param tmdbMaxRequests       TMDB calls allowed per {@code tmdbWindow} (TMDB's limit is about 40 per 10 s)
 * @param tmdbWindow            the rate-limit window
 * @param maxAttempts           TMDB lookups per film before it is given up (counted across runs)
 * @param batchSize             films read from the database at a time
 * @param aiEnabled             fill missing plots with the model (also needs {@code app.ai.enabled})
 * @param aiModel               model for gap translations (Flash-Lite: cheap and good enough for plots)
 * @param aiBatchSize           plots per model call (one language per call)
 * @param aiMaxOutputTokens     output cap of one model call
 * @param aiRunTokenBudget      estimated tokens one run may spend on translations; also limited by the daily AI budget
 * @param aiDailyBudgetShare    the backfill stops once today's AI total (chat included) reaches this share of the daily
 *                              budget, so the chat always keeps the rest
 * @param aiInputUsdPerMillion  price of a million input tokens, only for the logged cost estimate
 * @param aiOutputUsdPerMillion price of a million output tokens, only for the logged cost estimate
 */
@ConfigurationProperties(prefix = "app.translation")
public record TranslationProperties(
        @DefaultValue("https://api.themoviedb.org/3") String tmdbBaseUrl,
        @DefaultValue("40") int tmdbMaxRequests,
        @DefaultValue("10s") Duration tmdbWindow,
        @DefaultValue("3") int maxAttempts,
        @DefaultValue("100") int batchSize,
        @DefaultValue("true") boolean aiEnabled,
        @DefaultValue("gemini-3.5-flash-lite") String aiModel,
        @DefaultValue("20") int aiBatchSize,
        @DefaultValue("8192") int aiMaxOutputTokens,
        @DefaultValue("1000000") long aiRunTokenBudget,
        @DefaultValue("0.5") double aiDailyBudgetShare,
        @DefaultValue("0.10") double aiInputUsdPerMillion,
        @DefaultValue("0.40") double aiOutputUsdPerMillion) {
}
