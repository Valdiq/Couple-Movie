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
import java.util.Optional;

/**
 * IMP-14 (final plan P4.1, P4.2): the one place that decides what a user may do. Effective entitlements are the
 * union of the user's own plan (Solo or Duo, a running Duo trial counts as Duo), a Duo held by the linked partner,
 * and, inside a group, the group host's Group plan. Every limit check goes through here; the counters stay atomic
 * in {@link PlanUsageService} and the row locks of the calling services.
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

        boolean usUpgraded() {
            return partner != null && (own == SubscriptionPlan.DUO || partnerDuo);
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
                me ? null : free.liveSwipeSessionsPerWeek(), me ? null : free.liveSwipeCardsPerSession(),
                chat, me, me, canCreateGroup(user));
        Entitlements.Us us = null;
        if (b.partner() != null) {
            boolean up = b.usUpgraded();
            us = new Entitlements.Us(up, up ? null : free.coupleList(), up, up, up, up, up);
        }
        return new Entitlements(b.own().name(), b.trialActive(), b.trialActive() ? user.getDuoTrialEndsAt() : null,
                trialAvailable(b), b.partnerDuo(), planSlots(user), meSpace, us, groupSpace(user),
                unlockRunning(user, now()) ? user.getPlanUnlock() : null,
                unlockRunning(user, now()) ? user.getPlanUnlockEndsAt() : null);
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

    public void consumeSurpriseMe(User user) {
        if (!basis(user).meUpgraded() && !usage.tryConsumeSurpriseMe(user.getId())) {
            throw new SubscriptionLimitExceededException(PlanLimit.SURPRISE, "You have used today's free Surprise Me rolls. They reset at "
                    + "midnight UTC, or upgrade to Solo or Duo for unlimited rolls.");
        }
    }

    /**
     * F-14: counts one Surprise Me roll. A roll for a group whose host has the Group plan is never counted; otherwise
     * the free daily allowance applies unless Me is upgraded.
     *
     * @param group the group the roll is for, or null
     */
    public void consumeSurpriseMe(User user, WatchGroup group) {
        if (group == null || !groupInsights(group)) {
            consumeSurpriseMe(user);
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
     * F-02: what one live swipe session may use. Free starters get the weekly session allowance and the short deck;
     * Solo or Duo (Me upgraded) or a group whose host has the Group plan lift both. Filters are an Us feature (Duo)
     * for a couple session and a Group plan feature for a group session.
     *
     * @param sessionsPerWeek weekly allowance of the starter, null = unlimited
     * @param cards           cards in the deck
     * @param filters         genre, year, runtime and mood filters may be used
     */
    public record LiveSwipePlan(Integer sessionsPerWeek, int cards, boolean filters) {
    }

    /** @param group the group of a group session, null for a couple session */
    @Transactional(readOnly = true)
    public LiveSwipePlan liveSwipePlan(User starter, WatchGroup group, int paidCards) {
        Basis b = basis(starter);
        boolean groupUpgraded = group != null && users.findById(group.getOwnerId())
                .map(this::hasGroupPlan).orElse(false);
        boolean unlimited = b.meUpgraded() || groupUpgraded;
        boolean filters = group == null ? b.usUpgraded() : groupUpgraded;
        PlanLimitsProperties.Free free = limits.free();
        return new LiveSwipePlan(unlimited ? null : free.liveSwipeSessionsPerWeek(),
                unlimited ? paidCards : Math.min(paidCards, free.liveSwipeCardsPerSession()), filters);
    }

    /** Counts one session against the weekly free allowance (inside the caller's transaction); throws when used up. */
    public void consumeLiveSwipeSession(User starter, LiveSwipePlan plan) {
        if (plan.sessionsPerWeek() != null && !usage.tryConsumeLiveSwipeSession(starter.getId())) {
            throw new SubscriptionLimitExceededException(PlanLimit.LIVE_SWIPE, "You have used this week's free live swipe sessions. They "
                    + "reset on Monday at 00:00 UTC, or try Duo free for 7 days.");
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
        return users.findById(group.getOwnerId()).map(this::hasGroupPlan).orElse(false);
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
     * F-08: the full Couple Wrapped comes with Me upgraded (Solo or Duo, or covered by the partner's Duo, a trial
     * counts); on the free plan it is the short version (the share card).
     */
    @Transactional(readOnly = true)
    public boolean coupleWrapped(User user) {
        return basis(user).meUpgraded();
    }

    /** F-08: the full Group Wrapped comes with the host's Group plan. */
    @Transactional(readOnly = true)
    public boolean groupWrapped(WatchGroup group) {
        return groupInsights(group);
    }

    /** Creating a group needs the Group plan; anyone can join one for free. */
    public boolean canCreateGroup(User user) {
        return hasGroupPlan(user);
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

    /** The user can still use the one free unlock, and does not have this plan already. */
    @Transactional(readOnly = true)
    public boolean unlockAvailable(User user, PaidPlan plan) {
        return user.getPlanUnlockEndsAt() == null && !has(user, plan);
    }

    /**
     * Unlocks one plan for free while payments are closed: no card, once per account (a conditional UPDATE makes
     * parallel calls safe). It ends by itself after {@code app.plan-limits.unlock-days}.
     */
    @Transactional
    public Entitlements startUnlock(User user, PaidPlan plan) {
        User fresh = users.findById(user.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (has(fresh, plan)) {
            throw new ConflictException("ALREADY_HAS_PLAN", "You already have this plan.");
        }
        LocalDateTime endsAt = now().plusDays(limits.unlockDays());
        if (users.startPlanUnlock(fresh.getId(), plan.name(), endsAt) != 1) {
            throw new ConflictException("UNLOCK_USED", "The free unlock has already been used on this account.");
        }
        // The columns are not updatable through the entity, so this only refreshes the loaded copy.
        fresh.setPlanUnlock(plan);
        fresh.setPlanUnlockEndsAt(endsAt);
        return forUser(fresh);
    }

    private boolean has(User user, PaidPlan plan) {
        Basis b = basis(user);
        return switch (plan) {
            case SOLO -> b.meUpgraded();
            case DUO -> b.own() == SubscriptionPlan.DUO || b.partnerDuo();
            case GROUP -> hasGroupPlan(user);
        };
    }

    // ------------------------------------------------------------------ internals

    private Basis basis(User user) {
        LocalDateTime now = now();
        SubscriptionPlan own = effectivePlan(user, now);
        User partner = mutualPartner(user).orElse(null);
        boolean partnerDuo = partner != null && effectivePlan(partner, now) == SubscriptionPlan.DUO;
        return new Basis(user, own, trialRunning(user, now), partner, partnerDuo);
    }

    /** The best of the user's own plan, a running Duo trial and a running free unlock. */
    private static SubscriptionPlan effectivePlan(User user, LocalDateTime now) {
        SubscriptionPlan own = user.getSubscriptionPlan();
        PaidPlan unlocked = unlockRunning(user, now) ? user.getPlanUnlock() : null;
        if (own == SubscriptionPlan.DUO || trialRunning(user, now) || unlocked == PaidPlan.DUO) {
            return SubscriptionPlan.DUO;
        }
        return unlocked == PaidPlan.SOLO ? SubscriptionPlan.SOLO : own;
    }

    private static boolean unlockRunning(User user, LocalDateTime now) {
        return user.getPlanUnlockEndsAt() != null && user.getPlanUnlockEndsAt().isAfter(now);
    }

    /** Slots of the user's Group plan, paid or unlocked for free (then the included ones); null without one. */
    private Integer planSlots(User user) {
        if (user.getGroupPlanSlots() == null && unlockRunning(user, now()) && user.getPlanUnlock() == PaidPlan.GROUP) {
            return limits.group().includedSlots();
        }
        return user.getGroupPlanSlots();
    }

    private boolean hasGroupPlan(User user) {
        return planSlots(user) != null;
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
        if (b.own() == SubscriptionPlan.DUO || b.partnerDuo()) {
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
                    Integer slots = users.findById(g.getOwnerId()).filter(this::hasGroupPlan)
                            .map(this::slots).orElse(null);
                    boolean up = slots != null;
                    return new Entitlements.GroupSpace(up, g.getOwnerId().equals(user.getId()), slots,
                            up ? slots : limits.free().groupMembers(), up, up ? limits.group().aiChatPerMonth() : 0,
                            up, up, up, up, up);
                })
                .orElse(null);
    }

    private int slots(User owner) {
        Integer slots = planSlots(owner);
        if (slots == null) {
            return limits.free().groupMembers();
        }
        PlanLimitsProperties.Group g = limits.group();
        return Math.max(g.includedSlots(), Math.min(g.maxSlots(), slots));
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
