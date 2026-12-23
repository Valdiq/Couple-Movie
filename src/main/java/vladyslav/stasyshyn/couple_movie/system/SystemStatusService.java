package vladyslav.stasyshyn.couple_movie.system;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Collects the System page. Sources are asked at the same time, and only when an admin opens the page: anything on a
 * timer would keep the server and the database awake and use up the free hours. Answers are kept briefly, so a
 * page left open (it refreshes every minute) stays far below every source's request limits.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemStatusService {

    private static final Duration RETRY_AFTER = Duration.ofSeconds(30);

    public record SystemStatus(TrafficClient.Range range, Section<List<TrafficClient.ServiceTraffic>> traffic,
                               Section<CostClient.Costs> costs, Section<AiUsageRepository.AiUse> ai,
                               Map<String, Section<NeonClient.DatabaseUse>> databases,
                               Section<List<UptimeClient.Monitor>> uptime) {
    }

    private final TrafficClient traffic;
    private final CostClient costs;
    private final AiUsageRepository ai;
    private final NeonClient neon;
    private final UptimeClient uptime;

    private final Map<String, Section<?>> kept = new ConcurrentHashMap<>();

    public SystemStatus status(TrafficClient.Range range) {
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var trafficJob = threads.submit(() -> section("traffic-" + range, Duration.ofSeconds(50), traffic.enabled(),
                    () -> Section.ok(traffic.fetch(range))));
            var costJob = threads.submit(() -> section("costs", Duration.ofHours(1), costs.enabled(),
                    () -> costs.fetch().map(Section::ok).orElseGet(() -> Section.empty(Section.State.WAITING))));
            var aiJob = threads.submit(() -> section("ai", Duration.ofSeconds(5), true, () -> Section.ok(ai.read())));
            var uptimeJob = threads.submit(() -> section("uptime", Duration.ofSeconds(50), uptime.enabled(),
                    () -> Section.ok(uptime.fetch())));
            Map<String, Future<Section<NeonClient.DatabaseUse>>> neonJobs = new LinkedHashMap<>();
            for (String environment : neon.environments()) {
                neonJobs.put(environment, threads.submit(() -> section("neon-" + environment, Duration.ofMinutes(5), true,
                        () -> Section.ok(neon.fetch(environment)))));
            }
            // Waits for every job; section() turns any failure into a state, so all of them have a result.
            threads.close();
            Map<String, Section<NeonClient.DatabaseUse>> databases = new LinkedHashMap<>();
            neonJobs.forEach((environment, job) -> databases.put(environment, job.resultNow()));
            return new SystemStatus(range, trafficJob.resultNow(), costJob.resultNow(), aiJob.resultNow(), databases,
                    uptimeJob.resultNow());
        }
    }

    @SuppressWarnings("unchecked")
    private <T> Section<T> section(String key, Duration ttl, boolean enabled, Callable<Section<T>> source) {
        if (!enabled) {
            return Section.empty(Section.State.OFF);
        }
        Section<?> last = kept.get(key);
        if (last != null) {
            Duration keep = last.state() == Section.State.OK ? ttl : RETRY_AFTER;
            if (last.at().plus(keep).isAfter(Instant.now())) {
                return (Section<T>) last;
            }
        }
        Section<T> fresh;
        try {
            fresh = source.call();
        } catch (RestClientResponseException e) {
            int code = e.getStatusCode().value();
            log.warn("System page: {} answered {}", key, code);
            fresh = Section.empty(code == 401 || code == 403 ? Section.State.NO_ACCESS : Section.State.ERROR);
        } catch (Exception e) {
            log.warn("System page: {} failed: {}", key, e.getMessage());
            fresh = Section.empty(Section.State.ERROR);
        }
        kept.put(key, fresh);
        return fresh;
    }
}
