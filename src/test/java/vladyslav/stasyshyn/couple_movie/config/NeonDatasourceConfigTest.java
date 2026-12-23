package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.postgresql.Driver;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** IMP-11: Neon over plain JDBC, TLS required, a small pool that lets Neon scale to zero. */
class NeonDatasourceConfigTest {

    /** Neon suspends an idle compute after 5 minutes on the free plan. */
    private static final Duration NEON_SCALE_TO_ZERO = Duration.ofMinutes(5);

    private static List<PropertySource<?>> docs() throws Exception {
        return new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
    }

    private static StandardEnvironment env(Map<String, Object> overrides, PropertySource<?>... sources) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("overrides", overrides));
        for (PropertySource<?> source : sources) {
            env.getPropertySources().addLast(source);
        }
        return env;
    }

    @Test
    void tlsIsRequiredByDefault() throws Exception {
        StandardEnvironment env = env(Map.of(), docs().get(0));
        assertThat(env.getProperty("spring.datasource.hikari.data-source-properties.sslmode")).isEqualTo("require");
    }

    @Test
    void poolIsSmallAndDrainsBeforeNeonScalesToZero() throws Exception {
        StandardEnvironment env = env(Map.of(), docs().get(0));
        long idleTimeout = Long.parseLong(env.getProperty("spring.datasource.hikari.idle-timeout"));
        long keepalive = Long.parseLong(env.getProperty("spring.datasource.hikari.keepalive-time"));
        long maxLifetime = Long.parseLong(env.getProperty("spring.datasource.hikari.max-lifetime"));

        assertThat(env.getProperty("spring.datasource.hikari.maximum-pool-size", Integer.class)).isEqualTo(5);
        assertThat(env.getProperty("spring.datasource.hikari.minimum-idle", Integer.class)).isZero();
        assertThat(idleTimeout).isLessThan(NEON_SCALE_TO_ZERO.toMillis());
        assertThat(keepalive).as("off: a keepalive query would reset Neon's idle clock").isZero();
        assertThat(maxLifetime).isGreaterThan(idleTimeout);
        assertThat(env(Map.of("DB_POOL_MAX", "3"), docs().get(0))
                .getProperty("spring.datasource.hikari.maximum-pool-size", Integer.class)).isEqualTo(3);
    }

    @Test
    void localProfileTurnsTlsOffForDockerCompose() throws Exception {
        List<PropertySource<?>> docs = docs();
        StandardEnvironment env = env(Map.of(), docs.get(1), docs.get(0));
        assertThat(env.getProperty("spring.datasource.hikari.data-source-properties.sslmode")).isEqualTo("disable");
    }

    @Test
    void sslModeInTheNeonUrlWinsOverTheDefault() {
        Properties defaults = new Properties();
        defaults.setProperty("sslmode", "require");
        Properties parsed = Driver.parseURL(
                "jdbc:postgresql://ep-example-123.eu-central-1.aws.neon.tech/neondb?sslmode=verify-full", defaults);
        assertThat(parsed).isNotNull();
        assertThat(parsed.getProperty("sslmode")).isEqualTo("verify-full");
    }

    @Test
    void cloudSqlSocketFactoryIsGone() {
        assertThatThrownBy(() -> Class.forName("com.google.cloud.sql.postgres.SocketFactory"))
                .isInstanceOf(ClassNotFoundException.class);
    }
}
