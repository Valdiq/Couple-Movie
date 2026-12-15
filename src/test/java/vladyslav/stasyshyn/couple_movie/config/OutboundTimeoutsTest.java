package vladyslav.stasyshyn.couple_movie.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.http.client.HttpClientAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** IMP-11: OMDb, TMDB (shared RestClient.Builder) and SMTP never wait forever on a slow server. */
class OutboundTimeoutsTest {

    private static StandardEnvironment defaults() throws Exception {
        StandardEnvironment env = new StandardEnvironment();
        PropertySource<?> base = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml")).get(0);
        env.getPropertySources().addLast(base);
        return env;
    }

    @Test
    void defaultsSetHttpAndMailTimeouts() throws Exception {
        StandardEnvironment env = defaults();
        assertThat(env.getProperty("spring.http.client.connect-timeout")).isEqualTo("5s");
        assertThat(env.getProperty("spring.http.client.read-timeout")).isEqualTo("10s");
        assertThat(env.getProperty("spring.mail.properties.mail.smtp.connectiontimeout")).isEqualTo("5000");
        assertThat(env.getProperty("spring.mail.properties.mail.smtp.timeout")).isEqualTo("10000");
        assertThat(env.getProperty("spring.mail.properties.mail.smtp.writetimeout")).isEqualTo("10000");
    }

    @Test
    void readTimeoutAppliesToRestClientsFromTheSharedBuilder() throws Exception {
        // A server that accepts the connection and never answers.
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread acceptor = Thread.startVirtualThread(() -> {
                try (Socket ignored = silent.accept()) {
                    Thread.sleep(10_000);
                } catch (Exception ignored) {
                    // closed by the test
                }
            });
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(HttpMessageConvertersAutoConfiguration.class,
                            HttpClientAutoConfiguration.class, RestClientAutoConfiguration.class))
                    .withPropertyValues("spring.http.client.connect-timeout=1s", "spring.http.client.read-timeout=300ms")
                    .run(context -> {
                        RestClient client = context.getBean(RestClient.Builder.class)
                                .baseUrl("http://127.0.0.1:" + silent.getLocalPort()).build();
                        long start = System.nanoTime();
                        assertThatThrownBy(() -> client.get().uri("/").retrieve().body(String.class))
                                .isInstanceOf(ResourceAccessException.class);
                        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(5_000);
                    });
            acceptor.interrupt();
        }
    }
}
