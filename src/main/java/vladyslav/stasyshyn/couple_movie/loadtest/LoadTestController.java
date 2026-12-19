package vladyslav.stasyshyn.couple_movie.loadtest;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * IMP-17: seeding and cleanup for the staging load test (workflow {@code staging-load-test.yml}). ADMIN only (also
 * enforced for {@code /api/admin/**} in {@code SecurityConfiguration}); absent (404) unless
 * {@code app.loadtest.seed-enabled=true}, which only the staging service sets.
 */
@RestController
@RequestMapping("/api/admin/loadtest")
@ConditionalOnProperty(name = "app.loadtest.seed-enabled", havingValue = "true")
@PreAuthorize("hasAuthority('ADMIN')")
@RequiredArgsConstructor
public class LoadTestController {

    private final LoadTestSeedService service;

    @PostMapping("/seed")
    public LoadTestSeedService.SeedResult seed(@RequestBody LoadTestSeedService.SeedRequest request) {
        return service.seed(request);
    }

    /** Tokens of every load-test user. Never logged; the workflow keeps them in a runner temp file only. */
    @PostMapping("/tokens")
    public ResponseEntity<LoadTestSeedService.TokensResponse> tokens() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.tokens());
    }

    @DeleteMapping("/users")
    public LoadTestSeedService.CleanupResult cleanup() {
        return service.cleanup();
    }
}
