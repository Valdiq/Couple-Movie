package vladyslav.stasyshyn.couple_movie.taste;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Service;
import vladyslav.stasyshyn.couple_movie.entity.CoupleMovie;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * F-06: compatibility score and taste insights for a couple or a group, computed on the server from ratings,
 * favourites and the stored catalogue vectors. No AI model is called.
 *
 * <p>Caching: results are kept in memory under a key that contains a hash of every signal the result is built from
 * (who, which film, which rating), the week and the plan. Any new rating, favourite or removal changes the hash, so
 * the next request recomputes; nothing has to be evicted by hand and it stays correct across instances.</p>
 */
@Service
public class TasteService {

    static final int HISTORY_DAYS = 30;

    private final TasteRepository repo;
    private final EntitlementService entitlements;
    private final UserRepository users;
    private final WatchGroupRepository groups;
    private final WatchGroupMemberRepository members;
    private final Cache<String, TasteReport> cache = Caffeine.newBuilder()
            .maximumSize(5_000).expireAfterWrite(Duration.ofHours(6)).build();
    private final Cache<String, Reference> reference = Caffeine.newBuilder()
            .maximumSize(1).expireAfterWrite(Duration.ofHours(6)).build();

    /** The catalogue centroid and the mood map, both slow-changing. */
    private record Reference(float[] centroid, Map<String, List<String>> moods) {
    }

    public TasteService(TasteRepository repo, EntitlementService entitlements, UserRepository users,
                        WatchGroupRepository groups, WatchGroupMemberRepository members) {
        this.repo = repo;
        this.entitlements = entitlements;
        this.users = users;
        this.groups = groups;
        this.members = members;
    }

    /** The person's own taste, from the films they saved. Cheap (two small queries), so it is computed every time. */
    public TasteProfile profile(User me) {
        List<Long> ids = List.of(me.getId());
        Map<String, TasteMath.Signal> films = TasteRepository.byPerson(ids, repo.signals(ids, null, null)).get(me.getId());
        boolean unlocked = entitlements.tasteProfile(me);
        if (films.size() < TasteMath.MIN_FILMS) {
            return new TasteProfile("COLD_START", films.size(), TasteMath.MIN_FILMS, unlocked, "SOLO", null, null);
        }
        TasteProfile.Full full = TasteMath.profile(films, repo.savedAt(me.getId()));
        return new TasteProfile("READY", films.size(), TasteMath.MIN_FILMS, unlocked, "SOLO", unlocked ? full : null,
                unlocked ? null : new TasteProfile.Preview(full.decades().isEmpty() ? null : full.decades().get(0).key(),
                        full.directors().size(), full.actors().size(), full.changes().size()));
    }

    /** The couple's report; 404 NO_PARTNER without a mutually linked partner. */
    public TasteReport couple(User principal) {
        User me = users.findById(principal.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User partner = me.getPartnerId() == null ? null : users.findById(me.getPartnerId())
                .filter(p -> me.getId().equals(p.getPartnerId())).orElse(null);
        if (partner == null) {
            throw new ResourceNotFoundException("NO_PARTNER", "Link a partner to see your compatibility.");
        }
        String coupleKey = CoupleMovie.buildCoupleKey(me.getId(), partner.getId());
        Subject subject = new Subject("c:" + coupleKey, coupleKey, null, Math.min(me.getId(), partner.getId()),
                Math.max(me.getId(), partner.getId()), "DUO");
        return report(subject, me.getId(), List.of(me, partner), entitlements.coupleInsights(me));
    }

    /** A group's report for one of its members; 404 for anyone else (the group's existence is not revealed). */
    public TasteReport group(User principal, long groupId) {
        members.findByGroupIdAndUserId(groupId, principal.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        WatchGroup group = groups.findById(groupId).orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        List<Long> ids = new ArrayList<>();
        ids.add(principal.getId());
        members.findByGroupId(groupId).stream().map(WatchGroupMember::getUserId).sorted()
                .filter(id -> !id.equals(principal.getId())).forEach(ids::add);
        // One query for all members (was one per member), kept in the viewer-first order.
        Map<Long, User> byId = new HashMap<>();
        users.findAllById(ids).forEach(u -> byId.put(u.getId(), u));
        List<User> people = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        Subject subject = new Subject("g:" + groupId, null, groupId, null, null, "GROUP");
        return report(subject, principal.getId(), people, entitlements.groupInsights(group));
    }

    private record Subject(String key, String coupleKey, Long groupId, Long userLow, Long userHigh, String plan) {
    }

    private TasteReport report(Subject subject, long viewer, List<User> people, boolean unlocked) {
        List<Long> ids = people.stream().map(User::getId).toList();
        List<TasteRepository.Row> rows = repo.signals(ids, subject.coupleKey(), subject.groupId());
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String key = subject.key() + "|" + viewer + "|" + ids + "|" + unlocked + "|"
                + today.get(IsoFields.WEEK_BASED_YEAR) + "-" + today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) + "|"
                + fingerprint(rows);
        return cache.get(key, k -> compute(subject, viewer, people, rows, unlocked, today));
    }

    private TasteReport compute(Subject subject, long viewer, List<User> users, List<TasteRepository.Row> rows,
                                boolean unlocked, LocalDate today) {
        List<Long> ids = users.stream().map(User::getId).toList();
        Map<Long, Map<String, TasteMath.Signal>> films = TasteRepository.byPerson(ids, rows);
        Reference ref = reference.get("ref", k -> new Reference(repo.catalogueCentroid(), repo.moods()));
        List<TasteMath.Person> people = new ArrayList<>();
        List<float[]> raw = new ArrayList<>();
        for (User u : users) {
            Map<String, TasteMath.Signal> mine = films.get(u.getId());
            float[] v = repo.averageVector(mine.values().stream().filter(s -> s.preference() > 0)
                    .map(s -> s.film().imdbId()).toList());
            if (v != null) {
                raw.add(v);
            }
            people.add(new TasteMath.Person(u.getId(), name(u), mine, centre(v, ref.centroid())));
        }
        List<TasteReport.Member> memberViews = people.stream().map(p -> new TasteReport.Member(p.userId(), p.name(),
                p.films().size(), p.ready(), p.userId() == viewer)).toList();
        List<TasteMath.Person> ready = people.stream().filter(TasteMath.Person::ready).toList();
        boolean couple = subject.groupId() == null;
        if (ready.size() < 2) {
            return new TasteReport("COLD_START", null, null, memberViews, TasteMath.MIN_FILMS, List.of(),
                    repo.history(subject.key(), HISTORY_DAYS), unlocked, subject.plan(), null, null);
        }
        int score = couple ? TasteMath.pair(people.get(0), people.get(1)).score() : TasteMath.groupScore(people);
        repo.recordScore(subject.key(), today, score, subject.userLow(), subject.userHigh(), subject.groupId());
        List<TasteRepository.Point> history = repo.history(subject.key(), HISTORY_DAYS);
        Integer change = history.stream().filter(p -> !p.day().isAfter(today.minusDays(7)))
                .reduce((a, b) -> b).map(p -> score - p.score()).orElse(null);
        List<TasteMath.Reason> reasons = TasteMath.reasons(ready);

        List<Map<String, Double>> genreWeights = people.stream().map(TasteMath::genreWeights).toList();
        List<TasteMath.Share> genres = TasteMath.shares(genreWeights, 8);
        List<TasteMath.Bridge> bridges = TasteMath.bridges(people, couple ? 3 : 2, 6);
        List<TasteMath.PersonOverlap> overlaps = TasteMath.people(people, 6);
        if (!unlocked) {
            int shared = (int) genres.stream().filter(s -> s.percents().stream().allMatch(p -> p >= 10)).count();
            return new TasteReport("READY", score, change, memberViews, TasteMath.MIN_FILMS, reasons, history,
                    false, subject.plan(), null, new TasteReport.Teaser(shared, bridges.size(), overlaps.size()));
        }
        List<TasteMath.Share> decades = TasteMath.shares(people.stream().map(TasteMath::decadeWeights).toList(), 6);
        List<TasteMath.Share> moods = TasteMath.shares(genreWeights.stream()
                .map(g -> TasteMath.moodWeights(g, ref.moods())).toList(), 6);
        Set<String> seen = new LinkedHashSet<>();
        films.values().forEach(m -> seen.addAll(m.keySet()));
        String topGenre = reasons.stream().map(TasteMath.Reason::genre).filter(g -> g != null).findFirst()
                .orElse(genres.isEmpty() ? null : genres.get(0).key());
        TasteReport.Pick pick = repo.matchOfTheWeek(average(raw), topGenre, seen,
                        subject.key() + ":" + today.get(IsoFields.WEEK_BASED_YEAR) + "-"
                                + today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
                .map(f -> new TasteReport.Pick(f.imdbId(), f.title(), f.poster(), f.year(), f.genres())).orElse(null);
        return new TasteReport("READY", score, change, memberViews, TasteMath.MIN_FILMS, reasons, history, true,
                subject.plan(), new TasteReport.Insights(genres, decades, moods, bridges, overlaps, pick), null);
    }

    /**
     * F-14: each person's taste from the same signals as the score (favourites, ratings on the shared or group list),
     * with the plain (not centred) average catalogue vector of the films they like, or null without vectors. The
     * people keep the given order.
     */
    public List<TasteMath.Person> profiles(List<User> people, String coupleKey, Long groupId) {
        List<Long> ids = people.stream().map(User::getId).toList();
        Map<Long, Map<String, TasteMath.Signal>> films = TasteRepository.byPerson(ids, repo.signals(ids, coupleKey, groupId));
        return people.stream().map(u -> {
            Map<String, TasteMath.Signal> mine = films.get(u.getId());
            float[] v = repo.averageVector(mine.values().stream().filter(s -> s.preference() > 0)
                    .map(s -> s.film().imdbId()).toList());
            return new TasteMath.Person(u.getId(), name(u), mine, v);
        }).toList();
    }

    public static String name(User u) {
        if (u.getFirstName() != null && !u.getFirstName().isBlank()) {
            return u.getFirstName();
        }
        return u.getDisplayUsername() != null ? u.getDisplayUsername() : "?";
    }

    static float[] centre(float[] v, float[] centroid) {
        if (v == null || centroid == null || v.length != centroid.length) {
            return v;
        }
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = v[i] - centroid[i];
        }
        return out;
    }

    public static float[] average(List<float[]> vectors) {
        if (vectors.isEmpty()) {
            return null;
        }
        float[] out = new float[vectors.get(0).length];
        for (float[] v : vectors) {
            for (int i = 0; i < out.length && i < v.length; i++) {
                out[i] += v[i] / vectors.size();
            }
        }
        return out;
    }

    static String fingerprint(List<TasteRepository.Row> rows) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (TasteRepository.Row r : rows) {
                md.update((r.userId() + "/" + r.film().imdbId() + "/" + r.rating() + ";")
                        .getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
