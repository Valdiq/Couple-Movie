package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.interest.PlanStatistics;

/** The owner's statistics page. ADMIN only (also enforced in {@code SecurityConfiguration} for /api/admin/**). */
@RestController
@RequestMapping("/api/admin/statistics")
@PreAuthorize("hasAuthority('ADMIN')")
@RequiredArgsConstructor
public class StatisticsAdminController {

    private final PlanStatistics statistics;

    /** @param withoutMe leaves the caller's own actions out of every number and list */
    @GetMapping
    public PlanStatistics.Report report(@AuthenticationPrincipal User user,
                                        @RequestParam(name = "withoutMe", defaultValue = "false") boolean withoutMe) {
        return statistics.report(withoutMe ? user.getId() : null);
    }
}
