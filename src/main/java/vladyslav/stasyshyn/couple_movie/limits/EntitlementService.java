package vladyslav.stasyshyn.couple_movie.limits;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.entity.WatchGroup;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupMemberRepository;
import vladyslav.stasyshyn.couple_movie.repository.WatchGroupRepository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * IMP-14 (final plan P4.1, P4.2): the one place that decides what a user may do. Effective entitlements are the
 * union of the user's own plan (Solo or Duo, a running Duo trial counts as Duo), a Duo held by the linked partner,
 * and, inside a group, the group host's Group plan. Every limit check goes through here; the counters stay atomic
 * in {@link PlanUsageService} and the row locks of the calling services.
 *
 * <p>Each plan opens only its own space: Solo the person's own things (Me), Duo also the couple's (Us), Group the
 * host's group. So Solo changes nothing on the couple page, and neither Solo nor Duo changes anything in a group.
 */
@Service
@RequiredArgsConstructor
public class EntitlementService {

    static final String CHAT_WEEK_LIMIT = "You have used this week's free AI chat messages. They reset on Monday at "
            + "00:00 UTC, or try Duo free for 7 days.";
    static final String CHAT_MONTH_LIMIT = "You have used this month's AI chat messages. They reset on the 1st at 00:00 UTC.";

    private final PlanLimitsProperties limits;
    private final PlanUsageService usage;
    private final UserRepository users;
    private final WatchGroupMemberRepository members;
    private final WatchGroupRepository groups;

    /** Which counter one AI chat message was taken from, so a failed answer can give it back. */
    public record AiChatCharge(Long poolId, boolean monthly) {
    }

    /** The plan facts everything else is derived from. */
    private record Basis(User user, SubscriptionPlan own, boolean trialActive, User partner, boolean partnerDuo) {
        boolean meUpgraded() {
            return own != SubscriptionPlan.FREE || partnerDuo;
        }

        boolean duo() {
            return own == SubscriptionPlan.DUO || partnerDuo;
        }

        boolean usUpgraded() {
            return partner != null && duo();
        }
    }

    @Transactional(readOnly = true)
    public Entitlements forUser(User user) {
        Basis b = basis(user);
        Entitlements.AiChat chat = chatPlan(b);
        boolean me = b.meUpgraded();
        PlanLimitsProperties.Free free = limits.free();
        Entitlements.Me meSpace = new Entitlements.Me(me,
                me ? null : free.favorites(), me ? null : free.aiSearchPerDay(), me ? null : free.surpriseMePerDay(),
                chat, me, canCreateGroup(user));
        Entitlements.Us us = null;
        if (b.partner() != null) {
            boolean up = b.usUpgraded();
            us = new Entitlements.Us(up, up ? null : free.coupleList(), up, up, up, up, up);
        }
        return new Entitlements(b.own().name(), b.trialActive(), b.trialActive() ? user.getDuoTrialEndsAt() : null,
                trialAvailable(b), b.partnerDuo(), user.getGroupPlanSlots(), free, meSpace, us, groupSpace(user));
    }

    /** Most favourites the user may keep; null = unlimited (Solo, Duo or covered by a partner's Duo). */
    public Integer favoritesLimit(User user) {
        return basis(user).meUpgraded() ? null : limits.free().favorites();
    }

    /** Most films on the couple's shared list; null = unlimited (either partner has Duo). Solo does not upgrade Us. */
    public Integer sharedListLimit(User user) {
        return basis(user).usUpgraded() ? null : limits.free().coupleList();
    }

    public void consumeAiSearch(User user) {
        if (!basis(user).meUpgraded() && !usage.tryConsumeAiSearch(user.getId())) {
            throw new SubscriptionLimitExceededException(PlanLimit.AI_SEARCH, "You have used today's free AI searches. They reset at "
                    + "midnight UTC, or upgrade to Solo or Duo for unlimited AI searches.");
        }
    }

    /** F-14: counts one Surprise Me roll for the caller alone; unlimited with Solo or Duo. */
    public void consumeSurpriseMe(User user) {
        consumeSurprise(user, basis(user).meUpgraded(), PlanLimit.SURPRISE.plans(), "upgrade to Solo or Duo for unlimited rolls.");
    }

    /** F-14: counts one roll for the couple; unlimited with Duo. The free allowance is the same one as for a roll alone. */
    public void consumeCoupleSurprise(User user) {
        consumeSurprise(user, basis(user).usUpgraded(), List.of(PaidPlan.DUO), "get Duo for unlimited rolls together.");
    }

    /** F-14: counts one roll for a group; unlimited with the host's Group plan. */
    public void consumeGroupSurprise(User user, WatchGroup group) {
        consumeSurprise(user, groupInsights(group), List.of(PaidPlan.GROUP), "the host can get the Group plan for unlimited rolls.");
    }

    private void consumeSurprise(User user, boolean unlimited, List<PaidPlan> plans, String offer) {
        if (!unlimited && !usage.tryConsumeSurpriseMe(user.getId())) {
            throw new SubscriptionLimitExceededException(PlanLimit.SURPRISE, plans,
                    "You have used today's free Surprise Me rolls. They reset at midnight UTC, or " + offer);
        }
    }

    /** F-14: Surprise Me blends both partners' tastes with Us upgraded (either linked partner has Duo, a trial counts). */
    @Transactional(readOnly = true)
    public boolean surpriseTogether(User user) {
        return basis(user).usUpgraded();
    }

    /** F-14: Surprise Me blends every member's taste in a group whose host has the Group plan. */
    @Transactional(readOnly = true)
    public boolean groupSurpriseTogether(WatchGroup group) {
        return groupInsights(group);
    }

    /**
     * Takes one AI chat message from the right allowance: free 3 a week, Solo 300 a month, Duo 600 a month shared
     * by the couple on the payer's counter. Throws when it is used up.
     */
    public AiChatCharge chargeAiChat(User user) {
        Basis b = basis(user);
        Entitlements.AiChat chat = chatPlan(b);
        if (!chat.period().equals("MONTH")) {
            if (!usage.tryConsumeAiChat(user.getId())) {
                throw new SubscriptionLimitExceededException(PlanLimit.AI_CHAT, CHAT_WEEK_LIMIT);
            }
            return new AiChatCharge(user.getId(), false);
        }
        Long pool = chatPool(b);
        if (!usage.tryConsumeAiChatMonthly(pool, chat.limit())) {
            throw new SubscriptionLimitExceededException(null, CHAT_MONTH_LIMIT);
        }
        return new AiChatCharge(pool, true);
    }

    public void refundAiChat(AiChatCharge charge) {
        if (charge.monthly()) {
            usage.refundAiChatMonthly(charge.poolId());
        } else {
            usage.refundAiChat(charge.poolId());
        }
    }

    /**
     * F-02: what one live swipe session may use. On the free plan the starter has a weekly session allowance and the
     * short deck, without filters. Duo lifts all of it for a session with a partner (or an invited guest), the host's
     * Group plan for a group session.
     *
     * @param sessionsPerWeek weekly allowance of the starter, null = unlimited
     * @param cards           cards in the deck
     * @param filters         genre, year, runtime and mood filters may be used
     * @param unlockPlan      the plan that lifts the limits
     */
    public record LiveSwipePlan(Integer sessionsPerWeek, int cards, boolean filters, PaidPlan unlockPlan) {
    }

    /** @param group the group of a group session, null for a couple or invite session */
    @Transactional(readOnly = true)
    public LiveSwipePlan liveSwipePlan(User starter, WatchGroup group, int paidCards) {
        Basis b = basis(starter);
        boolean unlimited = group == null ? b.duo() : groupInsights(group);
        boolean filters = group == null ? b.usUpgraded() : unlimited;
        PlanLimitsProperties.Free free = limits.free();
        return new LiveSwipePlan(unlimited ? null : free.liveSwipeSessionsPerWeek(),
                unlimited ? paidCards : Math.min(paidCards, free.liveSwipeCardsPerSession()), filters,
                group == null ? PaidPlan.DUO : PaidPlan.GROUP);
    }

    /** Counts one session against the weekly free allowance (inside the caller's transaction); throws when used up. */
    public void consumeLiveSwipeSession(User starter, LiveSwipePlan plan) {
        if (plan.sessionsPerWeek() != null && !usage.tryConsumeLiveSwipeSession(starter.getId())) {
            throw new SubscriptionLimitExceededException(PlanLimit.LIVE_SWIPE, List.of(plan.unlockPlan()),
                    "You have used this week's free live swipe sessions. They reset on Monday at 00:00 UTC, or "
                            + (plan.unlockPlan() == PaidPlan.GROUP ? "the host can get the Group plan for unlimited sessions."
                            : "get Duo for unlimited sessions."));
        }
    }

    /** F-06: the full couple insights come with Us upgraded (either linked partner has Duo, a trial counts). */
    @Transactional(readOnly = true)
    public boolean coupleInsights(User user) {
        return basis(user).usUpgraded();
    }

    /** F-06: the full group insights come with the host's Group plan. */
    @Transactional(readOnly = true)
    public boolean groupInsights(WatchGroup group) {
        return users.findById(group.getOwnerId()).map(owner -> owner.getGroupPlanSlots() != null).orElse(false);
    }

    /** F-07: sealed ratings for a couple come with Us upgraded (either linked partner has Duo, a trial counts). */
    @Transactional(readOnly = true)
    public boolean sealedRatings(User user) {
        return basis(user).usUpgraded();
    }

    /** F-07: sealed ratings in a group (the group scoreboard) come with the host's Group plan. */
    @Transactional(readOnly = true)
    public boolean groupSealedRatings(WatchGroup group) {
        return groupInsights(group);
    }

    /** F-11: starting a group voting night comes with the host's Group plan (members vote for free). */
    @Transactional(readOnly = true)
    public boolean groupVoting(WatchGroup group) {
        return groupInsights(group);
    }

    /** F-12: planning movie nights for a couple comes with Us upgraded (either linked partner has Duo, a trial counts). */
    @Transactional(readOnly = true)
    public boolean movieNights(User user) {
        return basis(user).usUpgraded();
    }

    /** F-12: planning movie nights in a group comes with the host's Group plan. */
    @Transactional(readOnly = true)
    public boolean groupMovieNights(WatchGroup group) {
        return groupInsights(group);
    }

    /**
     * F-08: the full Couple Wrapped comes with Us upgraded (either linked partner has Duo, a trial counts), for both
     * partners; otherwise it is the short version.
     */
    @Transactional(readOnly = true)
    public boolean coupleWrapped(User user) {
        return basis(user).usUpgraded();
    }

    /** The full taste profile on the Favorites page: Solo or Duo, own or the partner's Duo. */
    @Transactional(readOnly = true)
    public boolean tasteProfile(User user) {
        return basis(user).meUpgraded();
    }

    /** F-08: the full personal Wrapped: Solo or Duo, own or the partner's Duo. */
    @Transactional(readOnly = true)
    public boolean personalWrapped(User user) {
        return basis(user).meUpgraded();
    }

    /** F-08: the full Group Wrapped comes with the host's Group plan. */
    @Transactional(readOnly = true)
    public boolean groupWrapped(WatchGroup group) {
        return groupInsights(group);
    }

    /** Creating a group needs the Group plan; anyone can join one for free. */
    public boolean canCreateGroup(User user) {
        return user.getGroupPlanSlots() != null;
    }

    /** Slot-based size: the host's Group plan slots (6 to 10), or the free limit when the host has no Group plan. */
    public int groupMaxMembers(WatchGroup group) {
        return users.findById(group.getOwnerId()).map(this::slots).orElse(limits.free().groupMembers());
    }

    /** Starts the 7-day Duo trial: no card, once per account (a conditional UPDATE makes parallel calls safe). */
    @Transactional
    public Entitlements startTrial(User user) {
        User fresh = users.findById(user.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Basis b = basis(fresh);
        if (fresh.getDuoTrialEndsAt() != null) {
            throw new ConflictException("TRIAL_USED", "The free Duo trial has already been used on this account.");
        }
        if (b.own() == SubscriptionPlan.DUO || b.partnerDuo()) {
            throw new ConflictException("ALREADY_DUO", "You already have Duo.");
        }
        LocalDateTime endsAt = now().plusDays(limits.trialDays());
        if (users.startDuoTrial(fresh.getId(), endsAt) != 1) {
            throw new ConflictException("TRIAL_USED", "The free Duo trial has already been used on this account.");
        }
        // The column is not updatable through the entity, so this only refreshes the loaded copy.
        fresh.setDuoTrialEndsAt(endsAt);
        return forUser(fresh);
    }

    // ------------------------------------------------------------------ internals

    private Basis basis(User user) {
        LocalDateTime now = now();
        SubscriptionPlan own = effectivePlan(user, now);
        User partner = mutualPartner(user).orElse(null);
        boolean partnerDuo = partner != null && effectivePlan(partner, now) == SubscriptionPlan.DUO;
        return new Basis(user, own, trialRunning(user, now), partner, partnerDuo);
    }

    private static SubscriptionPlan effectivePlan(User user, LocalDateTime now) {
        return trialRunning(user, now) ? SubscriptionPlan.DUO : user.getSubscriptionPlan();
    }

    private static boolean trialRunning(User user, LocalDateTime now) {
        return user.getDuoTrialEndsAt() != null && user.getDuoTrialEndsAt().isAfter(now);
    }

    /** Coverage follows the link: only a partner who links back counts, so unlinking ends it at once. */
    private Optional<User> mutualPartner(User user) {
        if (user.getPartnerId() == null) {
            return Optional.empty();
        }
        return users.findById(user.getPartnerId()).filter(p -> user.getId().equals(p.getPartnerId()));
    }

    private boolean trialAvailable(Basis b) {
        return b.user().getDuoTrialEndsAt() == null && b.own() != SubscriptionPlan.DUO && !b.partnerDuo();
    }

    /** The best allowance wins: own Duo, then a partner's Duo (shared pool), then Solo, then free. */
    private Entitlements.AiChat chatPlan(Basis b) {
        if (b.duo()) {
            return new Entitlements.AiChat(limits.duo().aiChatPerMonth(), "MONTH", b.partner() != null);
        }
        if (b.own() == SubscriptionPlan.SOLO) {
            return new Entitlements.AiChat(limits.solo().aiChatPerMonth(), "MONTH", false);
        }
        return new Entitlements.AiChat(limits.free().aiChatPerWeek(), "WEEK", false);
    }

    private Long chatPool(Basis b) {
        return b.own() != SubscriptionPlan.DUO && b.partnerDuo() ? b.partner().getId() : b.user().getId();
    }

    private Entitlements.GroupSpace groupSpace(User user) {
        return members.findByUserId(user.getId()).stream().findFirst()
                .flatMap(m -> groups.findById(m.getGroupId()))
                .map(g -> {
                    Integer slots = users.findById(g.getOwnerId()).filter(o -> o.getGroupPlanSlots() != null)
                            .map(this::slots).orElse(null);
                    boolean up = slots != null;
                    return new Entitlements.GroupSpace(up, g.getOwnerId().equals(user.getId()), slots,
                            up ? slots : limits.free().groupMembers(), up, up ? limits.group().aiChatPerMonth() : 0,
                            up, up, up, up, up);
                })
                .orElse(null);
    }

    private int slots(User owner) {
        if (owner.getGroupPlanSlots() == null) {
            return limits.free().groupMembers();
        }
        PlanLimitsProperties.Group g = limits.group();
        return Math.max(g.includedSlots(), Math.min(g.maxSlots(), owner.getGroupPlanSlots()));
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
