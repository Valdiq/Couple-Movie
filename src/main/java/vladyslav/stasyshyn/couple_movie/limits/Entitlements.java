package vladyslav.stasyshyn.couple_movie.limits;

import java.time.LocalDateTime;

/**
 * IMP-14: what one user may do right now, per space (Me, Us, Group). A {@code null} limit means unlimited.
 * Flags for features that are not built yet (swipe sessions, couple insights, voting...) are defined here so the
 * frontend and later features read one source.
 *
 * @param plan                the user's own plan (FREE, SOLO, DUO), trial included
 * @param trialActive         the user's own Duo trial is running
 * @param trialEndsAt         end of the running trial, else null
 * @param trialAvailable      the user can still start the one Duo trial
 * @param coveredByPartnerDuo the linked partner's Duo covers this user
 * @param groupPlanSlots      slots of the Group plan this user hosts, else null
 * @param us                  null when no partner is linked
 * @param group               null when the user is in no group
 * @param unlockPlan          the plan running on the free unlock (payments not open yet), else null
 * @param unlockEndsAt        end of the running free unlock, else null
 */
public record Entitlements(String plan, boolean trialActive, LocalDateTime trialEndsAt, boolean trialAvailable,
                           boolean coveredByPartnerDuo, Integer groupPlanSlots, Me me, Us us, GroupSpace group,
                           PaidPlan unlockPlan, LocalDateTime unlockEndsAt) {

    public record Me(boolean upgraded, Integer favorites, Integer aiSearchPerDay, Integer surpriseMePerDay,
                     Integer liveSwipeSessionsPerWeek, Integer liveSwipeCardsPerSession, AiChat aiChat,
                     boolean fullTasteProfile, boolean movieNightPlanner, boolean createGroup) {
    }

    /** @param period WEEK (free, resets Monday 00:00 UTC) or MONTH (paid, resets on the 1st 00:00 UTC) */
    public record AiChat(int limit, String period, boolean sharedWithPartner) {
    }

    public record Us(boolean upgraded, Integer sharedList, boolean swipeFilters, boolean coupleAiChat,
                     boolean coupleInsights, boolean sealedRatings, boolean fullWrapped) {
    }

    /** @param slots paid slots when the host has a Group plan, else null; {@code maxMembers} applies either way */
    public record GroupSpace(boolean upgraded, boolean host, Integer slots, int maxMembers, boolean groupAiChat,
                             int groupAiChatPerMonth, boolean groupSwipe, boolean votingNight, boolean scoreboard,
                             boolean groupInsights, boolean groupWrapped) {
    }
}
