package vladyslav.stasyshyn.couple_movie.wrapped;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.taste.TasteRepository;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedReport.Card;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedReport.FilmRef;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedReport.Share;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * F-08: a person's own Wrapped, Couple Wrapped and Group Wrapped, computed on the server from existing tables; no AI
 * model is called. Only the person, the two mutually linked partners, or the group's members, can open one (404 for anyone else), so a shared link
 * stays private. The free plan gets the short version (intro, top genres and the share card); the other cards come
 * back locked, without data.
 *
 * <p>Caching: per instance, per couple or group, period, viewer and plan. A period that is over is kept 6 hours, a
 * running one 10 minutes, so a newly watched film shows up soon.</p>
 */
@Service
public class WrappedService {

    static final int TOP = 3;
    static final int MAX_WINNERS = 5;

    private final WrappedRepository repo;
    private final TasteRepository taste;
    private final EntitlementService entitlements;
    private final UserRepository users;
    private final WatchGroupRepository groups;
    private final WatchGroupMemberRepository members;
    private final boolean previewAnyPeriod;
    private final Cache<String, WrappedReport> past = Caffeine.newBuilder()
            .maximumSize(5_000).expireAfterWrite(Duration.ofHours(6)).build();
    private final Cache<String, WrappedReport> running = Caffeine.newBuilder()
            .maximumSize(5_000).expireAfterWrite(Duration.ofMinutes(10)).build();
    private final Cache<String, Map<String, List<String>>> moods = Caffeine.newBuilder()
            .maximumSize(1).expireAfterWrite(Duration.ofHours(6)).build();

    public WrappedService(WrappedRepository repo, TasteRepository taste, EntitlementService entitlements,
                          UserRepository users, WatchGroupRepository groups, WatchGroupMemberRepository members,
                          @Value("${app.wrapped.preview-any-period:false}") boolean previewAnyPeriod) {
        this.repo = repo;
        this.taste = taste;
        this.entitlements = entitlements;
        this.users = users;
        this.groups = groups;
        this.members = members;
        this.previewAnyPeriod = previewAnyPeriod;
    }

    /** The person's own Wrapped: every film they watched, alone, with their partner or with a group. */
    public WrappedReport personal(User principal, String year, String from, String to) {
        User me = users.findById(principal.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        String coupleKey = partnerOf(me).map(p -> CoupleMovie.buildCoupleKey(me.getId(), p.getId())).orElse(null);
        WrappedPeriod period = WrappedPeriod.resolve(year, from, to, today(), override(me));
        return report("ME", WrappedRepository.Subject.person(me.getId(), coupleKey), List.of(me), period,
                entitlements.personalWrapped(me), "SOLO", override(me));
    }

    /** The mutually linked partner. */
    private Optional<User> partnerOf(User me) {
        return me.getPartnerId() == null ? Optional.empty()
                : users.findById(me.getPartnerId()).filter(p -> me.getId().equals(p.getPartnerId()));
    }

    /** The couple's Wrapped; 404 NO_PARTNER without a mutually linked partner. */
    public WrappedReport couple(User principal, String year, String from, String to) {
        User me = users.findById(principal.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User partner = partnerOf(me)
                .orElseThrow(() -> new ResourceNotFoundException("NO_PARTNER", "Link a partner to see your Wrapped."));
        WrappedPeriod period = WrappedPeriod.resolve(year, from, to, today(), override(me));
        return report("COUPLE", WrappedRepository.Subject.couple(me.getId(), partner.getId()), List.of(me, partner),
                period, entitlements.coupleWrapped(me), "SOLO", override(me));
    }

    /** A group's Wrapped for one of its members; 404 for anyone else (the group's existence is not revealed). */
    public WrappedReport group(User principal, long groupId, String year, String from, String to) {
        members.findByGroupIdAndUserId(groupId, principal.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        WatchGroup group = groups.findById(groupId).orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        User me = users.findById(principal.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        List<User> people = new ArrayList<>();
        people.add(me);
        members.findByGroupId(groupId).stream().map(WatchGroupMember::getUserId).sorted()
                .filter(id -> !id.equals(me.getId())).forEach(id -> users.findById(id).ifPresent(people::add));
        WrappedPeriod period = WrappedPeriod.resolve(year, from, to, today(), override(me));
        return report("GROUP", WrappedRepository.Subject.group(groupId), people, period,
                entitlements.groupWrapped(group), "GROUP", override(me));
    }

    private boolean override(User user) {
        return previewAnyPeriod || user.getRole() == Role.ADMIN;
    }

    private WrappedReport report(String kind, WrappedRepository.Subject subject, List<User> people,
                                 WrappedPeriod period, boolean full, String unlockPlan, boolean override) {
        LocalDate today = today();
        List<Integer> years = availableYears(subject, today, override);
        List<WrappedReport.Member> memberViews = new ArrayList<>();
        for (int i = 0; i < people.size(); i++) {
            memberViews.add(new WrappedReport.Member(firstName(people.get(i)), i == 0));
        }
        WrappedReport.Period p = new WrappedReport.Period(period.from(), period.to(), period.year());
        if (!period.ready()) {
            return new WrappedReport("NOT_READY", kind, p, period.availableFrom(), years, memberViews, full,
                    unlockPlan, List.of());
        }
        String key = subject.key() + "|" + subject.coupleKey() + "|" + period.from() + "|" + period.to() + "|" + full + "|"
                + people.stream().map(User::getId).toList() + "|" + years;
        Cache<String, WrappedReport> cache = period.to().isBefore(today) ? past : running;
        return cache.get(key, k -> subject.userId() != null
                ? computePersonal(subject, memberViews, period, p, years, full, unlockPlan)
                : compute(kind, subject, people, memberViews, period, p, years, full, unlockPlan));
    }

    private List<Integer> availableYears(WrappedRepository.Subject subject, LocalDate today, boolean override) {
        int latest = WrappedPeriod.latestYear(today, override);
        Integer first = repo.firstYear(subject);
        int start = Math.max(WrappedPeriod.FIRST_YEAR, Math.max(first == null ? latest : first, latest - 9));
        List<Integer> out = new ArrayList<>();
        for (int y = latest; y >= start; y--) {
            out.add(y);
        }
        return out;
    }

    private WrappedReport compute(String kind, WrappedRepository.Subject subject, List<User> people,
                                  List<WrappedReport.Member> memberViews, WrappedPeriod period,
                                  WrappedReport.Period p, List<Integer> years, boolean full, String unlockPlan) {
        LocalDateTime from = period.from().atStartOfDay();
        LocalDateTime to = period.to().plusDays(1).atStartOfDay();
        List<Long> ids = people.stream().map(User::getId).toList();

        List<WrappedRepository.Film> films = repo.watchedFilms(subject, from, to);
        List<WrappedRepository.Match> matches = repo.matches(subject, from, to);
        int sessions = repo.sessions(subject, from, to);
        int nights = repo.nightsHeld(subject, from, to);
        List<WrappedRepository.Winner> winners = repo.voteWinners(subject, from, to);
        if (films.isEmpty() && matches.isEmpty() && nights == 0 && winners.isEmpty()) {
            return new WrappedReport("EMPTY", kind, p, null, years, memberViews, full, unlockPlan, List.of());
        }
        List<WrappedRepository.Rating> sealed = repo.sealedRatings(subject, ids, from, to);
        WrappedMath.Spread spread = WrappedMath.widestSpread(sealed);
        boolean fromSealed = spread != null;
        List<WrappedRepository.Rating> open = repo.openRatings(subject, ids, from, to);
        if (spread == null) {
            spread = WrappedMath.widestSpread(open);
        }
        WrappedReport.Compatibility compat = WrappedMath.compatibility(
                repo.scores(subject, period.from(), period.to().plusDays(1)));

        Totals t = totals(films, period);
        int matchCount = matches.stream().mapToInt(WrappedRepository.Match::times).sum();
        WrappedRepository.Match best = matches.isEmpty() ? null : matches.get(0);
        List<String> labels = WrappedMath.labels(t.stats(films.size(), matchCount, nights, winners.size(),
                compat == null ? null : compat.last(), spread == null ? null : spread.gap(),
                "GROUP".equals(kind)));

        List<Card> cards = new ArrayList<>();
        addFilmCards(cards, films, t, full);
        add(cards, "BEST_MATCH", full, best == null ? null : new WrappedReport.BestMatch(
                new FilmRef(best.imdbId(), best.title(), best.poster(), best.year()), best.times(), matchCount, sessions));
        add(cards, "DISAGREEMENT", full, spread == null ? null : disagreement(spread, ids, fromSealed));
        add(cards, "COMPATIBILITY", full, compat);
        add(cards, "VOTES", full, winners.isEmpty() ? null : new WrappedReport.Votes(winners.size(),
                winners.stream().skip(Math.max(0, winners.size() - MAX_WINNERS))
                        .map(w -> new FilmRef(w.imdbId(), w.title(), w.poster(), w.year())).toList()));
        add(cards, "NIGHTS", full, nights == 0 ? null : new WrappedReport.Nights(nights));
        add(cards, "LONGEST_NIGHT", full, WrappedMath.longestNight(films));
        add(cards, "CRITIC", full, WrappedMath.critic(open, ids));
        add(cards, "LABELS", full, new WrappedReport.Labels(labels));
        cards.add(new Card("SUMMARY", false, new WrappedReport.Summary(films.size(), t.minutes(), t.topGenre(),
                full && best != null ? new FilmRef(best.imdbId(), best.title(), best.poster(), best.year()) : null,
                full ? labels.get(0) : null)));
        return new WrappedReport("READY", kind, p, null, years, memberViews, full, unlockPlan, cards);
    }

    private WrappedReport computePersonal(WrappedRepository.Subject subject, List<WrappedReport.Member> memberViews,
                                          WrappedPeriod period, WrappedReport.Period p, List<Integer> years,
                                          boolean full, String unlockPlan) {
        List<WrappedRepository.Film> films = repo.watchedFilms(subject, period.from().atStartOfDay(),
                period.to().plusDays(1).atStartOfDay());
        if (films.isEmpty()) {
            return new WrappedReport("EMPTY", "ME", p, null, years, memberViews, full, unlockPlan, List.of());
        }
        List<String> ids = films.stream().map(WrappedRepository.Film::imdbId).toList();
        Map<String, Double> ratings = new HashMap<>();
        repo.ownRatings(subject, ids).forEach(r -> ratings.put(r.imdbId(), r.rating()));
        Totals t = totals(films, period);
        List<String> labels = WrappedMath.labels(t.stats(films.size(), 0, 0, 0, null, null, false));
        WrappedReport.FavoriteFilm favorite = WrappedMath.favorite(films, ratings);

        List<Card> cards = new ArrayList<>();
        addFilmCards(cards, films, t, full);
        add(cards, "FAVORITE_FILM", full, favorite);
        add(cards, "PEOPLE", full, WrappedMath.people(repo.credits(ids)));
        add(cards, "BUSIEST_MONTH", full, WrappedMath.busiestMonth(films));
        add(cards, "LONGEST_NIGHT", full, WrappedMath.longestNight(films));
        add(cards, "OWN_RATING", full, WrappedMath.ownRating(ratings.values()));
        add(cards, "LABELS", full, new WrappedReport.Labels(labels));
        cards.add(new Card("SUMMARY", false, new WrappedReport.Summary(films.size(), t.minutes(), t.topGenre(),
                full && favorite != null ? favorite.film() : null, full ? labels.get(0) : null)));
        return new WrappedReport("READY", "ME", p, null, years, memberViews, full, unlockPlan, cards);
    }

    /** What every kind of Wrapped counts over its films. */
    private record Totals(int minutes, int timed, int genreCount, int recentShare, List<Share> genres,
                          List<Share> decades, List<Share> moods) {
        String topGenre() {
            return genres.isEmpty() ? null : genres.get(0).key();
        }

        WrappedMath.Stats stats(int films, int matches, int nights, int votes, Integer lastScore, Double gap, boolean group) {
            return new WrappedMath.Stats(films, minutes, genreCount, genres.isEmpty() ? 0 : genres.get(0).percent(),
                    decades.isEmpty() ? null : decades.get(0).key(), recentShare, matches, nights, votes, lastScore,
                    gap, group);
        }
    }

    private Totals totals(List<WrappedRepository.Film> films, WrappedPeriod period) {
        int minutes = 0;
        int timed = 0;
        Set<String> genres = new HashSet<>();
        int recent = 0;
        int endYear = period.to().getYear();
        for (WrappedRepository.Film f : films) {
            Integer m = WrappedMath.minutes(f.runtime());
            if (m != null) {
                minutes += m;
                timed++;
            }
            genres.addAll(WrappedMath.genres(f));
            String y = f.year();
            if (y != null && y.length() >= 4 && y.substring(0, 4).chars().allMatch(Character::isDigit)
                    && Integer.parseInt(y.substring(0, 4)) >= endYear - 1) {
                recent++;
            }
        }
        return new Totals(minutes, timed, genres.size(),
                films.isEmpty() ? 0 : (int) Math.round(recent * 100.0 / films.size()),
                WrappedMath.topGenres(films, TOP), WrappedMath.topDecades(films, TOP),
                WrappedMath.topMoods(films, moods.get("m", k -> taste.moods()), TOP));
    }

    /** The first cards of every kind: the numbers, genres, moods and decades. */
    private static void addFilmCards(List<Card> cards, List<WrappedRepository.Film> films, Totals t, boolean full) {
        FilmRef first = films.isEmpty() ? null : ref(films.get(0));
        FilmRef last = films.isEmpty() ? null : ref(films.get(films.size() - 1));
        cards.add(new Card("INTRO", false, new WrappedReport.Intro(films.size(), t.minutes(), t.timed(), first, last)));
        if (!t.genres().isEmpty()) {
            cards.add(new Card("TOP_GENRES", false, new WrappedReport.Ranked(t.genres())));
        }
        add(cards, "MOODS", full, t.moods().isEmpty() ? null : new WrappedReport.Ranked(t.moods()));
        add(cards, "DECADES", full, t.decades().isEmpty() ? null : new WrappedReport.Ranked(t.decades()));
    }

    /** A card with data; a locked one without (and none at all when there is nothing to show). */
    private static void add(List<Card> cards, String type, boolean full, Object data) {
        if (data != null) {
            cards.add(new Card(type, !full, full ? data : null));
        }
    }

    private static WrappedReport.Disagreement disagreement(WrappedMath.Spread s, List<Long> ids, boolean sealed) {
        List<WrappedReport.MemberRating> ratings = new ArrayList<>();
        s.ratings().forEach((user, rating) -> {
            int index = ids.indexOf(user);
            if (index >= 0) {
                ratings.add(new WrappedReport.MemberRating(index, rating));
            }
        });
        ratings.sort((a, b) -> Integer.compare(a.member(), b.member()));
        return new WrappedReport.Disagreement(new FilmRef(s.imdbId(), s.title(), s.poster(), s.year()), ratings,
                s.gap(), sealed);
    }

    private static FilmRef ref(WrappedRepository.Film f) {
        return new FilmRef(f.imdbId(), f.title(), f.poster(), f.year());
    }

    /** Only a first name ever leaves the server here; null without one (the app then says "your partner"). */
    static String firstName(User u) {
        String n = u.getFirstName();
        return n == null || n.isBlank() ? null : n.trim();
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }
}
