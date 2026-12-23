package vladyslav.stasyshyn.couple_movie.system;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import vladyslav.stasyshyn.couple_movie.system.Section.State;
import vladyslav.stasyshyn.couple_movie.system.SystemStatusService.SystemStatus;
import vladyslav.stasyshyn.couple_movie.system.TrafficClient.Range;

import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The System page against stand-ins for Google, Neon and UptimeRobot that answer in their documented shapes. */
class SystemStatusServiceTest {

    record Call(String path, String query, String body, String auth) {
    }

    record Answer(int status, String body) {
    }

    private HttpServer server;
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private volatile Function<Call, Answer> answers;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            Call call = new Call(exchange.getRequestURI().getPath(),
                    query == null ? "" : URLDecoder.decode(query, StandardCharsets.UTF_8),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
                    exchange.getRequestHeaders().getFirst("Authorization"));
            calls.add(call);
            Answer answer = answers.apply(call);
            byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        answers = this::everythingWorks;
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void collectsEverySource() throws Exception {
        SystemStatus status = service(configured()).status(Range.DAY);

        assertThat(status.traffic().state()).isEqualTo(State.OK);
        TrafficClient.ServiceTraffic production = status.traffic().data().get(0);
        assertThat(production.environment()).isEqualTo("production");
        assertThat(production.requests()).isEqualTo(52);
        assertThat(production.clientErrors()).isEqualTo(10);
        assertThat(production.serverErrors()).isEqualTo(2);
        assertThat(production.p50Ms()).isEqualTo(120);
        assertThat(production.p95Ms()).isEqualTo(950);
        assertThat(production.serversNow()).isEqualTo(1);
        assertThat(production.serverHours()).isEqualTo(2);
        // Every hour has a bar, also the quiet ones, oldest first.
        assertThat(production.points()).hasSize(24).isSortedAccordingTo((a, b) -> a.end().compareTo(b.end()));
        assertThat(production.points().stream().mapToLong(TrafficClient.Point::requests).sum()).isEqualTo(52);
        TrafficClient.ServiceTraffic staging = status.traffic().data().get(1);
        assertThat(staging.requests()).isZero();
        assertThat(staging.p95Ms()).isNull();
        assertThat(staging.points()).hasSize(24);

        CostClient.Costs costs = status.costs().data();
        assertThat(costs.currency()).isEqualTo("PLN");
        assertThat(costs.month().get(CostClient.Part.BACKEND).cost()).isCloseTo(3.5, within(1e-9));
        assertThat(costs.month().get(CostClient.Part.BACKEND).credits()).isCloseTo(-1.0, within(1e-9));
        assertThat(costs.month().get(CostClient.Part.AI).cost()).isCloseTo(0.25, within(1e-9));
        assertThat(costs.backendByEnv()).containsOnlyKeys("production", "unknown");
        assertThat(costs.days()).hasSize(30);
        assertThat(costs.exportedAt()).isEqualTo(Instant.ofEpochSecond(1798000000L));

        NeonClient.DatabaseUse database = status.databases().get("production").data();
        assertThat(database.computeHours().used()).isEqualTo(8);
        assertThat(database.storageBytes().used()).isEqualTo(455_000_000);
        assertThat(database.resetsAt()).isEqualTo(Instant.parse("2027-01-01T00:00:00Z"));
        assertThat(status.databases()).containsOnlyKeys("production", "staging");

        List<UptimeClient.Monitor> monitors = status.uptime().data();
        assertThat(monitors).extracting(UptimeClient.Monitor::status)
                .containsExactly(UptimeClient.Status.UP, UptimeClient.Status.PAUSED);
        assertThat(monitors.get(0).percent7()).isEqualTo(99.5);
        assertThat(monitors.get(0).since()).isEqualTo(Instant.ofEpochSecond(1797000000L));
        assertThat(monitors.get(1).percent30()).isNull();
    }

    @Test
    void asksEachSourceTheRightQuestion() throws Exception {
        service(configured()).status(Range.WEEK);

        assertThat(calls).anySatisfy(c -> {
            assertThat(c.path()).isEqualTo("/v3/projects/demo-project/timeSeries");
            assertThat(c.query()).contains("metric.type=\"run.googleapis.com/request_count\"",
                    "starts_with(\"couple-movie-api-\")", "alignmentPeriod=21600s",
                    "groupByFields=resource.labels.service_name", "groupByFields=metric.labels.response_code_class");
            assertThat(c.auth()).isEqualTo("Bearer google-token");
        });
        assertThat(calls).anySatisfy(c -> {
            assertThat(c.path()).isEqualTo("/bigquery/v2/projects/demo-project/queries");
            assertThat(c.body()).contains("demo-project.billing_export.gcp_billing_export_v1_*", "\"location\":\"EU\"",
                    "maximumBytesBilled");
        });
        // Each database is asked with its own key.
        assertThat(calls).anySatisfy(c -> {
            assertThat(c.path()).isEqualTo("/api/v2/projects/prod-id");
            assertThat(c.auth()).isEqualTo("Bearer prod-key");
        });
        assertThat(calls).anySatisfy(c -> {
            assertThat(c.path()).isEqualTo("/api/v2/projects/stage-id");
            assertThat(c.auth()).isEqualTo("Bearer stage-key");
        });
    }

    @Test
    void addsUpTheBranchesWhenNeonLeavesTheProjectSizeOut() throws Exception {
        String project = "{\"project\":{\"compute_time_seconds\":28800,\"data_transfer_bytes\":5}}";
        answers = c -> {
            if (c.path().equals("/api/v2/projects/prod-id/branches")) {
                return new Answer(200, "{\"branches\":[{\"logical_size\":450000000},{\"logical_size\":6000000},{\"name\":\"new\"}]}");
            }
            if (c.path().equals("/api/v2/projects/stage-id/branches")) {
                return new Answer(500, "{}");
            }
            return c.path().contains("/api/v2/projects/") ? new Answer(200, project) : everythingWorks(c);
        };

        var databases = service(configured()).status(Range.DAY).databases();

        assertThat(databases.get("production").data().storageBytes().used()).isEqualTo(456_000_000);
        assertThat(databases.get("staging").data().storageBytes().used()).isZero();
        assertThat(databases.get("staging").data().computeHours().used()).isEqualTo(8);
    }

    @Test
    void oneBrokenSourceNeverHidesTheOthers() throws Exception {
        answers = c -> {
            if (c.path().contains("timeSeries")) {
                return new Answer(403, "{}");
            }
            if (c.path().contains("bigquery")) {
                return new Answer(404, "{\"error\":{\"message\":\"demo:billing_export.gcp_billing_export_v1_* does not match any table.\"}}");
            }
            if (c.path().contains("prod-id")) {
                return new Answer(500, "{}");
            }
            if (c.path().contains("getMonitors")) {
                return new Answer(200, "{\"stat\":\"fail\",\"error\":{\"type\":\"invalid_parameter\"}}");
            }
            return everythingWorks(c);
        };

        SystemStatus status = service(configured()).status(Range.DAY);

        assertThat(status.traffic().state()).isEqualTo(State.NO_ACCESS);
        assertThat(status.costs().state()).isEqualTo(State.WAITING);
        assertThat(status.databases().get("production").state()).isEqualTo(State.ERROR);
        assertThat(status.databases().get("staging").state()).isEqualTo(State.OK);
        assertThat(status.uptime().state()).isEqualTo(State.ERROR);
        assertThat(status.ai().state()).isEqualTo(State.OK);
    }

    @Test
    void aRefreshIsServedFromMemoryAndSourcesWithoutSettingsAreNeverCalled() throws Exception {
        SystemStatusService service = service(configured());
        service.status(Range.DAY);
        int first = calls.size();
        service.status(Range.DAY);
        assertThat(calls).hasSize(first);

        calls.clear();
        SystemStatus off = service(new SystemProperties("", "couple-movie-api-", "", "EU", Map.of("production", ""),
                Map.of("production", ""), "", Map.of(), Duration.ofSeconds(5), url(), url(), url(), url())).status(Range.DAY);
        assertThat(calls).isEmpty();
        assertThat(off.traffic().state()).isEqualTo(State.OFF);
        assertThat(off.costs().state()).isEqualTo(State.OFF);
        assertThat(off.uptime().state()).isEqualTo(State.OFF);
        assertThat(off.databases()).isEmpty();
    }

    @Test
    void sortsGooglesServicesIntoParts() {
        assertThat(CostClient.part("Cloud Run")).isEqualTo(CostClient.Part.BACKEND);
        assertThat(CostClient.part("Vertex AI")).isEqualTo(CostClient.Part.AI);
        assertThat(CostClient.part("Gemini Enterprise Agent Platform")).isEqualTo(CostClient.Part.AI);
        assertThat(CostClient.part("Cloud Storage")).isEqualTo(CostClient.Part.BACKUPS);
        assertThat(CostClient.part("Artifact Registry")).isEqualTo(CostClient.Part.OTHER);
    }

    private Answer everythingWorks(Call c) {
        if (c.path().contains("timeSeries")) {
            return new Answer(200, timeSeries(c.query()));
        }
        if (c.path().contains("bigquery")) {
            String today = LocalDate.now(ZoneOffset.UTC).toString();
            return new Answer(200, "{\"jobComplete\":true,\"rows\":["
                    + row(today, "Cloud Run", "\"production\"", "3.0", "-1.0") + ","
                    + row(today, "Cloud Run", "null", "0.5", "0.0") + ","
                    + row(today, "Vertex AI", "null", "0.25", "0.0") + "]}");
        }
        if (c.path().contains("/api/v2/projects/")) {
            return new Answer(200, "{\"project\":{\"synthetic_storage_size\":455000000,\"compute_time_seconds\":28800,"
                    + "\"data_transfer_bytes\":1200000000,\"consumption_period_end\":\"2027-01-01T00:00:00Z\"}}");
        }
        return new Answer(200, "{\"stat\":\"ok\",\"monitors\":["
                + "{\"friendly_name\":\"Site\",\"url\":\"https://example.test\",\"status\":2,\"custom_uptime_ratio\":\"99.500-99.900\","
                + "\"logs\":[{\"type\":2,\"datetime\":1797000000,\"duration\":5}]},"
                + "{\"friendly_name\":\"API\",\"url\":\"https://api.example.test\",\"status\":0,\"custom_uptime_ratio\":\"0.000-50.000\"}]}");
    }

    private static String timeSeries(String query) {
        String end = query.replaceAll(".*interval\\.endTime=([^&]+).*", "$1");
        if (query.contains("request_count")) {
            String earlier = Instant.parse(end).minus(Duration.ofHours(3)).toString();
            return "{\"timeSeries\":[" + series("2xx", point(end, "int64Value\":\"30\"") + "," + point(earlier, "int64Value\":\"10\"")) + ","
                    + series("4xx", point(end, "int64Value\":\"10\"")) + "," + series("5xx", point(earlier, "int64Value\":\"2\"")) + "]}";
        }
        String value = query.contains("PERCENTILE_50") ? "doubleValue\":120.2"
                : query.contains("PERCENTILE_95") ? "doubleValue\":949.8"
                : query.contains("instance_count") ? "int64Value\":\"1\"" : "doubleValue\":7200";
        return "{\"timeSeries\":[" + series(null, point(end, value)) + "]}";
    }

    private static String series(String codeClass, String points) {
        return "{\"metric\":{\"labels\":{" + (codeClass == null ? "" : "\"response_code_class\":\"" + codeClass + "\"")
                + "}},\"resource\":{\"labels\":{\"service_name\":\"couple-movie-api-production\"}},\"points\":[" + points + "]}";
    }

    private static String point(String end, String value) {
        return "{\"interval\":{\"endTime\":\"" + end + "\"},\"value\":{\"" + value + "}}";
    }

    private static String row(String day, String service, String env, String cost, String credits) {
        return "{\"f\":[{\"v\":\"" + day + "\"},{\"v\":\"" + service + "\"},{\"v\":" + env + "},{\"v\":\"" + cost
                + "\"},{\"v\":\"" + credits + "\"},{\"v\":\"PLN\"},{\"v\":\"1798000000\"}]}";
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private SystemProperties configured() {
        return new SystemProperties("demo-project", "couple-movie-api-", "billing_export", "EU",
                Map.of("production", "prod-id", "staging", "stage-id"),
                Map.of("production", "prod-key", "staging", "stage-key"), "uptime-key", Map.of(), Duration.ofSeconds(5),
                url(), url(), url(), url());
    }

    private SystemStatusService service(SystemProperties props) throws Exception {
        GoogleToken token = mock(GoogleToken.class);
        when(token.get()).thenReturn("google-token");
        AiUsageRepository ai = mock(AiUsageRepository.class);
        when(ai.read()).thenReturn(new AiUsageRepository.AiUse(0, 1, List.of(), List.of(), List.of()));
        RestClient.Builder builder = RestClient.builder();
        return new SystemStatusService(new TrafficClient(builder, props, token), new CostClient(builder, props, token),
                ai, new NeonClient(builder, props), new UptimeClient(builder, props));
    }
}
