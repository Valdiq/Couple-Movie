package vladyslav.stasyshyn.couple_movie.limits;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Plan limits (IMP-08, IMP-14), bound from {@code app.plan-limits}. Change them in configuration, not in code.
 * Anything a plan does not limit is unlimited; {@link EntitlementService} turns these into one user's entitlements.
 *
 * @param free      limits of the free plan (every space starts here)
 * @param solo      Solo: upgrades the payer's Me space
 * @param duo       Duo: upgrades Me for both partners plus the shared Us space
 * @param group     Group: upgrades the host's group for all its members
 * @param trialDays length of the in-app Duo trial (no card, once per account)
 * @param unlockDays length of the free unlock of one chosen plan while payments are closed (once per account)
 */
@ConfigurationProperties(prefix = "app.plan-limits")
public record PlanLimitsProperties(@DefaultValue Free free, @DefaultValue Solo solo, @DefaultValue Duo duo,
                                   @DefaultValue Group group, @DefaultValue("7") int trialDays,
                                   @DefaultValue("21") int unlockDays) {

    /**
     * @param favorites                 films in the personal favourites list
     * @param coupleList                films on the couple's shared list (counted per couple)
     * @param aiSearchPerDay            AI searches per UTC day
     * @param surpriseMePerDay          Surprise Me rolls per UTC day
     * @param aiChatPerWeek             AI chat messages per ISO week (resets Monday 00:00 UTC)
     * @param liveSwipeSessionsPerWeek  live swipe sessions per ISO week (F-02)
     * @param liveSwipeCardsPerSession  cards in one free swipe session (F-02)
     * @param groupMembers              most members of a group whose host has no Group plan, owner included
     */
    public record Free(
            @DefaultValue("15") int favorites,
            @DefaultValue("15") int coupleList,
            @DefaultValue("3") int aiSearchPerDay,
            @DefaultValue("3") int surpriseMePerDay,
            @DefaultValue("3") int aiChatPerWeek,
            @DefaultValue("2") int liveSwipeSessionsPerWeek,
            @DefaultValue("30") int liveSwipeCardsPerSession,
            @DefaultValue("7") int groupMembers) {
    }

    /** @param aiChatPerMonth AI chat messages per calendar month (UTC) */
    public record Solo(@DefaultValue("300") int aiChatPerMonth) {
    }

    /** @param aiChatPerMonth AI chat messages per calendar month (UTC), shared by the couple */
    public record Duo(@DefaultValue("600") int aiChatPerMonth) {
    }

    /**
     * @param aiChatPerMonth group AI chat messages per calendar month (feature not built yet)
     * @param includedSlots  slots in the base price, host included
     * @param maxSlots       most slots a group can buy
     */
    public record Group(@DefaultValue("1000") int aiChatPerMonth,
                        @DefaultValue("6") int includedSlots,
                        @DefaultValue("10") int maxSlots) {
    }
}
