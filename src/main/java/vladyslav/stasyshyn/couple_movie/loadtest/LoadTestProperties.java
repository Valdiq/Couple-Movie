package vladyslav.stasyshyn.couple_movie.loadtest;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * IMP-17: staging load test support, bound from {@code app.loadtest}. Everything here is off unless
 * {@code seed-enabled} is true (env {@code LOADTEST_SEED_ENABLED}); production never sets it.
 *
 * @param seedEnabled turns on the admin seeding endpoints and the per-IP rate-limit exemption for load-test users
 * @param maxUsers    upper bound of synthetic users one seed call may create
 */
@ConfigurationProperties(prefix = "app.loadtest")
public record LoadTestProperties(boolean seedEnabled, int maxUsers) {

    public LoadTestProperties {
        maxUsers = maxUsers <= 0 ? 200 : maxUsers;
    }
}
