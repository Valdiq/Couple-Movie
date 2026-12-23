package vladyslav.stasyshyn.couple_movie.system;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;

/** How much of its free plan each Neon project has used this month. Asking Neon does not wake the database. */
@Component
public class NeonClient {

    /** Free plan, per project: 1 GB storage, 100 compute hours and 5 GB transfer a month (neon.com/docs/introduction/plans). */
    static final double COMPUTE_HOURS = 100;
    static final long STORAGE_BYTES = 1_000_000_000L;
    static final long TRANSFER_BYTES = 5_000_000_000L;

    public record Use(double used, double limit) {
    }

    /** @param resetsAt when Neon starts counting compute and transfer from zero */
    public record DatabaseUse(Use storageBytes, Use computeHours, Use transferBytes, Instant resetsAt, Instant lastActive) {
    }

    private final SystemProperties props;
    private final RestClient http;

    public NeonClient(RestClient.Builder builder, SystemProperties props) {
        this.props = props;
        this.http = SystemHttp.client(builder, props.neonUrl(), props);
    }

    public List<String> environments() {
        return List.of("production", "staging").stream().filter(e -> !value(props.neonProjects().get(e)).isEmpty()
                && !value(props.neonKeys().get(e)).isEmpty()).toList();
    }

    public DatabaseUse fetch(String environment) {
        JsonNode body = http.get().uri("/api/v2/projects/{id}", props.neonProjects().get(environment).strip())
                .headers(h -> h.setBearerAuth(props.neonKeys().get(environment).strip()))
                .retrieve().body(JsonNode.class);
        JsonNode p = body == null ? null : body.get("project");
        if (p == null || !p.has("compute_time_seconds")) {
            throw new IllegalStateException("Neon answered without usage numbers");
        }
        return new DatabaseUse(new Use(p.path("synthetic_storage_size").asDouble(), STORAGE_BYTES),
                new Use(p.path("compute_time_seconds").asDouble() / 3600, COMPUTE_HOURS),
                new Use(p.path("data_transfer_bytes").asDouble(), TRANSFER_BYTES),
                instant(p.path("consumption_period_end")), instant(p.path("compute_last_active_at")));
    }

    private static Instant instant(JsonNode node) {
        return node.isTextual() ? Instant.parse(node.asText()) : null;
    }

    private static String value(String s) {
        return s == null ? "" : s.strip();
    }
}
