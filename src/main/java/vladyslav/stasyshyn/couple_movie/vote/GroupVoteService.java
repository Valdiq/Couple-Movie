package vladyslav.stasyshyn.couple_movie.vote;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroupMember;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ForbiddenException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.limits.EntitlementService;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;
import vladyslav.stasyshyn.couple_movie.taste.TasteMath;
import vladyslav.stasyshyn.couple_movie.taste.TasteRepository;
import vladyslav.stasyshyn.couple_movie.taste.TasteService;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteRepository.Ballot;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteRepository.Candidate;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteRepository.Film;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteRepository.Vote;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * F-11: group voting night. A member of a group whose host has the Group plan starts a vote on 3 to 8 films with a
 * deadline (2 h by default, 30 min to 48 h). Every member ranks the films in secret; when the last member has voted, or
 * at the deadline, an instant-runoff count ({@link RankedChoice}) picks the winner and the result shows round by round.
 *
 * <p>Secrecy: a ballot is only ever returned to its author; before the close nobody sees any count, only who has
 * voted; after it the result shows per-round totals, never who ranked what. Everything is 404 for non-members. One
 * open vote per group; the vote row is locked while a ballot is added, so the close happens exactly once.
 */
@Service
public class GroupVoteService {

    private static final Logger log = LoggerFactory.getLogger(GroupVoteService.class);
    static final int MIN_CANDIDATES = 3;
    static final int MAX_CANDIDATES = 8;
    static final int DEFAULT_MINUTES = 120;
    static final int MIN_MINUTES = 30;
    static final int MAX_MINUTES = 48 * 60;
    static final Duration REMIND_BEFORE = Duration.ofMinutes(30);
    static final int RECENT = 5;
    static final Set<String> SOURCES = Set.of("LIST", "MATCH", "SURPRISE", "SEARCH");
    private static final Pattern IMDB_ID = Pattern.compile("tt\\d{1,10}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final GroupVoteRepository repo;
    private final EntitlementService entitlements;
    private final UserRepository users;
    private final WatchGroupRepository groups;
    private final WatchGroupMemberRepository members;
    private final TasteService taste;
    private final PushNotifier push;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    public GroupVoteService(GroupVoteRepository repo, EntitlementService entitlements, UserRepository users,
                            WatchGroupRepository groups, WatchGroupMemberRepository members, TasteService taste,
                            PushNotifier push, ApplicationEventPublisher events, TransactionTemplate tx) {
        this.repo = repo;
        this.entitlements = entitlements;
        this.users = users;
        this.groups = groups;
        this.members = members;
        this.taste = taste;
        this.push = push;
        this.events = events;
        this.tx = tx;
    }

    // ------------------------------------------------------------------ API shapes

    /** @param entitled whether this group can start votes (the host's Group plan); members can always finish one */
    public record View(boolean entitled, String unlockPlan, VoteView open, List<VoteView> recent) {
    }

    /**
     * @param status    OPEN, CLOSED or CANCELLED
     * @param outcome   ALL_VOTED or DEADLINE once closed
     * @param myRanking the viewer's own ballot, empty when they have not voted; nobody else's is ever returned
     * @param result    null until the vote closes
     */
    public record VoteView(long id, long groupId, String status, String outcome, String startedBy, boolean startedByMe,
                           boolean canCancel, LocalDateTime createdAt, LocalDateTime deadlineAt,
                           LocalDateTime closedAt, List<CandidateView> candidates, List<Voter> voters,
                           List<String> myRanking, ResultView result) {
    }

    /** {@code tasteFit} is the group taste fit in percent, shown with the result (null while open). */
    public record CandidateView(String imdbId, String title, String poster, String year, String source,
                                Integer tasteFit) {
    }

    public record Voter(long userId, String name, boolean me, boolean voted) {
    }

    /** {@code seed} is the draw seed, recorded so anyone can repeat the count. {@code winner} null: nobody voted. */
    public record ResultView(String winner, int ballots, long seed, List<RoundView> rounds) {
    }

    public record RoundView(int number, List<Tally> tallies, int continuing, int exhausted, int needed, String winner,
                            String eliminated, List<String> tied, String tieBreak) {
    }

    public record Tally(String imdbId, int votes) {
    }

    public record CandidateInput(String imdbId, String source) {
    }

    /** {@code deadlineMinutes} defaults to 120; 30 to 2,880. */
    public record StartRequest(List<CandidateInput> candidates, Integer deadlineMinutes) {
    }

    /** First choice first; ranking only some of the candidates is allowed (the rest are never counted). */
    public record BallotRequest(List<String> ranking) {
    }

    /**
     * Published when a vote closes with a winner, inside the closing transaction. F-12 (movie-night planner) listens
     * to this (for example with {@code @TransactionalEventListener}) to offer planning the night.
     */
    public record GroupVoteDecided(long voteId, long groupId, String imdbId, String title) {
    }

    // ------------------------------------------------------------------ reads

    @Transactional
    public View group(User principal, long groupId) {
        WatchGroup group = memberGroup(principal.getId(), groupId);
        List<Vote> votes = repo.forGroup(groupId, RECENT + 1).stream().map(this::closeIfOverdue).toList();
        List<VoteView> views = views(votes, principal.getId(), group);
        VoteView open = views.stream().filter(v -> "OPEN".equals(v.status())).findFirst().orElse(null);
        List<VoteView> recent = views.stream().filter(v -> !"OPEN".equals(v.status())).limit(RECENT).toList();
        return new View(entitlements.groupVoting(group), "GROUP", open, recent);
    }

    @Transactional
    public VoteView get(User principal, long voteId) {
        Vote vote = repo.find(voteId).orElseThrow(GroupVoteService::notFound);
        WatchGroup group = memberGroup(principal.getId(), vote.groupId());
        return views(List.of(closeIfOverdue(vote)), principal.getId(), group).get(0);
    }

    // ------------------------------------------------------------------ writes

    @Transactional
    public VoteView start(User principal, long groupId, StartRequest request) {
        WatchGroup group = memberGroup(principal.getId(), groupId);
        List<CandidateInput> picks = candidates(request);
        int minutes = deadline(request);
        if (!entitlements.groupVoting(group)) {
            throw new ForbiddenException("PLAN_REQUIRED", "Voting nights come with the host's Group plan.");
        }
        Map<String, Film> films = repo.films(picks.stream().map(CandidateInput::imdbId).toList(), groupId);
        for (CandidateInput pick : picks) {
            if (!films.containsKey(pick.imdbId())) {
                throw new BadRequestException("UNKNOWN_FILM", "One of the films could not be found.");
            }
        }
        // An open vote past its deadline is counted now, so it does not block the new one.
        repo.forGroup(groupId, 1).stream().filter(Vote::open).forEach(this::closeIfOverdue);
        User me = users.findById(principal.getId()).orElseThrow(GroupVoteService::notFound);
        LocalDateTime now = now();
        LocalDateTime deadline = now.plusMinutes(minutes);
        long id;
        try {
            id = repo.insert(groupId, me.getId(), now, deadline, deadline.minus(REMIND_BEFORE), RANDOM.nextLong());
        } catch (DuplicateKeyException e) {
            throw new ConflictException("VOTE_OPEN", "This group already has an open vote.");
        }
        for (int i = 0; i < picks.size(); i++) {
            repo.insertCandidate(id, i, films.get(picks.get(i).imdbId()), picks.get(i).source());
        }
        Map<String, String> params = Map.of("name", TasteService.name(me), "group", nullToEmpty(group.getName()));
        for (Long member : memberIds(groupId)) {
            if (!member.equals(me.getId())) {
                push.notify(member, PushCategory.GROUP_VOTE_STARTED, params, path(id), "vote-" + id);
            }
        }
        return views(List.of(repo.find(id).orElseThrow()), me.getId(), group).get(0);
    }

    /** A ballot after the deadline counts the vote and answers 409; the count must still be saved. */
    @Transactional(noRollbackFor = ConflictException.class)
    public VoteView ballot(User principal, long voteId, BallotRequest request) {
        Vote vote = repo.lock(voteId).orElseThrow(GroupVoteService::notFound);
        WatchGroup group = memberGroup(principal.getId(), vote.groupId());
        List<String> candidates = repo.candidates(List.of(voteId)).stream().map(Candidate::imdbId).toList();
        List<String> ranking = ranking(request, candidates);
        LocalDateTime now = now();
        if (vote.open() && !vote.deadlineAt().isAfter(now)) {
            close(vote, "DEADLINE");
            vote = repo.find(voteId).orElseThrow();
        }
        if (!vote.open()) {
            throw new ConflictException("VOTE_CLOSED", "This vote is closed.");
        }
        repo.upsertBallot(voteId, principal.getId(), ranking, now);
        Set<Long> voted = repo.ballots(List.of(voteId)).stream().map(Ballot::userId).collect(Collectors.toSet());
        if (voted.containsAll(memberIds(vote.groupId()))) {
            close(vote, "ALL_VOTED");
            vote = repo.find(voteId).orElseThrow();
        }
        return views(List.of(vote), principal.getId(), group).get(0);
    }

    /** The starter or the host ends an open vote without a result (frees the group for a new one). */
    @Transactional
    public VoteView cancel(User principal, long voteId) {
        Vote vote = repo.lock(voteId).orElseThrow(GroupVoteService::notFound);
        WatchGroup group = memberGroup(principal.getId(), vote.groupId());
        if (!canCancel(vote, group, principal.getId())) {
            throw new ForbiddenException("NOT_ALLOWED", "Only who started the vote or the host can cancel it.");
        }
        if (!vote.open()) {
            throw new ConflictException("VOTE_CLOSED", "This vote is closed.");
        }
        repo.close(voteId, now(), "CANCELLED", null);
        return views(List.of(repo.find(voteId).orElseThrow()), principal.getId(), group).get(0);
    }

    // ------------------------------------------------------------------ jobs

    /** Counts votes past their deadline and sends the 30-minute reminders (each vote on its own; run by DueWork). */
    public void runDueWork() {
        int closed = 0;
        for (Long id : repo.overdue(now(), 200)) {
            Boolean done = tx.execute(status -> repo.lockOpen(id).map(v -> close(v, "DEADLINE")).orElse(false));
            if (Boolean.TRUE.equals(done)) {
                closed++;
            }
        }
        if (closed > 0) {
            log.info("Counted {} group vote(s) at their deadline", closed);
        }
        tx.executeWithoutResult(status -> sendReminders());
    }

    /** The earliest open deadline or unsent reminder. */
    public Optional<Instant> nextDue() {
        return repo.nextDue(now()).map(t -> t.toInstant(ZoneOffset.UTC));
    }

    void sendReminders() {
        List<Vote> due = repo.claimReminders(now(), 200);
        if (due.isEmpty()) {
            return;
        }
        Map<Long, Set<Long>> voted = repo.ballots(due.stream().map(Vote::id).toList()).stream()
                .collect(Collectors.groupingBy(Ballot::voteId, Collectors.mapping(Ballot::userId, Collectors.toSet())));
        for (Vote vote : due) {
            String groupName = groups.findById(vote.groupId()).map(WatchGroup::getName).orElse("");
            for (Long member : memberIds(vote.groupId())) {
                if (!voted.getOrDefault(vote.id(), Set.of()).contains(member)) {
                    push.notify(member, PushCategory.GROUP_VOTE_REMINDER, Map.of("group", nullToEmpty(groupName)),
                            path(vote.id()), "vote-" + vote.id());
                }
            }
        }
    }

    // ------------------------------------------------------------------ internals

    private Vote closeIfOverdue(Vote vote) {
        if (!vote.open() || vote.deadlineAt().isAfter(now())) {
            return vote;
        }
        repo.lockOpen(vote.id()).ifPresent(locked -> close(locked, "DEADLINE"));
        return repo.find(vote.id()).orElse(vote);
    }

    /**
     * Counts the ballots of the current members, stores the taste fits and the winner, tells everyone and publishes
     * {@link GroupVoteDecided}. The caller holds the row lock; false when the vote was closed already.
     */
    private boolean close(Vote vote, String outcome) {
        List<Long> memberIds = memberIds(vote.groupId());
        // Only people still in the group count; removing the others' ballots keeps every later recount identical.
        repo.deleteBallotsExcept(vote.id(), memberIds);
        List<Candidate> candidates = repo.candidates(List.of(vote.id()));
        Map<String, Double> fits = tasteFits(memberIds, vote.groupId(), candidates);
        fits.forEach((imdbId, fit) -> repo.setTasteFit(vote.id(), imdbId, fit));
        RankedChoice.Result result = count(vote, candidates, fits);
        if (!repo.close(vote.id(), now(), outcome, result.winner())) {
            return false;
        }
        String title = candidates.stream().filter(c -> c.imdbId().equals(result.winner())).map(Candidate::title)
                .findFirst().orElse("");
        for (Long member : memberIds) {
            push.notify(member, PushCategory.GROUP_VOTE_RESULT, Map.of("title", title), path(vote.id()),
                    "vote-" + vote.id());
        }
        if (result.winner() != null) {
            events.publishEvent(new GroupVoteDecided(vote.id(), vote.groupId(), result.winner(), title));
        }
        return true;
    }

    private RankedChoice.Result count(Vote vote, List<Candidate> candidates, Map<String, Double> fits) {
        List<List<String>> ballots = repo.ballots(List.of(vote.id())).stream().map(Ballot::ranking).toList();
        return RankedChoice.count(candidates.stream().map(Candidate::imdbId).toList(), ballots, fits, vote.seed());
    }

    /**
     * Group taste fit (F-06 signals): for each member, the share of their liked-genre weight that the film's genres
     * carry, averaged over the members, 0 to 1 in four decimals. Stored at close, so the count stays repeatable.
     */
    Map<String, Double> tasteFits(List<Long> memberIds, long groupId, List<Candidate> candidates) {
        Map<String, Double> out = new HashMap<>();
        List<TasteMath.Person> people;
        try {
            people = taste.profiles(users.findAllById(memberIds), null, groupId);
        } catch (RuntimeException e) {
            log.warn("Taste fits for a group vote failed, the draw decides ties: {}", e.toString());
            people = List.of();
        }
        List<Map<String, Double>> weights = people.stream().map(TasteMath::genreWeights).toList();
        for (Candidate c : candidates) {
            List<String> genres = TasteRepository.split(c.genre(), 6);
            double sum = 0;
            for (Map<String, Double> w : weights) {
                double total = w.values().stream().mapToDouble(Double::doubleValue).sum();
                if (total > 0) {
                    sum += genres.stream().mapToDouble(g -> w.getOrDefault(g, 0.0)).sum() / total;
                }
            }
            double fit = weights.isEmpty() ? 0 : Math.min(1, sum / weights.size());
            out.put(c.imdbId(), Math.round(fit * 10_000) / 10_000.0);
        }
        return out;
    }

    private List<VoteView> views(List<Vote> votes, long viewer, WatchGroup group) {
        List<Long> ids = votes.stream().map(Vote::id).toList();
        Map<Long, List<Candidate>> candidates = repo.candidates(ids).stream()
                .collect(Collectors.groupingBy(Candidate::voteId));
        Map<Long, List<Ballot>> ballots = repo.ballots(ids).stream().collect(Collectors.groupingBy(Ballot::voteId));
        List<Long> memberIds = memberIds(group.getId());
        Map<Long, String> names = new HashMap<>();
        users.findAllById(memberIds).forEach(u -> names.put(u.getId(), TasteService.name(u)));
        List<VoteView> out = new ArrayList<>(votes.size());
        for (Vote vote : votes) {
            List<Candidate> cs = candidates.getOrDefault(vote.id(), List.of());
            List<Ballot> bs = ballots.getOrDefault(vote.id(), List.of());
            Set<Long> voted = bs.stream().map(Ballot::userId).collect(Collectors.toSet());
            // The rule of the feature: only the viewer's own ballot, never anyone else's.
            List<String> mine = bs.stream().filter(b -> b.userId() == viewer).findFirst().map(Ballot::ranking)
                    .orElse(List.of());
            List<Voter> voters = memberIds.stream()
                    .map(id -> new Voter(id, names.getOrDefault(id, ""), id == viewer, voted.contains(id))).toList();
            boolean closed = !vote.open();
            boolean cancelled = "CANCELLED".equals(vote.outcome());
            ResultView result = null;
            if (closed && !cancelled) {
                Map<String, Double> fits = new HashMap<>();
                cs.forEach(c -> fits.put(c.imdbId(), c.tasteFit() == null ? 0.0 : c.tasteFit()));
                result = result(vote, count(vote, cs, fits));
            }
            List<CandidateView> candidateViews = cs.stream().map(c -> new CandidateView(c.imdbId(), c.title(),
                    c.poster(), c.year(), c.source(),
                    closed && c.tasteFit() != null ? (int) Math.round(c.tasteFit() * 100) : null)).toList();
            String starter = vote.startedBy() == null ? "" : names.computeIfAbsent(vote.startedBy(),
                    k -> users.findById(k).map(TasteService::name).orElse(""));
            out.add(new VoteView(vote.id(), vote.groupId(), cancelled ? "CANCELLED" : closed ? "CLOSED" : "OPEN",
                    cancelled ? null : vote.outcome(), starter, vote.startedBy() != null && vote.startedBy() == viewer,
                    vote.open() && canCancel(vote, group, viewer), vote.createdAt(), vote.deadlineAt(),
                    vote.closedAt(), candidateViews, voters, mine, result));
        }
        return out;
    }

    /** The rounds are recounted from the ballots, fits and seed stored at the close, so they match the winner. */
    private static ResultView result(Vote vote, RankedChoice.Result counted) {
        List<RoundView> rounds = counted.rounds().stream().map(r -> new RoundView(r.number(),
                r.tallies().entrySet().stream().map(e -> new Tally(e.getKey(), e.getValue())).toList(),
                r.continuing(), r.exhausted(), r.needed(), r.winner(), r.eliminated(), r.tied(),
                r.tieBreak() == null ? null : r.tieBreak().name())).toList();
        return new ResultView(vote.winner(), counted.ballots(), vote.seed(), rounds);
    }

    private static boolean canCancel(Vote vote, WatchGroup group, long userId) {
        return (vote.startedBy() != null && vote.startedBy() == userId) || group.getOwnerId().equals(userId);
    }

    private List<Long> memberIds(long groupId) {
        return members.findByGroupId(groupId).stream().map(WatchGroupMember::getUserId).sorted().toList();
    }

    /** 404 for anyone who is not a member: the group's (and the vote's) existence is not revealed. */
    private WatchGroup memberGroup(long userId, long groupId) {
        members.findByGroupIdAndUserId(groupId, userId).orElseThrow(GroupVoteService::notFound);
        return groups.findById(groupId).orElseThrow(GroupVoteService::notFound);
    }

    static List<CandidateInput> candidates(StartRequest request) {
        if (request == null || request.candidates() == null
                || request.candidates().size() < MIN_CANDIDATES || request.candidates().size() > MAX_CANDIDATES) {
            throw new BadRequestException("INVALID_CANDIDATES", "Pick 3 to 8 films.");
        }
        Set<String> seen = new HashSet<>();
        List<CandidateInput> out = new ArrayList<>();
        for (CandidateInput c : request.candidates()) {
            if (c == null || c.imdbId() == null || !IMDB_ID.matcher(c.imdbId()).matches() || !seen.add(c.imdbId())) {
                throw new BadRequestException("INVALID_CANDIDATES", "Pick 3 to 8 different films.");
            }
            String source = c.source() == null ? "SEARCH" : c.source();
            if (!SOURCES.contains(source)) {
                throw new BadRequestException("INVALID_CANDIDATES", "Unknown source of a film.");
            }
            out.add(new CandidateInput(c.imdbId(), source));
        }
        return out;
    }

    static int deadline(StartRequest request) {
        Integer minutes = request.deadlineMinutes();
        if (minutes == null) {
            return DEFAULT_MINUTES;
        }
        if (minutes < MIN_MINUTES || minutes > MAX_MINUTES) {
            throw new BadRequestException("INVALID_DEADLINE", "The deadline is 30 minutes to 48 hours away.");
        }
        return minutes;
    }

    static List<String> ranking(BallotRequest request, List<String> candidates) {
        if (request == null || request.ranking() == null || request.ranking().isEmpty()) {
            throw new BadRequestException("INVALID_RANKING", "Rank at least one film.");
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String id : request.ranking()) {
            if (id == null || !candidates.contains(id) || !unique.add(id)) {
                throw new BadRequestException("INVALID_RANKING", "Rank only the films in this vote, each once.");
            }
        }
        return List.copyOf(unique);
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Vote not found");
    }

    private static String path(long voteId) {
        return "/Group?vote=" + voteId;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
