package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.system.SystemStatusService;
import vladyslav.stasyshyn.couple_movie.system.TrafficClient;

/** Traffic, costs, database use and uptime for the owner. ADMIN only (also enforced in {@code SecurityConfiguration}). */
@RestController
@RequestMapping("/api/admin/system")
@PreAuthorize("hasAuthority('ADMIN')")
@RequiredArgsConstructor
public class SystemAdminController {

    private final SystemStatusService service;

    @GetMapping
    public ResponseEntity<SystemStatusService.SystemStatus> status(
            @RequestParam(name = "range", defaultValue = "DAY") TrafficClient.Range range) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.status(range));
    }
}
