package vladyslav.stasyshyn.couple_movie.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.liveswipe.GuestInviteService;

import java.util.List;

/**
 * F-01: invite links. Creating, listing and revoking need an account; previewing a link and joining as a guest do
 * not (security config). Tokens travel in the request body, never in the URL, so they stay out of access logs.
 */
@RestController
@RequestMapping("/api/v1/invites")
public class InviteController {

    static final String GUEST_HEADER = "X-Guest-Token";

    private final GuestInviteService service;

    public InviteController(GuestInviteService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<GuestInviteService.Created> create(@AuthenticationPrincipal User user,
                                                             @RequestBody(required = false) GuestInviteService.CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(user, request));
    }

    @GetMapping
    public List<GuestInviteService.InviteSummary> active(@AuthenticationPrincipal User user) {
        return service.active(user);
    }

    @DeleteMapping("/{inviteId}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal User user, @PathVariable long inviteId) {
        service.revoke(user, inviteId);
        return ResponseEntity.noContent().build();
    }

    /** Public: who invited you; 404 for any link that cannot be used. */
    @PostMapping("/preview")
    public GuestInviteService.Preview preview(@RequestBody(required = false) GuestInviteService.TokenRequest request) {
        return service.preview(request);
    }

    /** Public: join as a guest with a display name; returns the guest token for {@code /api/v1/guest/**}. */
    @PostMapping("/guest")
    public ResponseEntity<GuestInviteService.GuestJoined> guest(
            @RequestBody(required = false) GuestInviteService.GuestJoinRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.joinAsGuest(request));
    }

    /** Signed in: accept the invite; with the guest token the guest's swipes move to this account. */
    @PostMapping("/accept")
    public GuestInviteService.Accepted accept(@AuthenticationPrincipal User user,
                                              @RequestBody(required = false) GuestInviteService.TokenRequest request,
                                              @RequestHeader(value = GUEST_HEADER, required = false) String guestToken) {
        return service.accept(user, request, guestToken);
    }
}
