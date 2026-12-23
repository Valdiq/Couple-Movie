package vladyslav.stasyshyn.couple_movie.sealed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMovie;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ForbiddenException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.CoupleMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.sealed.SealedRatingRepository.Round;
import vladyslav.stasyshyn.couple_movie.sealed.SealedRatingRepository.Sealed;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * F-07: sealed post-film ratings. Each person who watched a film from the couple's shared list (or a group's list)
 * rates it privately; nobody else sees the value until everyone in that watch has rated, or 7 days after the first
 * rating, whichever comes first. The reveal copies the ratings into the open ratings ({@code couple_movies},
 * {@code watch_group_movie_ratings}), so the taste score (F-06) and the recommendations pick them up.
 *
 * <p>Sealed values are only ever read here, and only returned to their author before the reveal. Couples need Us
 * upgraded (Duo), groups the host's Group plan; without it the read is an empty locked view and sealing is a 403.
 * A round is locked while a rating is added, so the last two ratings arriving together reveal exactly once.
 */
@Service
public class SealedRatingService {

    private static final Logger log = LoggerFactory.getLogger(SealedRatingService.class);
    static final Duration REVEAL_AFTER = Duration.ofDays(7);
    static final int MAX_NOTE = 140;

    private final SealedRatingRepository repo;
    private final EntitlementService entitlements;
    private final UserRepository users;
    private final CoupleMovieRepository coupleMovies;
    private final WatchGroupRepository groups;
    private final WatchGroupMemberRepository members;
    private final WatchGroupMovieRepository groupMovies;
    private final PushNotifier push;
    private final CacheManager caches;
    private final TransactionTemplate tx;

    public SealedRatingService(SealedRatingRepository repo, EntitlementService entitlements, UserRepository users,
                               CoupleMovieRepository coupleMovies, WatchGroupRepository groups,
                               WatchGroupMemberRepository members, WatchGroupMovieRepository groupMovies,
                               PushNotifier push, CacheManager caches, TransactionTemplate tx) {
        this.repo = repo;
        this.entitlements = entitlements;
        this.users = users;
        this.coupleMovies = coupleMovies;
        this.groups = groups;
        this.members = members;
        this.groupMovies = groupMovies;
        this.push = push;
        this.caches = caches;
        this.tx = tx;
    }

    /** @param unlockPlan the plan that unlocks sealed ratings here: DUO for a couple, GROUP for a group */
    public record View(boolean entitled, String unlockPlan, List<RoundView> rounds) {
    }

    /** @param state SEALED until everyone rated or 7 days passed, then REVEALED */
    public record RoundView(String imdbId, String title, String state, LocalDateTime openedAt,
                            LocalDateTime revealDueAt, LocalDateTime revealedAt, boolean timedOut,
                            List<Person> people) {
    }

    /** {@code rating} and {@code note} are null for anyone but the viewer until the round is revealed. */
    public record Person(long userId, String name, boolean me, boolean sealed, Double rating, String note) {
    }

    // ------------------------------------------------------------------ couple

    @Transactional
    public View couple(User principal) {
        Couple c = couple(principal.getId());
        if (!entitlements.sealedRatings(c.me())) {
            return new View(false, "DUO", List.of());
        }
        List<Round> rounds = revealOverdue(repo.forCouple(c.key()));
        return new View(true, "DUO", views(rounds, principal.getId()));
    }

    @Transactional
    public RoundView sealCouple(User principal, String imdbId, Map<String, Object> body) {
        Couple c = couple(principal.getId());
        CoupleMovie film = coupleMovies.findByCoupleKeyAndImdbId(c.key(), imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Movie not found in shared list"));
        Input input = input(body);
        if (!entitlements.sealedRatings(c.me())) {
            throw locked("Sealed ratings come with Duo.");
        }
        LocalDateTime now = now();
        Round round = repo.openAndLockCoupleRound(film.getId(), now, now.plus(REVEAL_AFTER));
        repo.markCoupleFilmWatched(film.getId());
        return seal(round, c.me(), input, now);
    }

    // ------------------------------------------------------------------ group

    @Transactional
    public View group(User principal, long groupId) {
        WatchGroup group = memberGroup(principal.getId(), groupId);
        if (!entitlements.groupSealedRatings(group)) {
            return new View(false, "GROUP", List.of());
        }
        List<Round> rounds = revealOverdue(repo.forGroup(groupId));
        return new View(true, "GROUP", views(rounds, principal.getId()));
    }

    @Transactional
    public RoundView sealGroup(User principal, long groupId, String imdbId, Map<String, Object> body) {
        WatchGroup group = memberGroup(principal.getId(), groupId);
        WatchGroupMovie film = groupMovies.findByGroupIdAndImdbId(groupId, imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Movie not found in this group"));
        Input input = input(body);
        if (!entitlements.groupSealedRatings(group)) {
            throw locked("Sealed ratings in a group come with the host's Group plan.");
        }
        User me = users.findById(principal.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        LocalDateTime now = now();
        Round round = repo.openAndLockGroupRound(film.getId(), now, now.plus(REVEAL_AFTER));
        repo.markGroupFilmWatched(film.getId());
        return seal(round, me, input, now);
    }

    // ------------------------------------------------------------------ timeout

    /** Reveals rounds whose 7 days are over (each round in its own short transaction; run by DueWork). */
    public void revealOverdueRounds() {
        int revealed = 0;
        for (Long id : repo.overdue(now(), 500)) {
            Boolean done = tx.execute(status -> repo.lockOpen(id).map(round -> reveal(round, null, true))
                    .orElse(false));
            if (Boolean.TRUE.equals(done)) {
                revealed++;
            }
        }
        if (revealed > 0) {
            log.info("Revealed {} sealed rating round(s) after the 7-day timeout", revealed);
        }
    }

    /** The earliest reveal still to come. */
    public Optional<Instant> nextDue() {
        return repo.nextDue().map(t -> t.toInstant(ZoneOffset.UTC));
    }

    // ------------------------------------------------------------------ internals

    private record Couple(User me, User partner, String key) {
    }

    private record Input(double rating, String note) {
    }

    private RoundView seal(Round round, User me, Input input, LocalDateTime now) {
        if (round.revealed()) {
            throw new ConflictException("ALREADY_REVEALED", "The ratings for this film are already revealed.");
        }
        boolean first = repo.upsertRating(round.id(), me.getId(), input.rating(), input.note(), now);
        List<Long> people = participants(round);
        List<Long> sealed = repo.ratings(List.of(round.id())).stream().map(Sealed::userId).toList();
        Round current = round;
        if (sealed.containsAll(people)) {
            reveal(round, me.getId(), false);
            current = new Round(round.id(), round.coupleMovieId(), round.groupMovieId(), round.coupleKey(),
                    round.groupId(), round.imdbId(), round.title(), round.openedAt(), round.revealDueAt(), now, false);
        } else if (first) {
            Map<String, String> params = Map.of("name", name(me), "title", nullToEmpty(round.title()));
            for (Long other : people) {
                if (!other.equals(me.getId()) && !sealed.contains(other)) {
                    push.notify(other, PushCategory.SEALED_RATING, params, path(round), "sealed-" + round.id());
                }
            }
        }
        return views(List.of(current), me.getId()).get(0);
    }

    /**
     * Marks the round revealed, copies the ratings of everyone still taking part into the open ratings and tells the
     * others. {@code trigger} is whoever's rating completed the round (they see the reveal on screen), else null.
     */
    private boolean reveal(Round round, Long trigger, boolean timedOut) {
        if (!repo.markRevealed(round.id(), now(), timedOut)) {
            return false;
        }
        List<Long> people = participants(round);
        List<Sealed> ratings = repo.ratings(List.of(round.id())).stream()
                .filter(r -> people.contains(r.userId())).toList();
        if (round.coupleMovieId() != null) {
            coupleMovies.findById(round.coupleMovieId()).ifPresent(film -> {
                ratings.forEach(r -> setCoupleRating(film, r.userId(), r.rating()));
                coupleMovies.save(film);
            });
        } else {
            ratings.forEach(r -> repo.writeGroupRating(round.groupMovieId(), r.userId(), r.rating()));
        }
        Cache recommendations = caches.getCache("recommendations");
        Map<String, String> params = Map.of("title", nullToEmpty(round.title()));
        for (Long id : people) {
            if (recommendations != null) {
                recommendations.evict(id);
            }
            if (!id.equals(trigger)) {
                push.notify(id, PushCategory.RATINGS_REVEALED, params, path(round), "sealed-" + round.id());
            }
        }
        return true;
    }

    /** The same slot rules as an open rating (CoupleMovieService#rateMovie). */
    private static void setCoupleRating(CoupleMovie film, long userId, double rating) {
        if (Objects.equals(film.getUser1Id(), userId)) {
            film.setUser1Rating(rating);
        } else if (Objects.equals(film.getUser2Id(), userId)) {
            film.setUser2Rating(rating);
        } else if (film.getUser1Id() == null) {
            film.setUser1Id(userId);
            film.setUser1Rating(rating);
        } else {
            film.setUser2Id(userId);
            film.setUser2Rating(rating);
        }
    }

    private List<Round> revealOverdue(List<Round> rounds) {
        LocalDateTime now = now();
        List<Round> out = new ArrayList<>(rounds.size());
        for (Round r : rounds) {
            if (!r.revealed() && !r.revealDueAt().isAfter(now)) {
                Round locked = repo.lockOpen(r.id()).orElse(null);
                if (locked != null && reveal(locked, null, true)) {
                    r = new Round(r.id(), r.coupleMovieId(), r.groupMovieId(), r.coupleKey(), r.groupId(),
                            r.imdbId(), r.title(), r.openedAt(), r.revealDueAt(), now, true);
                }
            }
            out.add(r);
        }
        return out;
    }

    /** The couple from the round's key (stays right after an unlink), or the group's current members. */
    private List<Long> participants(Round round) {
        if (round.coupleKey() != null) {
            String[] ids = round.coupleKey().split(":");
            return List.of(Long.parseLong(ids[0]), Long.parseLong(ids[1]));
        }
        return members.findByGroupId(round.groupId()).stream().map(WatchGroupMember::getUserId).sorted().toList();
    }

    private List<RoundView> views(List<Round> rounds, long viewer) {
        Map<Long, List<Sealed>> byRound = repo.ratings(rounds.stream().map(Round::id).toList()).stream()
                .collect(Collectors.groupingBy(Sealed::roundId));
        Map<Long, String> names = new HashMap<>();
        List<RoundView> out = new ArrayList<>(rounds.size());
        for (Round round : rounds) {
            Map<Long, Sealed> sealed = byRound.getOrDefault(round.id(), List.of()).stream()
                    .collect(Collectors.toMap(Sealed::userId, Function.identity()));
            List<Long> ids = new ArrayList<>(participants(round));
            ids.sort((a, b) -> a == viewer ? -1 : b == viewer ? 1 : Long.compare(a, b));
            List<Person> people = new ArrayList<>(ids.size());
            for (Long id : ids) {
                Sealed s = sealed.get(id);
                // The rule of the feature: someone else's value only after the reveal.
                boolean visible = s != null && (round.revealed() || id == viewer);
                String name = names.computeIfAbsent(id, k -> users.findById(k).map(SealedRatingService::name).orElse(""));
                people.add(new Person(id, name, id == viewer, s != null, visible ? s.rating() : null,
                        visible ? s.note() : null));
            }
            out.add(new RoundView(round.imdbId(), round.title(), round.revealed() ? "REVEALED" : "SEALED",
                    round.openedAt(), round.revealDueAt(), round.revealedAt(), round.timedOut(), people));
        }
        return out;
    }

    private Couple couple(long userId) {
        User me = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User partner = me.getPartnerId() == null ? null : users.findById(me.getPartnerId())
                .filter(p -> me.getId().equals(p.getPartnerId())).orElse(null);
        if (partner == null) {
            throw new ResourceNotFoundException("NO_PARTNER", "Link a partner to rate films together.");
        }
        return new Couple(me, partner, CoupleMovie.buildCoupleKey(me.getId(), partner.getId()));
    }

    /** 404 for anyone who is not a member: the group's existence is not revealed. */
    private WatchGroup memberGroup(long userId, long groupId) {
        members.findByGroupIdAndUserId(groupId, userId).orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        return groups.findById(groupId).orElseThrow(() -> new ResourceNotFoundException("Group not found"));
    }

    /** 0.5 to 5 stars in half steps, and an optional one-line note of up to 140 characters. */
    static Input input(Map<String, Object> body) {
        if (body == null || !body.containsKey("rating")) {
            throw new BadRequestException("INVALID_RATING", "A rating from 0.5 to 5 stars is required.");
        }
        double rating = InputBounds.rating(body.get("rating"));
        if (rating < 0.5 || rating * 2 != Math.rint(rating * 2)) {
            throw new BadRequestException("INVALID_RATING", "A rating from 0.5 to 5 stars in half steps is required.");
        }
        Object rawNote = body.get("note");
        if (rawNote != null && !(rawNote instanceof String)) {
            throw new BadRequestException("INVALID_NOTE", "The note must be text.");
        }
        String note = rawNote == null ? null : ((String) rawNote).replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
        if (note != null && note.codePointCount(0, note.length()) > MAX_NOTE) {
            throw new BadRequestException("INVALID_NOTE", "The note can be up to " + MAX_NOTE + " characters.");
        }
        return new Input(rating, note == null || note.isEmpty() ? null : note);
    }

    private static ForbiddenException locked(String message) {
        return new ForbiddenException("PLAN_REQUIRED", message);
    }

    private static String path(Round round) {
        return (round.coupleKey() != null ? "/Couple" : "/Group") + "?sealed="
                + URLEncoder.encode(round.imdbId(), StandardCharsets.UTF_8);
    }

    private static String name(User u) {
        String name = u.getFirstName() != null && !u.getFirstName().isBlank() ? u.getFirstName() : u.getDisplayUsername();
        return name == null ? "" : name;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
