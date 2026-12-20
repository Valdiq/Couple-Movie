package vladyslav.stasyshyn.couple_movie.liveswipe;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.exception.ApiException;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeRepository.Film;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeRepository.SessionRow;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.series.ContentType;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;
import vladyslav.stasyshyn.couple_movie.skips.SkipSource;
import vladyslav.stasyshyn.couple_movie.service.CoupleMovieService;
import vladyslav.stasyshyn.couple_movie.service.EmotionGenreService;
import vladyslav.stasyshyn.couple_movie.service.WatchGroupService;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * F-02: live swipe sessions. One person starts a session for their couple or one of their groups, the others join on
 * their own phones, everyone swipes the same stored deck, and a film that everyone who joined swiped right on is a
 * match. All state is in Postgres; each change notifies every instance through {@link LiveSwipeRepository#touch}.
 *
 * <p>Access: only people who joined a session can read it, swipe in it, stream it or add its matches; others get 404,
 * so a session id reveals nothing. Joining needs the couple link or group membership the session was started for.
 */
@Service
public class LiveSwipeService {

    static final String COUPLE = "COUPLE";
    static final String GROUP = "GROUP";
    /** F-01: a one-person starter deck an invite link opens to a guest. */
    static final String INVITE = "INVITE";
    private static final String NOT_FOUND = "Live swipe session not found";

    private final LiveSwipeRepository repo;
    private final DeckBuilder deckBuilder;
    private final LiveSwipeProperties props;
    private final EntitlementService entitlements;
    private final UserRepository users;
    private final WatchGroupRepository groups;
    private final WatchGroupMemberRepository members;
    private final CoupleMovieService coupleMovies;
    private final WatchGroupService groupService;
    private final EmotionGenreService moods;
    private final ObjectMapper json;
    private final PushNotifier push;
    private final SkipService skips;

    public LiveSwipeService(LiveSwipeRepository repo, DeckBuilder deckBuilder, LiveSwipeProperties props,
                            EntitlementService entitlements, UserRepository users, WatchGroupRepository groups,
                            WatchGroupMemberRepository members, CoupleMovieService coupleMovies,
                            WatchGroupService groupService, EmotionGenreService moods, ObjectMapper json,
                            PushNotifier push, SkipService skips) {
        this.repo = repo;
        this.deckBuilder = deckBuilder;
        this.props = props;
        this.entitlements = entitlements;
        this.users = users;
        this.groups = groups;
        this.members = members;
        this.coupleMovies = coupleMovies;
        this.groupService = groupService;
        this.moods = moods;
        this.json = json;
        this.push = push;
        this.skips = skips;
    }

    // ------------------------------------------------------------------ API types

    /**
     * Optional deck filters (Duo for a couple, the Group plan for a group). Every field may be absent.
     *
     * @param content F-10: {@code movie} (default), {@code series} or {@code all}. Free on every plan: choosing
     *                series is not a paid filter, the deck size and weekly sessions of the plan still apply.
     */
    public record Filters(List<String> genres, Integer yearFrom, Integer yearTo, Integer maxRuntime, String mood,
                          String content) {
        @JsonIgnore
        boolean isEmpty() {
            return (genres == null || genres.isEmpty()) && yearFrom == null && yearTo == null && maxRuntime == null
                    && (mood == null || mood.isBlank());
        }
    }

    /**
     * @param kind       COUPLE (default) or GROUP
     * @param groupKey   required for GROUP
     * @param seedImdbId F-14: a film to put on the first card ("start a live swipe with this"), or null
     */
    public record StartRequest(String kind, String groupKey, Filters filters, String seedImdbId) {
    }

    public record SwipeRequest(String imdbId, Boolean liked) {
    }

    /** @param guest true for an F-01 guest (no account; only the display name they typed) */
    public record Participant(long id, String name, String avatarUrl, int swiped, boolean guest) {
    }

    public record Match(Film film, LocalDateTime matchedAt) {
    }

    /** What every participant sees the same way; this is what the event stream pushes. */
    public record Shared(String status, long version, LocalDateTime expiresAt, int cardCount,
                         List<Participant> participants, List<Match> matches) {
    }

    /** One participant's full view: the shared part plus the deck and their own answers. */
    public record View(UUID id, String kind, String groupKey, String groupName, boolean startedByMe, Filters filters,
                       long myParticipantId, List<Film> cards, Map<String, Boolean> mySwipes, Shared shared) {
    }

    /** A session the user can open or join. */
    public record Summary(UUID id, String kind, String groupName, String startedBy, boolean startedByMe,
                          boolean joined, LocalDateTime expiresAt) {
    }

    public record SwipeResult(boolean match, Match matched) {
    }

    // ------------------------------------------------------------------ actions

    @Transactional
    public View start(User user, StartRequest request) {
        User me = users.findById(user.getId()).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        String kind = request == null || request.kind() == null ? COUPLE : request.kind().toUpperCase(Locale.ROOT);
        Filters filters = request == null || request.filters() == null
                || (request.filters().isEmpty() && (request.filters().content() == null
                || request.filters().content().isBlank())) ? null : request.filters();
        LocalDateTime now = now();

        Long partnerId = null;
        WatchGroup group = null;
        List<Long> people;
        String coupleKey = null;
        if (COUPLE.equals(kind)) {
            User partner = mutualPartner(me).orElseThrow(() -> new ConflictException("NO_PARTNER", "You don't have a partner."));
            partnerId = partner.getId();
            people = List.of(me.getId(), partnerId);
            coupleKey = CoupleMovie.buildCoupleKey(me.getId(), partnerId);
        } else if (GROUP.equals(kind)) {
            if (request.groupKey() == null || request.groupKey().isBlank()) {
                throw new BadRequestException("groupKey is required for a group session");
            }
            InputBounds.maxLength(request.groupKey(), "groupKey", 64);
            group = groups.findByGroupKey(request.groupKey())
                    .filter(g -> members.findByGroupIdAndUserId(g.getId(), me.getId()).isPresent())
                    .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
            people = members.findByGroupId(group.getId()).stream().map(WatchGroupMember::getUserId).toList();
        } else {
            throw new BadRequestException("kind must be COUPLE or GROUP");
        }

        EntitlementService.LiveSwipePlan plan = entitlements.liveSwipePlan(me, group, props.deckSize());
        if (filters != null && !filters.isEmpty() && !plan.filters()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "LIVE_SWIPE_FILTERS_LOCKED", COUPLE.equals(kind)
                    ? "Filters are part of Duo." : "Filters are part of the Group plan.");
        }
        DeckBuilder.Request deckRequest = deckRequest(people, coupleKey, group, filters);

        UUID id = UUID.randomUUID();
        List<String> deck = deckBuilder.build(id, deckRequest, plan.cards(), me.getId());
        if (request != null && request.seedImdbId() != null) {
            if (!request.seedImdbId().matches("tt\\d{1,10}")) {
                throw new BadRequestException("seedImdbId must be an IMDb id");
            }
            deck = deckBuilder.seedFirst(deck, request.seedImdbId(), plan.cards());
        }
        if (deck.isEmpty()) {
            throw new ConflictException("LIVE_SWIPE_NO_FILMS", "No films fit these filters. Try wider filters.");
        }
        entitlements.consumeLiveSwipeSession(me, plan);

        // One open session per couple or group: a new one replaces the old one.
        for (UUID ended : repo.endOpenForTarget(partnerId == null ? null : me.getId(), partnerId,
                group == null ? null : group.getId(), now)) {
            repo.touch(ended);
        }
        repo.insertSession(new SessionRow(id, kind, me.getId(), partnerId, group == null ? null : group.getId(),
                "ACTIVE", filters == null ? null : write(filters), deck.size(), 0, now, now.plus(props.sessionTtl())));
        repo.insertCards(id, deck);
        repo.addParticipant(id, me.getId(), now);
        repo.touch(id);
        return view(me, repo.find(id).orElseThrow(), group);
    }

    /** Joins (or re-opens) a session the user may take part in; idempotent. */
    @Transactional
    public View join(User user, UUID sessionId) {
        SessionRow s = repo.lock(sessionId).filter(row -> eligible(user, row))
                .orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        if (repo.participantId(sessionId, user.getId()).isEmpty()) {
            requireOpen(s);
            repo.addParticipant(sessionId, user.getId(), now());
            repo.touch(sessionId);
            notifyJoined(s, users.findById(user.getId()).map(LiveSwipeService::displayName).orElse(""));
        }
        return view(user, repo.find(sessionId).orElseThrow(), null);
    }

    @Transactional(readOnly = true)
    public View get(User user, UUID sessionId) {
        SessionRow s = participantSession(user, sessionId);
        return view(user, s, null);
    }

    @Transactional
    public SwipeResult swipe(User user, UUID sessionId, SwipeRequest request) {
        validate(request);
        // Lock first: two last right-swipes on one film are then counted one after the other, never both missed.
        SessionRow s = repo.lock(sessionId).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        long participant = repo.participantId(sessionId, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        return swipeLocked(s, participant, user.getId(), request);
    }

    /** F-01: a guest swipes in the one session their token belongs to. */
    @Transactional
    public SwipeResult guestSwipe(long guestId, UUID sessionId, SwipeRequest request) {
        validate(request);
        SessionRow s = repo.lock(sessionId).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        long participant = repo.guestParticipantId(guestId).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        return swipeLocked(s, participant, null, request);
    }

    private static void validate(SwipeRequest request) {
        if (request == null || request.imdbId() == null || request.imdbId().isBlank() || request.liked() == null) {
            throw new BadRequestException("imdbId and liked are required");
        }
        InputBounds.maxLength(request.imdbId(), "imdbId", InputBounds.MAX_IMDB_ID);
    }

    /** @param userId the signed-in swiper, whose left swipe is a skip (F-09); null for a guest */
    private SwipeResult swipeLocked(SessionRow s, long participant, Long userId, SwipeRequest request) {
        UUID sessionId = s.id();
        requireOpen(s);
        if (!repo.isCard(sessionId, request.imdbId())) {
            throw new BadRequestException("LIVE_SWIPE_NOT_A_CARD", "This film is not in the session's deck.");
        }
        LocalDateTime now = now();
        if (!repo.insertSwipe(participant, sessionId, request.imdbId(), request.liked(), now)) {
            return new SwipeResult(repo.isMatch(sessionId, request.imdbId()), null);
        }
        if (!request.liked() && userId != null) {
            skips.record(userId, request.imdbId(), SkipSource.LIVE_SWIPE);
        }
        Match matched = null;
        if (request.liked() && repo.likedByEveryone(sessionId, request.imdbId())
                && repo.insertMatch(sessionId, request.imdbId(), now)) {
            matched = repo.matches(sessionId).stream().filter(m -> m.film().imdbId().equals(request.imdbId()))
                    .map(m -> new Match(m.film(), m.matchedAt())).findFirst().orElse(null);
            notifyMatch(s, participant, matched);
        }
        repo.touch(sessionId);
        return new SwipeResult(matched != null, matched);
    }

    /** Only the person who started a session ends it for everyone. */
    @Transactional
    public void end(User user, UUID sessionId) {
        SessionRow s = repo.lock(sessionId).filter(row -> row.createdBy() == user.getId())
                .orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        if ("ACTIVE".equals(s.status())) {
            repo.end(sessionId, now());
            repo.touch(sessionId);
        }
    }

    /** Puts a match on the couple's shared list (shared-list limit applies) or on the group's list. */
    @Transactional
    public Map<String, String> addMatchToList(User user, UUID sessionId, String imdbId) {
        SessionRow s = participantSession(user, sessionId);
        if (imdbId == null || imdbId.length() > InputBounds.MAX_IMDB_ID || !repo.isMatch(sessionId, imdbId)) {
            throw new ResourceNotFoundException("LIVE_SWIPE_NOT_A_MATCH", "This film is not a match of the session.");
        }
        if (!GROUP.equals(s.kind())) {
            User me = users.findById(user.getId()).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
            if (me.getPartnerId() == null) {
                throw new ConflictException("NO_PARTNER", "You don't have a partner.");
            }
            coupleMovies.addMatchedMovie(me, imdbId);
            return Map.of("list", "COUPLE", "imdbId", imdbId);
        }
        WatchGroup group = groups.findById(s.groupId()).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        groupService.addMovie(user, group.getGroupKey(), imdbId);
        return Map.of("list", "GROUP", "imdbId", imdbId);
    }

    /** Open sessions the user started or can join: the partner's, or one in any of the user's groups. */
    @Transactional(readOnly = true)
    public List<Summary> open(User user) {
        List<Long> groupIds = members.findByUserId(user.getId()).stream().map(WatchGroupMember::getGroupId).toList();
        List<Summary> out = new ArrayList<>();
        for (SessionRow s : repo.openFor(user.getId(), groupIds, now())) {
            if (!eligible(user, s)) {
                continue;
            }
            String groupName = s.groupId() == null ? null : groups.findById(s.groupId()).map(WatchGroup::getName).orElse(null);
            String startedBy = users.findById(s.createdBy()).map(LiveSwipeService::displayName).orElse("");
            out.add(new Summary(s.id(), s.kind(), groupName, startedBy, s.createdBy() == user.getId(),
                    repo.participantId(s.id(), user.getId()).isPresent(), s.expiresAt()));
        }
        return out;
    }

    // ------------------------------------------------------------------ F-01: invites and guests

    /**
     * Starts the inviter's starter deck: a session with only the inviter, built from their taste, that an invite
     * link opens to a guest. It counts against the inviter's weekly live swipe allowance like any session, the free
     * deck size applies, and it stays open as long as the invite ({@code expiresAt}).
     */
    @Transactional
    public UUID startInviteSession(User user, LocalDateTime expiresAt) {
        User me = users.findById(user.getId()).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        EntitlementService.LiveSwipePlan plan = entitlements.liveSwipePlan(me, null, props.deckSize());
        UUID id = UUID.randomUUID();
        List<String> deck = deckBuilder.build(id, deckRequest(List.of(me.getId()), null, null, null), plan.cards(),
                me.getId());
        if (deck.isEmpty()) {
            throw new ConflictException("LIVE_SWIPE_NO_FILMS", "No films fit these filters. Try wider filters.");
        }
        entitlements.consumeLiveSwipeSession(me, plan);
        LocalDateTime now = now();
        repo.insertSession(new SessionRow(id, INVITE, me.getId(), null, null, "ACTIVE", null, deck.size(), 0, now,
                expiresAt));
        repo.insertCards(id, deck);
        repo.addParticipant(id, me.getId(), now);
        repo.touch(id);
        return id;
    }

    /** The open session (locked) an inviter may invite a guest into: they must have joined it. */
    @Transactional
    public SessionRow openSessionOf(User user, UUID sessionId) {
        SessionRow s = repo.lock(sessionId).filter(row -> repo.participantId(sessionId, user.getId()).isPresent())
                .orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        requireOpen(s);
        return s;
    }

    public Optional<SessionRow> lockSession(UUID sessionId) {
        return repo.lock(sessionId);
    }

    public static boolean isOpen(SessionRow s) {
        return s.open(now());
    }

    @Transactional(readOnly = true)
    public View guestView(long guestId, UUID sessionId) {
        long me = repo.guestParticipantId(guestId).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        SessionRow s = repo.find(sessionId).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        return view(me, false, s, null);
    }

    @Transactional(readOnly = true)
    public Shared guestStream(long guestId, UUID sessionId) {
        repo.guestParticipantId(guestId).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        return shared(repo.find(sessionId).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND)));
    }

    // ------------------------------------------------------------------ for the event stream

    /** Checks that the user joined the session and returns its shared state (the first event of a stream). */
    @Transactional(readOnly = true)
    public Shared openStream(User user, UUID sessionId) {
        return shared(participantSession(user, sessionId));
    }

    @Transactional(readOnly = true)
    public Optional<Shared> shared(UUID sessionId) {
        return repo.find(sessionId).map(this::shared);
    }

    /** Keeps the tables small: sessions go 30 days after they expire (hourly). */
    @Scheduled(cron = "0 17 * * * *")
    @Transactional
    public void purgeOld() {
        repo.deleteExpiredBefore(now().minusDays(30));
    }

    // ------------------------------------------------------------------ F-05: push notifications

    /** Everyone who joined with an account, except the one whose swipe made the match (they see it on screen). */
    private void notifyMatch(SessionRow s, long swiperParticipant, Match matched) {
        if (matched == null) {
            return;
        }
        String title = matched.film() == null || matched.film().title() == null ? "" : matched.film().title();
        for (LiveSwipeRepository.ParticipantRow p : repo.participants(s.id())) {
            if (p.userId() != null && p.id() != swiperParticipant) {
                push.notify(p.userId(), PushCategory.LIVE_MATCH, Map.of("title", title), sessionPath(s.id()), null);
            }
        }
    }

    /** The person who started the session learns that someone (partner, group member or guest) joined it. */
    public void notifyJoined(SessionRow s, String name) {
        push.notify(s.createdBy(), PushCategory.SESSION_JOINED, Map.of("name", name == null ? "" : name),
                sessionPath(s.id()), null);
    }

    static String sessionPath(UUID id) {
        return "/Swipe?session=" + id;
    }

    // ------------------------------------------------------------------ internals

    private Shared shared(SessionRow s) {
        String status = s.open(now()) ? "ACTIVE" : "ENDED";
        List<Participant> people = repo.participants(s.id()).stream()
                .map(p -> new Participant(p.id(), p.name(), p.avatarUrl(), p.swiped(), p.guest())).toList();
        List<Match> matches = repo.matches(s.id()).stream().map(m -> new Match(m.film(), m.matchedAt())).toList();
        return new Shared(status, s.version(), s.expiresAt(), s.cardCount(), people, matches);
    }

    private View view(User user, SessionRow s, WatchGroup knownGroup) {
        long me = repo.participantId(s.id(), user.getId()).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
        return view(me, s.createdBy() == user.getId(), s, knownGroup);
    }

    private View view(long me, boolean startedByMe, SessionRow s, WatchGroup knownGroup) {
        WatchGroup group = knownGroup != null ? knownGroup
                : s.groupId() == null ? null : groups.findById(s.groupId()).orElse(null);
        return new View(s.id(), s.kind(), group == null ? null : group.getGroupKey(),
                group == null ? null : group.getName(), startedByMe, read(s.filters()), me,
                repo.cards(s.id()), repo.swipesOf(me), shared(s));
    }

    private SessionRow participantSession(User user, UUID sessionId) {
        if (repo.participantId(sessionId, user.getId()).isEmpty()) {
            throw new ResourceNotFoundException(NOT_FOUND);
        }
        return repo.find(sessionId).orElseThrow(() -> new ResourceNotFoundException(NOT_FOUND));
    }

    /**
     * Who may join: the couple the session was started for, or the current members of its group. Anyone already in
     * it (F-01: an invitee who joined through a link) may re-open it. INVITE sessions are joined only by link.
     */
    private boolean eligible(User user, SessionRow s) {
        long id = user.getId();
        if (repo.participantId(s.id(), id).isPresent()) {
            return true;
        }
        if (COUPLE.equals(s.kind())) {
            return id == s.createdBy() || (s.partnerId() != null && id == s.partnerId());
        }
        return GROUP.equals(s.kind()) && s.groupId() != null && members.findByGroupIdAndUserId(s.groupId(), id).isPresent();
    }

    private static void requireOpen(SessionRow s) {
        if (!s.open(now())) {
            throw new ConflictException("LIVE_SWIPE_ENDED", "This live swipe session has ended.");
        }
    }

    private Optional<User> mutualPartner(User me) {
        if (me.getPartnerId() == null) {
            return Optional.empty();
        }
        return users.findById(me.getPartnerId()).filter(p -> me.getId().equals(p.getPartnerId()));
    }

    private DeckBuilder.Request deckRequest(List<Long> people, String coupleKey, WatchGroup group, Filters f) {
        if (f == null) {
            return new DeckBuilder.Request(people, coupleKey, group == null ? null : group.getId(), List.of(),
                    List.of(), null, null, null, ContentType.MOVIE);
        }
        ContentType content = ContentType.parse(f.content(), ContentType.MOVIE);
        List<String> genres = f.genres() == null ? List.of() : f.genres().stream()
                .filter(g -> g != null && !g.isBlank()).map(g -> g.trim().toLowerCase(Locale.ROOT)).distinct().toList();
        if (genres.size() > 10 || genres.stream().anyMatch(g -> g.length() > 40)) {
            throw new BadRequestException("Pick at most 10 genres");
        }
        Integer from = f.yearFrom();
        Integer to = f.yearTo();
        if ((from != null && (from < 1870 || from > 2100)) || (to != null && (to < 1870 || to > 2100))
                || (from != null && to != null && from > to)) {
            throw new BadRequestException("The year range is not valid");
        }
        if (f.maxRuntime() != null && (f.maxRuntime() < 30 || f.maxRuntime() > 600)) {
            throw new BadRequestException("The longest runtime must be between 30 and 600 minutes");
        }
        List<String> moodGenres = List.of();
        if (f.mood() != null && !f.mood().isBlank()) {
            InputBounds.maxLength(f.mood(), "mood", 40);
            moodGenres = moods.getGenresForEmotion(f.mood().trim()).stream()
                    .map(g -> g.trim().toLowerCase(Locale.ROOT)).toList();
            if (moodGenres.isEmpty()) {
                throw new BadRequestException("Unknown mood");
            }
        }
        return new DeckBuilder.Request(people, coupleKey, group == null ? null : group.getId(), genres, moodGenres,
                from, to, f.maxRuntime(), content);
    }

    private String write(Filters f) {
        try {
            return json.writeValueAsString(f);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Filters read(String text) {
        if (text == null) {
            return null;
        }
        try {
            return json.readValue(text, Filters.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    static String displayName(User u) {
        return u.getFirstName() != null && !u.getFirstName().isBlank() ? u.getFirstName() : u.getDisplayUsername();
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
