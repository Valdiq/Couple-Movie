package vladyslav.stasyshyn.couple_movie.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedReport;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedService;

/**
 * F-08: a person's own Wrapped, Couple Wrapped and Group Wrapped. {@code ?year=2025} (default: the newest year open now); {@code from} and
 * {@code to} (ISO dates) preview any range, for admins or with {@code app.wrapped.preview-any-period}. Only the person,
 * the couple or the group's members can open one (404 for anyone else).
 */
@RestController
@RequestMapping("/api/v1/wrapped")
@RequiredArgsConstructor
public class WrappedController {

    private final WrappedService wrapped;

    @GetMapping("/me")
    public ResponseEntity<WrappedReport> me(@AuthenticationPrincipal User user,
                                            @RequestParam(value = "year", required = false) String year,
                                            @RequestParam(value = "from", required = false) String from,
                                            @RequestParam(value = "to", required = false) String to) {
        return ok(wrapped.personal(signedIn(user), year, from, to));
    }

    @GetMapping("/couple")
    public ResponseEntity<WrappedReport> couple(@AuthenticationPrincipal User user,
                                                @RequestParam(value = "year", required = false) String year,
                                                @RequestParam(value = "from", required = false) String from,
                                                @RequestParam(value = "to", required = false) String to) {
        return ok(wrapped.couple(signedIn(user), year, from, to));
    }

    @GetMapping("/groups/{groupId}")
    public ResponseEntity<WrappedReport> group(@AuthenticationPrincipal User user, @PathVariable("groupId") long groupId,
                                               @RequestParam(value = "year", required = false) String year,
                                               @RequestParam(value = "from", required = false) String from,
                                               @RequestParam(value = "to", required = false) String to) {
        return ok(wrapped.group(signedIn(user), groupId, year, from, to));
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static User signedIn(User user) {
        if (user == null) {
            throw new UnauthorizedException("Not authenticated");
        }
        return user;
    }
}
