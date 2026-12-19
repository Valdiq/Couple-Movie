package vladyslav.stasyshyn.couple_movie.config;

import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Before the first migration of a database the old app created (tables, no Flyway history), check that it
 * really has the V1 schema; only then let baseline-on-migrate mark it as version 1 and apply V2 onwards.
 */
@Configuration
public class FlywayConfiguration {

    @Bean
    FlywayMigrationStrategy legacyCheckingMigrationStrategy() {
        return flyway -> {
            LegacySchemaGuard.checkBeforeBaseline(flyway.getConfiguration().getDataSource());
            flyway.migrate();
        };
    }
}
