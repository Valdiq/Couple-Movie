package vladyslav.stasyshyn.couple_movie.system;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** What Google billed, from the Cloud Billing export in BigQuery. Google delivers it hours (sometimes a day) late. */
@Component
public class CostClient {

    static final int CHART_DAYS = 30;

    public enum Part {BACKEND, AI, BACKUPS, OTHER}

    /** @param cost before credits; {@code credits} is zero or negative, so what is paid is the sum of the two */
    public record Amount(double cost, double credits) {
        Amount plus(Amount other) {
            return new Amount(cost + other.cost, credits + other.credits);
        }
    }

    public record DayCost(LocalDate day, Map<Part, Double> costs) {
    }

    /**
     * @param month        since the start of this month (UTC), per part
     * @param backendByEnv the backend part per environment; "unknown" is use from before the services had the label
     * @param services     Google's own service names, for whoever wants to compare with the invoice
     * @param days         the last 30 days, before credits
     * @param exportedAt   when Google last added data
     */
    public record Costs(String currency, Map<Part, Amount> month, Map<String, Amount> backendByEnv,
                        Map<String, Amount> services, List<DayCost> days, Instant exportedAt) {
    }

    private static final String SQL = """
            SELECT CAST(DATE(usage_start_time) AS STRING), service.description,
              (SELECT l.value FROM UNNEST(labels) l WHERE l.key = 'env' LIMIT 1) AS env,
              SUM(cost), SUM(IFNULL((SELECT SUM(c.amount) FROM UNNEST(credits) c), 0)),
              ANY_VALUE(currency), UNIX_SECONDS(MAX(export_time))
            FROM `%s.%s.gcp_billing_export_v1_*`
            WHERE project.id = @project AND usage_start_time >= TIMESTAMP(@since)
            GROUP BY 1, 2, 3
            """;

    private final SystemProperties props;
    private final GoogleToken token;
    private final RestClient http;

    public CostClient(RestClient.Builder builder, SystemProperties props, GoogleToken token) {
        this.props = props;
        this.token = token;
        this.http = SystemHttp.client(builder, props.bigQueryUrl(), props);
    }

    public boolean enabled() {
        return !props.googleProject().isBlank() && !props.billingDataset().isBlank();
    }

    /** Empty while Google has not delivered anything yet. */
    public Optional<Costs> fetch() throws IOException {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate chartStart = today.minusDays(CHART_DAYS - 1L);
        LocalDate since = monthStart.isBefore(chartStart) ? monthStart : chartStart;
        // Table names cannot be parameters; both parts come from our own settings, never from a request.
        String sql = SQL.formatted(identifier(props.googleProject()), identifier(props.billingDataset()));
        String bearer = token.get();
        JsonNode body;
        try {
            body = http.post().uri("/bigquery/v2/projects/{project}/queries", props.googleProject())
                    .headers(h -> h.setBearerAuth(bearer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("query", sql, "useLegacySql", false, "location", props.billingLocation(),
                            "timeoutMs", 10_000, "maxResults", 5_000,
                            // A stop in case the table ever grows: 1 GB of the 1 TB that is free each month.
                            "maximumBytesBilled", "1000000000",
                            "parameterMode", "NAMED", "queryParameters", List.of(
                                    parameter("project", props.googleProject()), parameter("since", since.toString()))))
                    .retrieve().body(JsonNode.class);
        } catch (HttpClientErrorException e) {
            // The export creates its table with the first data; until then the wildcard matches nothing.
            if (e.getResponseBodyAsString().contains("does not match any table")) {
                return Optional.empty();
            }
            throw e;
        }
        if (body == null || !body.path("jobComplete").asBoolean()) {
            throw new IOException("the billing query did not finish in time");
        }
        return body.path("rows").isEmpty() ? Optional.empty() : Optional.of(summarize(body.path("rows"), monthStart, chartStart, today));
    }

    private static Costs summarize(JsonNode rows, LocalDate monthStart, LocalDate chartStart, LocalDate today) {
        Map<Part, Amount> month = new EnumMap<>(Part.class);
        Map<String, Amount> byEnv = new TreeMap<>();
        Map<String, Amount> services = new TreeMap<>();
        Map<LocalDate, Map<Part, Double>> days = new TreeMap<>();
        for (Part part : Part.values()) {
            month.put(part, new Amount(0, 0));
        }
        for (LocalDate d = chartStart; !d.isAfter(today); d = d.plusDays(1)) {
            days.put(d, new EnumMap<>(Part.class));
        }
        String currency = "EUR";
        long exported = 0;
        for (JsonNode row : rows) {
            JsonNode f = row.path("f");
            LocalDate day = LocalDate.parse(f.path(0).path("v").asText());
            String service = f.path(1).path("v").asText("");
            Part part = part(service);
            Amount amount = new Amount(f.path(3).path("v").asDouble(), f.path(4).path("v").asDouble());
            currency = f.path(5).path("v").asText(currency);
            exported = Math.max(exported, f.path(6).path("v").asLong());
            if (!day.isBefore(monthStart)) {
                month.merge(part, amount, Amount::plus);
                services.merge(service, amount, Amount::plus);
                if (part == Part.BACKEND) {
                    byEnv.merge(f.path(2).path("v").asText("unknown"), amount, Amount::plus);
                }
            }
            if (days.containsKey(day)) {
                days.get(day).merge(part, amount.cost(), Double::sum);
            }
        }
        List<DayCost> chart = new ArrayList<>();
        days.forEach((day, costs) -> chart.add(new DayCost(day, costs)));
        return new Costs(currency, month, byEnv, services, chart, Instant.ofEpochSecond(exported));
    }

    static Part part(String service) {
        String s = service.toLowerCase(Locale.ROOT);
        if (s.contains("cloud run")) {
            return Part.BACKEND;
        }
        // Google renames its AI products now and then.
        if (s.contains("vertex") || s.contains("gemini") || s.contains("generative") || s.contains("agent platform")) {
            return Part.AI;
        }
        return s.contains("cloud storage") ? Part.BACKUPS : Part.OTHER;
    }

    private static Map<String, Object> parameter(String name, String value) {
        return Map.of("name", name, "parameterType", Map.of("type", "STRING"), "parameterValue", Map.of("value", value));
    }

    private static String identifier(String value) {
        if (!value.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalStateException("app.system google-project and billing-dataset may only hold letters, digits, - and _");
        }
        return value;
    }
}
