package vladyslav.stasyshyn.couple_movie.system;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Map;

/**
 * The admin System page (traffic, costs, database use, uptime), bound from {@code app.system}. A source without its
 * settings is reported as OFF; nothing is fetched unless an admin opens the page.
 *
 * @param googleProject     Google Cloud project of the Cloud Run services; empty turns traffic and costs off
 * @param servicePrefix     Cloud Run service name without its environment ("couple-movie-api-" + "staging")
 * @param billingDataset    BigQuery dataset of the Cloud Billing standard export; empty turns costs off
 * @param billingLocation   location of that dataset
 * @param neonProjects      environment to Neon project id
 * @param neonKeys          environment to a Neon API key scoped to that project
 * @param uptimeRobotKey    read-only UptimeRobot API key
 * @param aiPrices          model name to its list price (USD per million tokens)
 * @param timeout           connect and read timeout of one call to a source
 */
@ConfigurationProperties(prefix = "app.system")
public record SystemProperties(
        @DefaultValue("") String googleProject,
        @DefaultValue("couple-movie-api-") String servicePrefix,
        @DefaultValue("") String billingDataset,
        @DefaultValue("EU") String billingLocation,
        @DefaultValue Map<String, String> neonProjects,
        @DefaultValue Map<String, String> neonKeys,
        @DefaultValue("") String uptimeRobotKey,
        @DefaultValue Map<String, AiPrice> aiPrices,
        @DefaultValue("12s") Duration timeout,
        @DefaultValue("https://monitoring.googleapis.com") String monitoringUrl,
        @DefaultValue("https://bigquery.googleapis.com") String bigQueryUrl,
        @DefaultValue("https://console.neon.tech") String neonUrl,
        @DefaultValue("https://api.uptimerobot.com") String uptimeRobotUrl) {

    public record AiPrice(double input, double output) {
    }
}
