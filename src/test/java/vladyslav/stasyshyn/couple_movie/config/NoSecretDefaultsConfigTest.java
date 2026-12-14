package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * S-01, D-02, D-03: the default (non-profile) config must not carry secret fallbacks, so a deploy
 * that misses a secret fails at startup instead of running with a public value.
 */
class NoSecretDefaultsConfigTest {

    @Test
    void baseConfigHasNoSecretDefaults() throws Exception {
        List<PropertySource<?>> docs = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        PropertySource<?> base = docs.get(0);

        assertThat(value(base, "app.jwt.secret")).isEqualTo("${JWT_SECRET}");
        assertThat(value(base, "app.meilisearch.api-key")).isEqualTo("${MEILISEARCH_API_KEY}");
        assertThat(value(base, "spring.datasource.password")).isEqualTo("${DATASOURCE_PASSWORD}");
        // Stripe may be absent (payments disabled), but never defaults to a usable value.
        assertThat(value(base, "stripe.api-key")).isEqualTo("${STRIPE_API_KEY:}");
        assertThat(value(base, "stripe.price-id")).isEqualTo("${STRIPE_PRICE_ID:}");
        assertThat(value(base, "stripe.webhook-secret")).isEqualTo("${STRIPE_WEBHOOK_SECRET:}");
    }

    @Test
    void fakeDefaultsOnlyLiveInTheLocalProfile() throws Exception {
        List<PropertySource<?>> docs = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        for (PropertySource<?> doc : docs.subList(1, docs.size())) {
            assertThat(value(doc, "spring.config.activate.on-profile")).isEqualTo("local");
        }
    }

    private static String value(PropertySource<?> source, String key) {
        Object v = source.getProperty(key);
        return v == null ? null : v.toString();
    }
}
