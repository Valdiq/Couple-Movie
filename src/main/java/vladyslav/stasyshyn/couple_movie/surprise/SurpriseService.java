package vladyslav.stasyshyn.couple_movie.surprise;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.Movie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.repository.MovieRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.service.EmotionGenreService;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;
import vladyslav.stasyshyn.couple_movie.skips.SkipSource;
import vladyslav.stasyshyn.couple_movie.taste.TasteMath;
import vladyslav.stasyshyn.couple_movie.taste.TasteRepository;
import vladyslav.stasyshyn.couple_movie.taste.TasteService;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * F-14: Surprise Me. One tap gives one film the person, the couple or the group is likely to enjoy tonight, with the
 * reasons why. No AI model is called.
 *
 * <ul>
 *   <li>Taste: the F-06 profiles (favourites, ratings on the shared or group list) and their catalogue vectors. Duo
 *   blends both partners, the host's Group plan blends every member; otherwise only the caller's taste counts and the
 *   answer says which plan would blend them.</li>
 *   <li>Candidates: films near the blended taste ranked by the person they suit least, or, without vectors, well-liked
 *   films in the shared top genres. Films anyone in the couple or group already saved, rated, has on a list or
 *   swiped left on are left out, as are films shown earlier in the same run ("another one"). F-09: the caller's
 *   recent skips are left out too, and films near their skips or of genres they skip often are ranked lower.</li>
 *   <li>Pick: one of the best {@value #TOP}, at random, so "another one" varies.</li>
 *   <li>Limits: the free plan has a daily allowance, counted only when a film is found. Rolls alone are unlimited
 *   with Solo or Duo, rolls for the couple with Duo, rolls for a group with the host's Group plan.</li>
 * </ul>
 */
@Service
public class SurpriseService {

    static final int POOL = 40;
    static final int TOP = 12;
    static final int MAX_EXCLUDE = 50;
    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,10}");

    private final SurpriseRepository repo;
    private final TasteService taste;
    private final EntitlementService entitlements;
    private final UserRepository users;
    private final WatchGroupRepository groups;
    private final WatchGroupMemberRepository members;
    private final MovieRepository movies;
    private final EmotionGenreService moods;
    private final WatchAvailability availability;
    private final SkipService skips;

    public SurpriseService(SurpriseRepository repo, TasteService taste, EntitlementService entitlements,
                           UserRepository users, WatchGroupRepository groups, WatchGroupMemberRepository members,
                           MovieRepository movies, EmotionGenreService moods,
                           WatchAvailability availability, SkipService skips) {
        this.repo = repo;
        this.taste = taste;
        this.entitlements = entitlements;
        this.users = users;
        this.groups = groups;
        this.members = members;
        this.movies = movies;
        this.moods = moods;
        this.availability = availability;
        this.skips = skips;
    }

    /**
     * Every field may be absent.
     *
     * @param who        ME (default) or COUPLE (the caller and their linked partner)
     * @param mood       a mood name from the mood map
     * @param maxRuntime longest runtime in minutes, 30 to 600
     * @param era        ANY (default), NEW (the last few years) or CLASSIC (25 years or older)
     * @param exclude    IMDb ids already shown in this run, at most {@value #MAX_EXCLUDE}
     * @param skipped    F-09: the film shown just before that the caller passed over with "another one" (a skip)
     * @param myServices F-03: only films that stream on one of the caller's services
     * @param country    F-03: the browser's country, used for "my services" when the caller saved none
     */
    public record Request(String who, String mood, Integer maxRuntime, String era, List<String> exclude,
                          String skipped, Boolean myServices, String country) {
    }

    /** Someone whose taste or films count; only first names or usernames, never emails. */
    public record Person(long id, String name, boolean you) {
    }

    /**
     * @param mode       ME, COUPLE or GROUP
     * @param together   the tastes of everyone in {@code people} were blended
     * @param unlockPlan the plan that would blend them (DUO or GROUP) when they were not, else null
     */
    public record Response(String mode, boolean together, String unlockPlan, Movie movie, List<TasteMath.Why> reasons,
                           List<Person> people) {
    }

    @Transactional
    public Response forUser(User principal, Request request) {
        Request r = request == null ? new Request(null, null, null, null, null, null, null, null) : request;
        SurpriseRepository.Constraints c = constraints(r);
        User me = users.findById(principal.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        recordSkip(me, r);
        User partner = me.getPartnerId() == null ? null : users.findById(me.getPartnerId())
                .filter(p -> me.getId().equals(p.getPartnerId())).orElse(null);
        String coupleKey = partner == null ? null : CoupleMovie.buildCoupleKey(me.getId(), partner.getId());
        String who = r.who() == null ? "ME" : r.who().toUpperCase(Locale.ROOT);
        return switch (who) {
            case "ME" -> pick(me, "ME", List.of(me), coupleKey, null, true, null, c, r);
            case "COUPLE" -> {
                if (partner == null) {
                    throw new ResourceNotFoundException("NO_PARTNER", "Link a partner to get a surprise for both of you.");
                }
                yield pick(me, "COUPLE", List.of(me, partner), coupleKey, null, entitlements.surpriseTogether(me), null, c, r);
            }
            default -> throw new BadRequestException("who must be ME or COUPLE");
        };
    }

    /** A surprise for a group the caller is a member of; 404 for anyone else (the group's existence is not revealed). */
    @Transactional
    public Response forGroup(User principal, long groupId, Request request) {
        Request r = request == null ? new Request(null, null, null, null, null, null, null, null) : request;
        members.findByGroupIdAndUserId(groupId, principal.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        WatchGroup group = groups.findById(groupId).orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        SurpriseRepository.Constraints c = constraints(r);
        User me = users.findById(principal.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        recordSkip(me, r);
        List<User> people = new ArrayList<>();
        people.add(me);
        members.findByGroupId(groupId).stream().map(WatchGroupMember::getUserId).sorted()
                .filter(id -> !id.equals(me.getId())).forEach(id -> users.findById(id).ifPresent(people::add));
        return pick(me, "GROUP", people, null, groupId, entitlements.groupSurpriseTogether(group), group, c, r);
    }

    private Response pick(User me, String mode, List<User> people, String coupleKey, Long groupId, boolean together,
                          WatchGroup group, SurpriseRepository.Constraints c, Request r) {
        // F-03: "only on my services" keeps the candidates that stream on one of the caller's services.
        UnaryOperator<List<String>> onServices = Boolean.TRUE.equals(r.myServices())
                ? ids -> availability.available(ids, me, r.country()) : ids -> ids;
        List<User> tasteOf = together ? people : List.of(me);
        List<TasteMath.Person> profiles = taste.profiles(tasteOf, coupleKey, groupId);
        // "Just me" leaves out only what the caller saved, rated or skipped; the couple's shared list counts only
        // when the pick is for both of them.
        SurpriseRepository.Scope scope = new SurpriseRepository.Scope(people.stream().map(User::getId).toList(),
                "ME".equals(mode) ? null : coupleKey, groupId);

        // F-09: the caller's own skips only (never a partner's or a member's): recent ones are left out, the rest and
        // their neighbours ranked lower.
        SkipService.Profile skipped = skips.profile(me.getId());
        List<String> exclude = new ArrayList<>(c.exclude());
        exclude.addAll(skipped.hidden());
        c = new SurpriseRepository.Constraints(c.moodGenres(), c.maxRuntime(), c.yearFrom(), c.yearTo(), exclude);

        List<float[]> vectors = profiles.stream().map(TasteMath.Person::vector).filter(Objects::nonNull).toList();
        List<String> pool = List.of();
        boolean anyBeforeServices = false;
        if (!vectors.isEmpty() && repo.vectorsEnabled()) {
            List<String> near = repo.nearest(scope, c, vectors.stream().map(TasteRepository::format).toList(),
                    TasteRepository.format(TasteService.average(vectors)), POOL);
            anyBeforeServices = !near.isEmpty();
            pool = onServices.apply(near);
        }
        if (pool.isEmpty()) {
            List<String> prefer = TasteMath.shares(profiles.stream().map(TasteMath::genreWeights).toList(), 3).stream()
                    .map(s -> s.key().toLowerCase(Locale.ROOT)).toList();
            List<String> popular = repo.popular(scope, c, prefer, POOL);
            anyBeforeServices |= !popular.isEmpty();
            pool = onServices.apply(popular);
        }
        pool = skips.rerank(skipped, pool);
        if (pool.isEmpty()) {
            throw new NoFilmsException(anyBeforeServices ? "SERVICES" : loosen(scope, c));
        }
        String id = pool.get(ThreadLocalRandom.current().nextInt(Math.min(TOP, pool.size())));
        Movie movie = movies.findById(id).orElseThrow(() -> new ResourceNotFoundException("Movie not found"));
        // Counted only now, so a roll that finds nothing is free; the conditional update keeps parallel rolls exact.
        switch (mode) {
            case "GROUP" -> entitlements.consumeGroupSurprise(me, group);
            case "COUPLE" -> entitlements.consumeCoupleSurprise(me);
            default -> entitlements.consumeSurpriseMe(me);
        }

        TasteMath.Film film = new TasteMath.Film(movie.getImdbId(), movie.getTitle(), movie.getPoster(), movie.getYear(),
                TasteRepository.split(movie.getGenre(), 6), TasteRepository.split(movie.getDirector(), 2),
                TasteRepository.split(movie.getActors(), 4));
        String unlock = together || "ME".equals(mode) ? null : "GROUP".equals(mode) ? "GROUP" : "DUO";
        List<Person> who = people.stream().map(u -> new Person(u.getId(), TasteService.name(u),
                u.getId().equals(me.getId()))).toList();
        return new Response(mode, together && people.size() > 1, unlock, movie, TasteMath.why(profiles, film), who);
    }

    /**
     * R-08: the one choice that, dropped on its own, finds a film: era first (the narrowest), then length, then mood.
     * Null when none does alone. Runs only when nothing fits, one small query per choice that was set.
     */
    private String loosen(SurpriseRepository.Scope scope, SurpriseRepository.Constraints c) {
        List<String> none = List.of();
        if ((c.yearFrom() != null || c.yearTo() != null) && !repo.popular(scope,
                new SurpriseRepository.Constraints(c.moodGenres(), c.maxRuntime(), null, null, c.exclude()), none, 1).isEmpty()) {
            return "ERA";
        }
        if (c.maxRuntime() != null && !repo.popular(scope,
                new SurpriseRepository.Constraints(c.moodGenres(), null, c.yearFrom(), c.yearTo(), c.exclude()), none, 1).isEmpty()) {
            return "LENGTH";
        }
        if (!c.moodGenres().isEmpty() && !repo.popular(scope,
                new SurpriseRepository.Constraints(List.of(), c.maxRuntime(), c.yearFrom(), c.yearTo(), c.exclude()), none, 1).isEmpty()) {
            return "MOOD";
        }
        return null;
    }

    /** F-09: "another one" passed over the film shown before; it counts as the caller's skip. */
    private void recordSkip(User me, Request r) {
        if (r.skipped() == null) {
            return;
        }
        if (!IMDB_ID.matcher(r.skipped()).matches()) {
            throw new BadRequestException("skipped must be an IMDb id");
        }
        skips.record(me.getId(), r.skipped(), SkipSource.SURPRISE);
    }

    /** Validates the quick constraints; anything out of range is a 400. */
    SurpriseRepository.Constraints constraints(Request r) {
        List<String> moodGenres = List.of();
        if (r.mood() != null && !r.mood().isBlank()) {
            if (r.mood().length() > 40) {
                throw new BadRequestException("mood is too long");
            }
            moodGenres = moods.getGenresForEmotion(r.mood().trim()).stream()
                    .map(g -> g.trim().toLowerCase(Locale.ROOT)).toList();
            if (moodGenres.isEmpty()) {
                throw new BadRequestException("Unknown mood");
            }
        }
        if (r.maxRuntime() != null && (r.maxRuntime() < 30 || r.maxRuntime() > 600)) {
            throw new BadRequestException("The longest runtime must be between 30 and 600 minutes");
        }
        int year = LocalDate.now(ZoneOffset.UTC).getYear();
        String era = r.era() == null ? "ANY" : r.era().toUpperCase(Locale.ROOT);
        Integer from = null;
        Integer to = null;
        switch (era) {
            case "ANY" -> {
            }
            case "NEW" -> from = year - 3;
            case "CLASSIC" -> to = year - 25;
            default -> throw new BadRequestException("era must be ANY, NEW or CLASSIC");
        }
        List<String> exclude = r.exclude() == null ? List.of() : r.exclude();
        if (exclude.size() > MAX_EXCLUDE) {
            throw new BadRequestException("exclude may contain at most " + MAX_EXCLUDE + " films");
        }
        if (exclude.stream().anyMatch(id -> id == null || !IMDB_ID.matcher(id).matches())) {
            throw new BadRequestException("exclude must hold IMDb ids");
        }
        return new SurpriseRepository.Constraints(moodGenres, r.maxRuntime(), from, to, exclude);
    }
}
