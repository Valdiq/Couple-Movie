package vladyslav.stasyshyn.couple_movie.night;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ForbiddenException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.night.MovieNightRepository.Film;
import vladyslav.stasyshyn.couple_movie.night.MovieNightRepository.NewNight;
import vladyslav.stasyshyn.couple_movie.night.MovieNightRepository.Night;
import vladyslav.stasyshyn.couple_movie.night.MovieNightRepository.Rsvp;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.taste.TasteService;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteService.GroupVoteDecided;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * F-12: movie-night planner. A couple (Duo) or a group (the host's Group plan) plans a night at a local time in a time
 * zone, with a film or "decide on the night" (a live swipe, or a group vote whose winner fills the film in through
 * {@link GroupVoteDecided}). Everyone answers yes, maybe or no. Push: at creation to the others, 24 hours before
 * (only when the night was planned more than a day ahead), 1 hour before, and 3 hours after the start a "how was it"
 * prompt to mark it watched and rate in secret (F-07). Weekly nights roll on to the same local time next week.
 *
 * <p>Access: a couple's nights only to the two linked partners, a group's to its members; 404 for everyone else.
 * Planning and editing need the plan; answering, "watched", skipping and cancelling an existing night do not (a lapsed
 * plan never strands a night). Reminders are claimed row by row with {@code SKIP LOCKED}, so with several instances
 * each one goes out once.
 */
@Service
public class MovieNightService {

    private static final Logger log = LoggerFactory.getLogger(MovieNightService.class);
    static final int MAX_FUTURE = 10;
    static final int RECENT = 5;
    static final Duration MIN_AHEAD = Duration.ofMinutes(1);
    static final Duration MAX_AHEAD = Duration.ofDays(366);
    static final Duration DAY = Duration.ofHours(24);
    static final Duration HOUR = Duration.ofHours(1);
    /** A night that started this long ago still shows, asking "how was it". */
    static final Duration SHOW_AFTER_START = Duration.ofDays(2);
    /** A night made from a vote starts at least this long after the result (rounded up to the half hour). */
    static final Duration VOTE_NIGHT_AFTER = Duration.ofMinutes(30);
    static final Set<String> ANSWERS = Set.of("YES", "MAYBE", "NO");
    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,10}");

    private final MovieNightRepository repo;
    private final EntitlementService entitlements;
    private final UserRepository users;
    private final WatchGroupRepository groups;
    private final WatchGroupMemberRepository members;
    private final PushNotifier push;
    private final NightMailer mailer;
    private final TransactionTemplate tx;
    private final TransactionTemplate newTx;

    public MovieNightService(MovieNightRepository repo, EntitlementService entitlements, UserRepository users,
                             WatchGroupRepository groups, WatchGroupMemberRepository members, PushNotifier push,
                             NightMailer mailer, PlatformTransactionManager transactions) {
        this.repo = repo;
        this.entitlements = entitlements;
        this.users = users;
        this.groups = groups;
        this.members = members;
        this.push = push;
        this.mailer = mailer;
        this.tx = new TransactionTemplate(transactions);
        this.newTx = new TransactionTemplate(transactions);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // ------------------------------------------------------------------ API shapes

    /**
     * @param entitled whether this couple or group can plan nights; existing nights work either way
     * @param upcoming planned nights, soonest first (including ones that started in the last 2 days)
     * @param watched  the last watched nights
     */
    public record View(boolean entitled, String unlockPlan, List<NightView> upcoming, List<NightView> watched) {
    }

    /**
     * @param startsAt   the start in UTC
     * @param localStart the wall-clock start in {@code timeZone}
     * @param film       null: decide on the night
     * @param voteOpen   whether the linked group vote is still open (null without a vote)
     * @param started    the start has passed: the night can be marked watched
     */
    public record NightView(long id, String kind, Long groupId, LocalDateTime startsAt, LocalDateTime localStart,
                            String timeZone, FilmView film, Long voteId, Boolean voteOpen, boolean repeatWeekly,
                            String status, boolean started, String createdBy, boolean createdByMe, boolean canEdit,
                            List<Person> people, String myAnswer, LocalDateTime watchedAt) {
    }

    public record FilmView(String imdbId, String title, String poster, String year) {
    }

    /** {@code answer} null: not answered yet. */
    public record Person(long userId, String name, boolean me, String answer) {
    }

    /**
     * {@code localStart} {@code 2026-12-24T20:00}; {@code timeZone} an IANA id; {@code imdbId} null for "decide on the
     * night"; {@code repeatWeekly} defaults to false.
     */
    public record PlanRequest(String localStart, String timeZone, String imdbId, Boolean repeatWeekly) {
    }

    /** {@code answer} YES, MAYBE or NO. */
    public record RsvpRequest(String answer) {
    }

    public record VoteLinkRequest(Long voteId) {
    }

    /** Where a night lives and who is in it. */
    private record Scope(String coupleKey, WatchGroup group, List<Long> people, long viewer) {
        boolean couple() {
            return coupleKey != null;
        }
    }

    // ------------------------------------------------------------------ reads

    @Transactional(readOnly = true)
    public View couple(User principal) {
        Scope scope = coupleScope(principal.getId());
        return view(scope, entitlements.movieNights(me(principal)), "DUO");
    }

    @Transactional(readOnly = true)
    public View group(User principal, long groupId) {
        Scope scope = groupScope(principal.getId(), groupId);
        return view(scope, entitlements.groupMovieNights(scope.group()), "GROUP");
    }

    @Transactional(readOnly = true)
    public NightView get(User principal, long nightId) {
        Night night = repo.find(nightId).orElseThrow(MovieNightService::notFound);
        return views(List.of(night), scopeOf(night, principal.getId())).get(0);
    }

    // ------------------------------------------------------------------ writes

    @Transactional
    public NightView planCouple(User principal, PlanRequest request) {
        Scope scope = coupleScope(principal.getId());
        return plan(principal, scope, request, () -> entitlements.movieNights(me(principal)), "Movie nights come with Duo.");
    }

    @Transactional
    public NightView planGroup(User principal, long groupId, PlanRequest request) {
        Scope scope = groupScope(principal.getId(), groupId);
        return plan(principal, scope, request, () -> entitlements.groupMovieNights(scope.group()),
                "Movie nights in a group come with the host's Group plan.");
    }

    @Transactional
    public NightView update(User principal, long nightId, PlanRequest request) {
        Night night = repo.lock(nightId).orElseThrow(MovieNightService::notFound);
        Scope scope = scopeOf(night, principal.getId());
        Input in = input(request);
        requireEditor(night, scope);
        requirePlanned(night);
        requirePlan(scope, principal);
        LocalDateTime now = now();
        boolean moved = !in.local().equals(night.localStart()) || !in.zone().getId().equals(night.timeZone());
        LocalDateTime startsAt = moved ? future(in, now) : night.startsAt();
        Film film = in.imdbId() == null ? null : Objects.equals(in.imdbId(), filmId(night)) ? night.film()
                : film(in.imdbId(), scope);
        boolean filmChanged = !Objects.equals(filmId(night), in.imdbId());
        repo.update(nightId, startsAt, in.local(), in.zone().getId(), film, in.repeatWeekly(), moved,
                remindedDay(startsAt, now), remindedHour(startsAt, now), now);
        if (moved || filmChanged) {
            Night saved = repo.find(nightId).orElseThrow();
            notifyOthers(scope, saved, PushCategory.MOVIE_NIGHT_CHANGED, principal.getId());
        }
        return views(List.of(repo.find(nightId).orElseThrow()), scope).get(0);
    }

    @Transactional
    public NightView rsvp(User principal, long nightId, RsvpRequest request) {
        Night night = repo.lock(nightId).orElseThrow(MovieNightService::notFound);
        Scope scope = scopeOf(night, principal.getId());
        String answer = request == null || request.answer() == null ? null : request.answer().trim().toUpperCase();
        if (answer == null || !ANSWERS.contains(answer)) {
            throw new BadRequestException("INVALID_ANSWER", "Answer yes, maybe or no.");
        }
        requirePlanned(night);
        repo.upsertRsvp(nightId, principal.getId(), answer, now());
        return views(List.of(night), scope).get(0);
    }

    /** Links a group vote started for this night; its winner fills the film in. */
    @Transactional
    public NightView linkVote(User principal, long nightId, VoteLinkRequest request) {
        Night night = repo.lock(nightId).orElseThrow(MovieNightService::notFound);
        Scope scope = scopeOf(night, principal.getId());
        if (request == null || request.voteId() == null) {
            throw new BadRequestException("INVALID_VOTE", "Which vote?");
        }
        if (scope.couple()) {
            throw new BadRequestException("INVALID_VOTE", "Votes are for group nights.");
        }
        requirePlanned(night);
        MovieNightRepository.VoteInfo vote = repo.vote(request.voteId())
                .filter(v -> v.groupId() == night.groupId())
                .orElseThrow(() -> new BadRequestException("INVALID_VOTE", "That vote is not in this group."));
        if (!vote.open()) {
            throw new ConflictException("VOTE_CLOSED", "This vote is closed.");
        }
        try {
            repo.linkVote(nightId, request.voteId(), now());
        } catch (DuplicateKeyException e) {
            throw new ConflictException("VOTE_LINKED", "This vote already belongs to another night.");
        }
        return views(List.of(repo.find(nightId).orElseThrow()), scope).get(0);
    }

    /** After the start: the night is watched, the film goes on the list as watched (so it can be rated in secret). */
    @Transactional
    public NightView watched(User principal, long nightId) {
        Night night = repo.lock(nightId).orElseThrow(MovieNightService::notFound);
        Scope scope = scopeOf(night, principal.getId());
        requirePlanned(night);
        LocalDateTime now = now();
        if (night.startsAt().isAfter(now)) {
            throw new ConflictException("NOT_STARTED", "The night has not started yet.");
        }
        if (night.film() == null) {
            throw new ConflictException("NO_FILM", "Pick the film you watched first.");
        }
        repo.setStatus(nightId, "WATCHED", now, now);
        boolean mayAdd = scope.couple() ? entitlements.movieNights(me(principal))
                : entitlements.groupMovieNights(scope.group());
        if (scope.couple()) {
            repo.watchedOnCoupleList(scope.coupleKey(), principal.getId(), night.film(), mayAdd, now);
        } else {
            repo.watchedOnGroupList(scope.group().getId(), principal.getId(), night.film(), mayAdd, now);
        }
        rollForward(night, now);
        return views(List.of(repo.find(nightId).orElseThrow()), scope).get(0);
    }

    /** Skips this week of a weekly night; the next one is planned a week later. */
    @Transactional
    public NightView skip(User principal, long nightId) {
        Night night = repo.lock(nightId).orElseThrow(MovieNightService::notFound);
        Scope scope = scopeOf(night, principal.getId());
        requireEditor(night, scope);
        requirePlanned(night);
        if (!night.repeatWeekly()) {
            throw new ConflictException("NOT_RECURRING", "Only a weekly night can be skipped; cancel this one.");
        }
        LocalDateTime now = now();
        repo.setStatus(nightId, "SKIPPED", null, now);
        Optional<Night> next = rollForward(night, now);
        next.ifPresent(n -> notifyOthers(scope, n, PushCategory.MOVIE_NIGHT_CHANGED, principal.getId()));
        return views(List.of(repo.find(nightId).orElseThrow()), scope).get(0);
    }

    /** Cancels this night (and ends a weekly series). */
    @Transactional
    public NightView cancel(User principal, long nightId) {
        Night night = repo.lock(nightId).orElseThrow(MovieNightService::notFound);
        Scope scope = scopeOf(night, principal.getId());
        requireEditor(night, scope);
        requirePlanned(night);
        repo.setStatus(nightId, "CANCELLED", null, now());
        notifyOthers(scope, night, PushCategory.MOVIE_NIGHT_CANCELLED, principal.getId());
        return views(List.of(repo.find(nightId).orElseThrow()), scope).get(0);
    }

    // ------------------------------------------------------------------ F-11 hook

    /**
     * The vote's winner goes into the planned night the vote was started for; a vote started without one gets a new
     * night (when the group still has the plan) half an hour after the result, rounded up to the half hour. Runs after
     * the vote's transaction committed, in its own: a failure here never undoes the count.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onVoteDecided(GroupVoteDecided event) {
        try {
            newTx.executeWithoutResult(status -> fillFromVote(event));
        } catch (RuntimeException e) {
            log.warn("Movie night for group vote {} not updated: {}", event.voteId(), e.toString());
        }
    }

    void fillFromVote(GroupVoteDecided event) {
        LocalDateTime now = now();
        if (!repo.fillFromVote(event.voteId(), event.imdbId(), now).isEmpty() || repo.hasNightForVote(event.voteId())) {
            return;
        }
        WatchGroup group = groups.findById(event.groupId()).orElse(null);
        Optional<Film> film = repo.voteCandidate(event.voteId(), event.imdbId());
        if (group == null || film.isEmpty() || !entitlements.groupMovieNights(group)) {
            return;
        }
        Long startedBy = repo.vote(event.voteId()).map(MovieNightRepository.VoteInfo::startedBy).orElse(null);
        ZoneId zone = repo.latestZone(group.getId()).map(ZoneId::of).orElse(ZoneOffset.UTC);
        LocalDateTime startsAt = NightTime.nextHalfHour(now.plus(VOTE_NIGHT_AFTER));
        repo.insert(new NewNight(null, group.getId(), startedBy, startsAt, NightTime.toLocal(startsAt, zone),
                zone.getId(), film.get(), event.voteId(), false, null, remindedDay(startsAt, now),
                remindedHour(startsAt, now)), now);
    }

    // ------------------------------------------------------------------ jobs

    /** Sends due reminders and "how was it" prompts (each claim in its own transaction; run by DueWork). */
    public void runDueWork() {
        LocalDateTime now = now();
        tx.executeWithoutResult(s -> repo.claimHourReminders(now, 200)
                .forEach(n -> remind(n, PushCategory.MOVIE_NIGHT_HOUR)));
        tx.executeWithoutResult(s -> repo.claimDayReminders(now, 200)
                .forEach(n -> remind(n, PushCategory.MOVIE_NIGHT_DAY)));
        tx.executeWithoutResult(s -> repo.claimAfterPrompts(now, 200).forEach(n -> {
            remind(n, PushCategory.MOVIE_NIGHT_AFTER);
            rollForward(n, now);
        }));
    }

    /** The earliest unsent reminder or prompt. */
    public Optional<Instant> nextDue() {
        return repo.nextDue(now()).map(t -> t.toInstant(ZoneOffset.UTC));
    }

    /** Reminds everyone in the night who did not answer no; nobody when the couple is no longer linked. */
    private void remind(Night night, PushCategory category) {
        List<Long> people = participants(night);
        Set<Long> declined = repo.rsvps(List.of(night.id())).stream().filter(r -> "NO".equals(r.answer()))
                .map(Rsvp::userId).collect(Collectors.toSet());
        Map<String, String> params = params(night, null);
        for (Long person : people) {
            if (!declined.contains(person)) {
                push.notify(person, category, params, path(night), "night-" + night.id());
            }
        }
    }

    // ------------------------------------------------------------------ internals

    private record Input(LocalDateTime local, ZoneId zone, String imdbId, boolean repeatWeekly) {
    }

    private NightView plan(User principal, Scope scope, PlanRequest request, java.util.function.BooleanSupplier plan,
                           String lockedMessage) {
        Input in = input(request);
        if (!plan.getAsBoolean()) {
            throw new ForbiddenException("PLAN_REQUIRED", lockedMessage);
        }
        LocalDateTime now = now();
        LocalDateTime startsAt = future(in, now);
        Film film = in.imdbId() == null ? null : film(in.imdbId(), scope);
        Long groupId = scope.couple() ? null : scope.group().getId();
        if (repo.countFuture(scope.coupleKey(), groupId, now) >= MAX_FUTURE) {
            throw new ConflictException("TOO_MANY_NIGHTS", "You have " + MAX_FUTURE + " nights planned already.");
        }
        long id = repo.insert(new NewNight(scope.coupleKey(), groupId, principal.getId(), startsAt, in.local(),
                in.zone().getId(), film, null, in.repeatWeekly(), null, remindedDay(startsAt, now),
                remindedHour(startsAt, now)), now).orElseThrow();
        repo.upsertRsvp(id, principal.getId(), "YES", now);
        Night night = repo.find(id).orElseThrow();
        notifyOthers(scope, night, PushCategory.MOVIE_NIGHT_PLANNED, principal.getId());
        return views(List.of(night), scope).get(0);
    }

    /**
     * Plans next week's night of a weekly series (same local time, no film yet), once: the series has one night per
     * local start. Returns it when it was made now.
     */
    private Optional<Night> rollForward(Night night, LocalDateTime now) {
        if (!night.repeatWeekly()) {
            return Optional.empty();
        }
        ZoneId zone = ZoneId.of(night.timeZone());
        LocalDateTime local = NightTime.nextWeek(night.localStart());
        LocalDateTime startsAt = NightTime.toUtc(local, zone);
        // A night far in the past (a long outage) moves on to the first week still ahead.
        while (!startsAt.isAfter(now)) {
            local = NightTime.nextWeek(local);
            startsAt = NightTime.toUtc(local, zone);
        }
        Optional<Long> id = repo.insert(new NewNight(night.coupleKey(), night.groupId(), night.createdBy(), startsAt,
                local, night.timeZone(), null, null, true, night.seriesId(), remindedDay(startsAt, now),
                remindedHour(startsAt, now)), now);
        id.ifPresent(i -> {
            if (night.createdBy() != null) {
                repo.upsertRsvp(i, night.createdBy(), "YES", now);
            }
        });
        return id.flatMap(repo::find);
    }

    /**
     * The 24-hour reminder is only for a night planned more than a day ahead: within a day the "planned" push
     * covers it, so it counts as sent.
     */
    static LocalDateTime remindedDay(LocalDateTime startsAt, LocalDateTime now) {
        return startsAt.isAfter(now.plus(DAY)) ? null : now;
    }

    /** Within the last hour the "planned" push is the reminder. */
    static LocalDateTime remindedHour(LocalDateTime startsAt, LocalDateTime now) {
        return startsAt.isAfter(now.plus(HOUR)) ? null : now;
    }

    private Input input(PlanRequest request) {
        if (request == null) {
            throw new BadRequestException("INVALID_TIME", "Pick a date and a time.");
        }
        LocalDateTime local = NightTime.local(request.localStart());
        ZoneId zone = NightTime.zone(request.timeZone());
        String imdbId = request.imdbId() == null || request.imdbId().isBlank() ? null : request.imdbId().trim();
        if (imdbId != null && !IMDB_ID.matcher(imdbId).matches()) {
            throw new BadRequestException("UNKNOWN_FILM", "That film could not be found.");
        }
        return new Input(local, zone, imdbId, Boolean.TRUE.equals(request.repeatWeekly()));
    }

    private static LocalDateTime future(Input in, LocalDateTime now) {
        LocalDateTime startsAt = NightTime.toUtcStrict(in.local(), in.zone());
        if (startsAt.isBefore(now.plus(MIN_AHEAD)) || startsAt.isAfter(now.plus(MAX_AHEAD))) {
            throw new BadRequestException("INVALID_TIME", "Pick a time in the future, within a year.");
        }
        return startsAt;
    }

    private Film film(String imdbId, Scope scope) {
        return repo.film(imdbId, scope.coupleKey(), scope.couple() ? null : scope.group().getId())
                .orElseThrow(() -> new BadRequestException("UNKNOWN_FILM", "That film could not be found."));
    }

    private void requirePlan(Scope scope, User principal) {
        boolean ok = scope.couple() ? entitlements.movieNights(me(principal))
                : entitlements.groupMovieNights(scope.group());
        if (!ok) {
            throw new ForbiddenException("PLAN_REQUIRED", scope.couple() ? "Movie nights come with Duo."
                    : "Movie nights in a group come with the host's Group plan.");
        }
    }

    private static void requirePlanned(Night night) {
        if (!night.planned()) {
            throw new ConflictException("NIGHT_CLOSED", "This night is over or cancelled.");
        }
    }

    private static void requireEditor(Night night, Scope scope) {
        if (!canEdit(night, scope)) {
            throw new ForbiddenException("NOT_ALLOWED", "Only who planned the night or the host can change it.");
        }
    }

    /** Either partner edits a couple's night; in a group, who planned it or the host. */
    private static boolean canEdit(Night night, Scope scope) {
        return scope.couple() || Objects.equals(night.createdBy(), scope.viewer())
                || scope.group().getOwnerId().equals(scope.viewer());
    }

    /** Push to everyone else; R-27: planned, changed and cancelled also go out by email (after the commit). */
    private void notifyOthers(Scope scope, Night night, PushCategory category, long actor) {
        Map<String, String> params = params(night, actor);
        List<Long> others = scope.people().stream().filter(person -> person != actor).toList();
        for (Long person : others) {
            push.notify(person, category, params, path(night), "night-" + night.id());
        }
        mailer.queue(others, category, night, params.getOrDefault("name", ""),
                scope.couple() ? null : scope.group().getName(), path(night));
    }

    /** Display values: who (the actor), the film title, the start as an ISO UTC instant for the device to format. */
    private Map<String, String> params(Night night, Long actor) {
        Map<String, String> params = new HashMap<>();
        params.put("at", night.startsAt() + "Z");
        if (night.film() != null) {
            params.put("title", night.film().title());
        }
        if (actor != null) {
            users.findById(actor).ifPresent(u -> params.put("name", TasteService.name(u)));
        }
        return params;
    }

    private View view(Scope scope, boolean entitled, String unlockPlan) {
        Long groupId = scope.couple() ? null : scope.group().getId();
        List<Night> upcoming = repo.upcoming(scope.coupleKey(), groupId, now().minus(SHOW_AFTER_START), MAX_FUTURE + 2);
        List<Night> watched = repo.watched(scope.coupleKey(), groupId, RECENT);
        return new View(entitled, unlockPlan, views(upcoming, scope), views(watched, scope));
    }

    private List<NightView> views(List<Night> nights, Scope scope) {
        List<Long> ids = nights.stream().map(Night::id).toList();
        Map<Long, List<Rsvp>> rsvps = repo.rsvps(ids).stream().collect(Collectors.groupingBy(Rsvp::nightId));
        Set<Long> openVotes = new HashSet<>(repo.openVotes(nights.stream().map(Night::voteId)
                .filter(Objects::nonNull).toList()));
        Map<Long, String> names = new HashMap<>();
        users.findAllById(scope.people()).forEach(u -> names.put(u.getId(), TasteService.name(u)));
        LocalDateTime now = now();
        List<NightView> out = new ArrayList<>(nights.size());
        for (Night n : nights) {
            Map<Long, String> answers = rsvps.getOrDefault(n.id(), List.of()).stream()
                    .collect(Collectors.toMap(Rsvp::userId, Rsvp::answer));
            List<Person> people = scope.people().stream().map(id -> new Person(id, names.getOrDefault(id, ""),
                    id == scope.viewer(), answers.get(id))).toList();
            String creator = n.createdBy() == null ? "" : names.computeIfAbsent(n.createdBy(),
                    k -> users.findById(k).map(TasteService::name).orElse(""));
            FilmView film = n.film() == null ? null : new FilmView(n.film().imdbId(), n.film().title(),
                    n.film().poster(), n.film().year());
            out.add(new NightView(n.id(), scope.couple() ? "COUPLE" : "GROUP", n.groupId(), n.startsAt(),
                    n.localStart(), n.timeZone(), film, n.voteId(), n.voteId() == null ? null : openVotes.contains(n.voteId()),
                    n.repeatWeekly(), n.status(), !n.startsAt().isAfter(now), creator,
                    Objects.equals(n.createdBy(), scope.viewer()), n.planned() && canEdit(n, scope), people,
                    answers.get(scope.viewer()), n.watchedAt()));
        }
        return out;
    }

    /** The night's people now: both partners while still linked (else nobody), or the group's members. */
    private List<Long> participants(Night night) {
        if (night.coupleKey() != null) {
            String[] ids = night.coupleKey().split(":");
            long a = Long.parseLong(ids[0]);
            long b = Long.parseLong(ids[1]);
            boolean linked = users.findById(a).map(u -> Objects.equals(u.getPartnerId(), b)).orElse(false)
                    && users.findById(b).map(u -> Objects.equals(u.getPartnerId(), a)).orElse(false);
            return linked ? List.of(a, b) : List.of();
        }
        return memberIds(night.groupId());
    }

    private Scope scopeOf(Night night, long userId) {
        if (night.coupleKey() != null) {
            Scope scope = coupleScopeOrNull(userId);
            if (scope == null || !scope.coupleKey().equals(night.coupleKey())) {
                throw notFound();
            }
            return scope;
        }
        return groupScope(userId, night.groupId());
    }

    private Scope coupleScope(long userId) {
        Scope scope = coupleScopeOrNull(userId);
        if (scope == null) {
            throw new ResourceNotFoundException("NO_PARTNER", "Link a partner to plan movie nights together.");
        }
        return scope;
    }

    /** Only mutually linked partners form a couple (an unlinked pair loses access to its nights at once). */
    private Scope coupleScopeOrNull(long userId) {
        User me = users.findById(userId).orElseThrow(MovieNightService::notFound);
        if (me.getPartnerId() == null) {
            return null;
        }
        return users.findById(me.getPartnerId()).filter(p -> me.getId().equals(p.getPartnerId()))
                .map(p -> new Scope(CoupleMovie.buildCoupleKey(me.getId(), p.getId()), null,
                        List.of(Math.min(me.getId(), p.getId()), Math.max(me.getId(), p.getId())), userId))
                .orElse(null);
    }

    /** 404 for anyone who is not a member: the group's (and the night's) existence is not revealed. */
    private Scope groupScope(long userId, long groupId) {
        members.findByGroupIdAndUserId(groupId, userId).orElseThrow(MovieNightService::notFound);
        WatchGroup group = groups.findById(groupId).orElseThrow(MovieNightService::notFound);
        return new Scope(null, group, memberIds(groupId), userId);
    }

    private List<Long> memberIds(long groupId) {
        return members.findByGroupId(groupId).stream().map(WatchGroupMember::getUserId).sorted().toList();
    }

    private User me(User principal) {
        return users.findById(principal.getId()).orElseThrow(MovieNightService::notFound);
    }

    private static String filmId(Night night) {
        return night.film() == null ? null : night.film().imdbId();
    }

    private static String path(Night night) {
        return (night.coupleKey() != null ? "/Couple" : "/Group") + "?night=" + night.id();
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Movie night not found");
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
