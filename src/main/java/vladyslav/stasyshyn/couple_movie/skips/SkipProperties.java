package vladyslav.stasyshyn.couple_movie.skips;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * F-09: how skips are weighed, bound from {@code app.skips}.
 *
 * @param halfLifeDays a skip counts half as much after this many days
 * @param maxAgeDays   skips older than this are ignored and deleted by the nightly clean-up
 * @param maxEvents    the most recent skips read per ranking, to keep one ranking cheap
 * @param lowRating    an imported rating at or below this (0.5 to 5) counts as a skip
 */
@ConfigurationProperties(prefix = "app.skips")
public record SkipProperties(@DefaultValue("30") int halfLifeDays,
                             @DefaultValue("180") int maxAgeDays,
                             @DefaultValue("500") int maxEvents,
                             @DefaultValue("2.0") double lowRating) {
}
