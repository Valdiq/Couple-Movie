package vladyslav.stasyshyn.couple_movie.liveswipe;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.exception.UnauthorizedException;
import vladyslav.stasyshyn.couple_movie.liveswipe.GuestInviteRepository.GuestRow;
import vladyslav.stasyshyn.couple_movie.liveswipe.GuestInviteRepository.InviteRow;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeRepository.SessionRow;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.CoupleService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * F-01: guest invite links. A signed-in user creates a link to one of their open live swipe sessions or to a new
 * starter deck; whoever opens it may join as a guest with only a display name and gets a short-lived guest token that
 * works only on {@code /api/v1/guest/**} for that one session. Signing up (or in) with the guest token moves the
 * guest's swipes to the account and links the two as partners when both are single.
 *
 * <p>Tokens are 256-bit random values; only their SHA-256 is stored. Every unusable link (unknown, expired, revoked,
 * session over) gets the same 404, so nothing can be learned by guessing.
 */
@Service
public class GuestInviteService {

    static final String INVITE_NOT_FOUND = "INVITE_NOT_FOUND";
    private static final String NOT_FOUND_TEXT = "This invite link is not valid any more.";
    public static final int MAX_NAME = 40;
    private static final int MAX_TOKEN = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final GuestInviteRepository invites;
    private final LiveSwipeRepository sessions;
    private final LiveSwipeService live;
    private final LiveSwipeProperties props;
    private final UserRepository users;
    private final CoupleService couples;
    private final PushNotifier push;

    public GuestInviteService(GuestInviteRepository invites, LiveSwipeRepository sessions, LiveSwipeService live,
                              LiveSwipeProperties props, UserRepository users, CoupleService couples,
                              PushNotifier push) {
        this.invites = invites;
        this.sessions = sessions;
        this.live = live;
        this.props = props;
        this.users = users;
        this.couples = couples;
        this.push = push;
    }

    /** @param sessionId an open session the caller joined; absent = a new starter deck */
    public record CreateRequest(String sessionId) {
    }

    /** The token is shown once, here; only its hash is kept. */
    public record Created(long id, String token, UUID sessionId, LocalDateTime expiresAt) {
    }

    public record InviteSummary(long id, UUID sessionId, String kind, LocalDateTime createdAt, LocalDateTime expiresAt,
                                int guests) {
    }

    public record TokenRequest(String token) {
    }

    public record Preview(String inviterName, String kind, LocalDateTime expiresAt) {
    }

    public record GuestJoinRequest(String token, String displayName) {
    }

    public record GuestJoined(String guestToken, LocalDateTime expiresAt, UUID sessionId, LiveSwipeService.View view) {
    }

    public record Accepted(UUID sessionId, boolean partnerLinked, boolean swipesMoved) {
    }

    /** Who a valid guest token belongs to. */
    public record Guest(long guestId, UUID sessionId) {
    }

    // ------------------------------------------------------------------ inviter

    @Transactional
    public Created create(User user, CreateRequest request) {
        LocalDateTime now = now();
        if (invites.countActive(user.getId(), now) >= props.maxActiveInvites()) {
            throw new ConflictException("INVITE_LIMIT", "You have too many open invite links. Revoke one first.");
        }
        LocalDateTime expires = now.plus(props.inviteTtl());
        UUID sessionId;
        if (request != null && request.sessionId() != null && !request.sessionId().isBlank()) {
            SessionRow s = live.openSessionOf(user, uuid(request.sessionId()));
            sessionId = s.id();
            if (s.expiresAt().isBefore(expires)) {
                expires = s.expiresAt();
            }
        } else {
            sessionId = live.startInviteSession(user, expires);
        }
        String token = newToken();
        long id = invites.insertInvite(hash(token), user.getId(), sessionId, now, expires);
        return new Created(id, token, sessionId, expires);
    }

    @Transactional(readOnly = true)
    public List<InviteSummary> active(User user) {
        return invites.active(user.getId(), now()).stream().map(r -> new InviteSummary(r.id(), r.sessionId(),
                r.kind(), r.createdAt(), r.expiresAt(), r.guests())).toList();
    }

    /** Revokes the link and removes the guests who joined through it. Idempotent; others' invites are 404. */
    @Transactional
    public void revoke(User user, long inviteId) {
        UUID session = invites.revoke(inviteId, user.getId(), now())
                .orElseThrow(() -> new ResourceNotFoundException("Invite not found"));
        sessions.touch(session);
    }

    // ------------------------------------------------------------------ invitee

    @Transactional(readOnly = true)
    public Preview preview(TokenRequest request) {
        InviteRow invite = validInvite(request == null ? null : request.token());
        SessionRow s = sessions.find(invite.sessionId()).filter(LiveSwipeService::isOpen).orElseThrow(GuestInviteService::notFound);
        String name = users.findById(invite.createdBy()).map(LiveSwipeService::displayName).orElse("");
        return new Preview(name, s.kind(), invite.expiresAt());
    }

    @Transactional
    public GuestJoined joinAsGuest(GuestJoinRequest request) {
        String name = displayName(request == null ? null : request.displayName());
        InviteRow invite = validInvite(request.token());
        // Lock the session: the guest count and the join are then one step, never over the cap.
        SessionRow s = live.lockSession(invite.sessionId()).filter(LiveSwipeService::isOpen)
                .orElseThrow(GuestInviteService::notFound);
        LocalDateTime now = now();
        invites.deleteExpiredGuests(s.id(), now);
        if (invites.countGuests(s.id()) >= props.maxGuestsPerSession()) {
            throw new ConflictException("INVITE_FULL", "This session has no room for more guests.");
        }
        String token = newToken();
        LocalDateTime expires = now.plus(props.guestTtl());
        long guestId = invites.insertGuest(invite.id(), s.id(), name, hash(token), now, expires);
        sessions.addGuestParticipant(s.id(), guestId, now);
        sessions.touch(s.id());
        live.notifyJoined(s, name);
        return new GuestJoined(token, expires, s.id(), live.guestView(guestId, s.id()));
    }

    /** Resolves a guest token, or 401 when it is missing, unknown or expired. */
    @Transactional(readOnly = true)
    public Guest authenticate(String guestToken) {
        if (guestToken == null || guestToken.isBlank() || guestToken.length() > MAX_TOKEN) {
            throw unauthorized();
        }
        GuestRow g = invites.validGuestByHash(hash(guestToken), now()).orElseThrow(GuestInviteService::unauthorized);
        return new Guest(g.id(), g.sessionId());
    }

    /**
     * A signed-in user accepts an invite. With the guest token of that invite (they swiped as a guest, then signed
     * up), the guest's participant row and swipes become the user's; without it the user joins the session. The two
     * become partners when both are single; otherwise the link is for this session only.
     */
    @Transactional
    public Accepted accept(User user, TokenRequest request, String guestToken) {
        String token = request == null ? null : request.token();
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN) {
            throw notFound();
        }
        InviteRow invite = invites.inviteByHash(hash(token)).orElseThrow(GuestInviteService::notFound);
        LocalDateTime now = now();
        Optional<GuestRow> guest = Optional.empty();
        if (guestToken != null && !guestToken.isBlank() && guestToken.length() <= MAX_TOKEN) {
            guest = invites.validGuestByHash(hash(guestToken), now).filter(g -> g.inviteId() == invite.id());
        }
        if (guest.isEmpty() && !invite.valid(now)) {
            throw notFound();
        }
        if (invite.createdBy() == user.getId()) {
            throw new BadRequestException("INVITE_OWN", "This is your own invite link.");
        }
        SessionRow s = live.lockSession(invite.sessionId()).orElseThrow(GuestInviteService::notFound);
        if (guest.isPresent()) {
            long participant = sessions.guestParticipantId(guest.get().id()).orElseThrow(GuestInviteService::notFound);
            sessions.moveGuestToUser(participant, s.id(), user.getId());
            invites.deleteGuest(guest.get().id());
        } else {
            if (!LiveSwipeService.isOpen(s)) {
                throw notFound();
            }
            sessions.addParticipant(s.id(), user.getId(), now);
        }
        sessions.touch(s.id());
        boolean linked = couples.linkIfBothSingle(invite.createdBy(), user.getId());
        // F-05: the inviter learns the invite was accepted; when it made them partners, that notification says so.
        if (!linked) {
            String name = users.findById(user.getId()).map(LiveSwipeService::displayName).orElse("");
            push.notify(invite.createdBy(), PushCategory.INVITE_ACCEPTED, Map.of("name", name),
                    LiveSwipeService.sessionPath(s.id()), null);
        }
        return new Accepted(s.id(), linked, guest.isPresent());
    }

    /** Expired guests go (with their swipes) every 15 minutes; ended invites a day after they ended. */
    @Scheduled(cron = "0 */15 * * * *")
    @Transactional
    public void cleanUp() {
        LocalDateTime now = now();
        for (UUID changed : invites.deleteExpiredGuests(null, now)) {
            sessions.touch(changed);
        }
        invites.deleteInvitesEndedBefore(now.minusDays(1));
    }

    // ------------------------------------------------------------------ internals

    private InviteRow validInvite(String token) {
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN) {
            throw notFound();
        }
        return invites.inviteByHash(hash(token)).filter(i -> i.valid(now())).orElseThrow(GuestInviteService::notFound);
    }

    static String displayName(String raw) {
        String name = raw == null ? "" : raw.strip().replaceAll("\\s+", " ");
        if (name.isEmpty() || name.codePointCount(0, name.length()) > MAX_NAME
                || name.codePoints().anyMatch(c -> Character.isISOControl(c) || c == '<' || c == '>')) {
            throw new BadRequestException("INVITE_NAME_INVALID", "Enter a name of up to 40 characters.");
        }
        return name;
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UUID uuid(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new ResourceNotFoundException("Live swipe session not found");
        }
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException(INVITE_NOT_FOUND, NOT_FOUND_TEXT);
    }

    private static UnauthorizedException unauthorized() {
        return new UnauthorizedException("GUEST_UNAUTHORIZED", "This guest pass has expired. Open the invite link again.");
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
