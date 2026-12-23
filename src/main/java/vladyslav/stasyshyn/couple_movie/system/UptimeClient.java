package vladyslav.stasyshyn.couple_movie.system;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** The checks set up in UptimeRobot, with a read-only key. */
@Component
public class UptimeClient {

    public enum Status {UP, DOWN, PAUSED, UNKNOWN}

    /**
     * @param since   when the check last changed (went up, went down or was paused); null when UptimeRobot gives none
     * @param percent share of time it was up in the last 7 and 30 days; null while paused or unknown
     */
    public record Monitor(String name, String url, Status status, Instant since, Double percent7, Double percent30) {
    }

    private final SystemProperties props;
    private final RestClient http;

    public UptimeClient(RestClient.Builder builder, SystemProperties props) {
        this.props = props;
        this.http = SystemHttp.client(builder, props.uptimeRobotUrl(), props);
    }

    public boolean enabled() {
        return !props.uptimeRobotKey().isBlank();
    }

    public List<Monitor> fetch() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("api_key", props.uptimeRobotKey().strip());
        form.add("format", "json");
        form.add("custom_uptime_ratios", "7-30");
        form.add("logs", "1");
        form.add("logs_limit", "1");
        JsonNode body = http.post().uri("/v2/getMonitors").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form).retrieve().body(JsonNode.class);
        if (body == null || !"ok".equals(body.path("stat").asText())) {
            throw new IllegalStateException("UptimeRobot refused the request: "
                    + (body == null ? "no answer" : body.path("error").path("type").asText("unknown")));
        }
        List<Monitor> out = new ArrayList<>();
        for (JsonNode m : body.path("monitors")) {
            Status status = switch (m.path("status").asInt(-1)) {
                case 0 -> Status.PAUSED;
                case 2 -> Status.UP;
                case 8, 9 -> Status.DOWN;
                default -> Status.UNKNOWN;
            };
            long changed = m.path("logs").path(0).path("datetime").asLong();
            String[] ratios = m.path("custom_uptime_ratio").asText("").split("-");
            boolean counted = status == Status.UP || status == Status.DOWN;
            out.add(new Monitor(m.path("friendly_name").asText(), m.path("url").asText(), status,
                    changed > 0 ? Instant.ofEpochSecond(changed) : null,
                    counted ? ratio(ratios, 0) : null, counted ? ratio(ratios, 1) : null));
        }
        return out;
    }

    private static Double ratio(String[] ratios, int index) {
        try {
            return index < ratios.length ? Double.valueOf(ratios[index]) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
