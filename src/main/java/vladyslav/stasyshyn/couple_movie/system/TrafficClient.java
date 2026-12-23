package vladyslav.stasyshyn.couple_movie.system;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Requests, errors, speed and running servers of every environment's Cloud Run service, from Cloud Monitoring. */
@Component
public class TrafficClient {

    /** What the page can show: how far back, and how long one bar of the chart is. */
    public enum Range {
        HOUR(Duration.ofHours(1), Duration.ofMinutes(2)),
        DAY(Duration.ofDays(1), Duration.ofHours(1)),
        WEEK(Duration.ofDays(7), Duration.ofHours(6)),
        MONTH(Duration.ofDays(30), Duration.ofDays(1));

        final Duration length;
        final Duration step;

        Range(Duration length, Duration step) {
            this.length = length;
            this.step = step;
        }
    }

    /** One bar: the requests in the step that ends at {@code end}. */
    public record Point(Instant end, long requests, long serverErrors) {
    }

    /**
     * @param clientErrors 4xx answers (for example signed-out calls); not a fault of the server
     * @param p50Ms        half of the requests were faster; null without requests
     * @param serversNow   containers running in the last minutes, idle ones included
     * @param serverHours  billed server time since the start of the month (UTC)
     */
    public record ServiceTraffic(String environment, long requests, long clientErrors, long serverErrors, Long p50Ms,
                                 Long p95Ms, long serversNow, double serverHours, List<Point> points) {
    }

    private record Series(String service, String second, List<Value> values) {
    }

    private record Value(Instant end, double value) {
    }

    private final SystemProperties props;
    private final GoogleToken token;
    private final RestClient http;

    public TrafficClient(RestClient.Builder builder, SystemProperties props, GoogleToken token) {
        this.props = props;
        this.token = token;
        this.http = SystemHttp.client(builder, props.monitoringUrl(), props);
    }

    public boolean enabled() {
        return !props.googleProject().isBlank();
    }

    public List<ServiceTraffic> fetch(Range range) throws IOException {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        Instant monthStart = YearMonth.now(ZoneOffset.UTC).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Duration monthSoFar = Duration.between(monthStart, now);
        String classLabel = "metric.labels.response_code_class";

        List<Series> requests = query("request_count", now, range.length, range.step, "ALIGN_DELTA", "REDUCE_SUM", classLabel);
        List<Series> p50 = query("request_latencies", now, range.length, range.length, "ALIGN_DELTA", "REDUCE_PERCENTILE_50", null);
        List<Series> p95 = query("request_latencies", now, range.length, range.length, "ALIGN_DELTA", "REDUCE_PERCENTILE_95", null);
        List<Series> servers = query("container/instance_count", now, Duration.ofMinutes(6), Duration.ofMinutes(1),
                "ALIGN_MAX", "REDUCE_SUM", null);
        // Alignment periods start at one minute.
        List<Series> billed = monthSoFar.toMinutes() < 1 ? List.of()
                : query("container/billable_instance_time", now, monthSoFar, monthSoFar, "ALIGN_DELTA", "REDUCE_SUM", null);

        List<ServiceTraffic> out = new ArrayList<>();
        for (String environment : List.of("production", "staging")) {
            String service = props.servicePrefix() + environment;
            Map<Instant, long[]> bars = new TreeMap<>();
            for (Instant end = now; end.isAfter(now.minus(range.length)); end = end.minus(range.step)) {
                bars.put(end, new long[2]);
            }
            long all = 0;
            long client = 0;
            long server = 0;
            for (Series s : requests) {
                if (!service.equals(s.service())) {
                    continue;
                }
                for (Value v : s.values()) {
                    long n = Math.round(v.value());
                    boolean failed = "5xx".equals(s.second());
                    all += n;
                    client += "4xx".equals(s.second()) ? n : 0;
                    server += failed ? n : 0;
                    long[] bar = bars.computeIfAbsent(v.end(), k -> new long[2]);
                    bar[0] += n;
                    bar[1] += failed ? n : 0;
                }
            }
            out.add(new ServiceTraffic(environment, all, client, server, rounded(latest(p50, service)),
                    rounded(latest(p95, service)), Math.round(orZero(latest(servers, service))),
                    orZero(latest(billed, service)) / 3600,
                    bars.entrySet().stream().map(e -> new Point(e.getKey(), e.getValue()[0], e.getValue()[1])).toList()));
        }
        return out;
    }

    private List<Series> query(String metric, Instant end, Duration length, Duration period, String aligner,
                               String reducer, String secondLabel) throws IOException {
        String filter = "metric.type=\"run.googleapis.com/" + metric + "\" AND resource.type=\"cloud_run_revision\""
                + " AND resource.labels.service_name=starts_with(\"" + props.servicePrefix() + "\")";
        String bearer = token.get();
        JsonNode body = http.get()
                .uri(b -> {
                    b.path("/v3/projects/{project}/timeSeries")
                            .queryParam("filter", "{filter}")
                            .queryParam("interval.startTime", "{start}")
                            .queryParam("interval.endTime", "{end}")
                            .queryParam("aggregation.alignmentPeriod", "{period}")
                            .queryParam("aggregation.perSeriesAligner", aligner)
                            .queryParam("aggregation.crossSeriesReducer", reducer)
                            .queryParam("aggregation.groupByFields", "resource.labels.service_name");
                    if (secondLabel != null) {
                        b.queryParam("aggregation.groupByFields", secondLabel);
                    }
                    return b.build(props.googleProject(), filter, end.minus(length).toString(), end.toString(),
                            period.toSeconds() + "s");
                })
                .headers(h -> h.setBearerAuth(bearer))
                .retrieve()
                .body(JsonNode.class);
        List<Series> out = new ArrayList<>();
        if (body == null) {
            return out;
        }
        for (JsonNode s : body.path("timeSeries")) {
            List<Value> values = new ArrayList<>();
            for (JsonNode p : s.path("points")) {
                JsonNode v = p.path("value");
                // int64 values arrive as strings.
                double number = v.has("int64Value") ? v.path("int64Value").asDouble() : v.path("doubleValue").asDouble();
                values.add(new Value(Instant.parse(p.path("interval").path("endTime").asText()), number));
            }
            out.add(new Series(s.path("resource").path("labels").path("service_name").asText(),
                    s.path("metric").path("labels").path("response_code_class").asText(null), values));
        }
        return out;
    }

    /** The API lists the newest point first. */
    private static Double latest(List<Series> series, String service) {
        return series.stream().filter(s -> service.equals(s.service()) && !s.values().isEmpty())
                .findFirst().map(s -> s.values().get(0).value()).filter(Double::isFinite).orElse(null);
    }

    private static Long rounded(Double value) {
        return value == null ? null : Long.valueOf(Math.round(value));
    }

    private static double orZero(Double value) {
        return value == null ? 0 : value;
    }
}
