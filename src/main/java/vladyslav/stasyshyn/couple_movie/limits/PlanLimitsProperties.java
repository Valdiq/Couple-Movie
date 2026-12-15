package vladyslav.stasyshyn.couple_movie.limits;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Plan limits (IMP-08), bound from {@code app.plan-limits}. Change them in configuration, not in code.
 *
 * @param free             limits for users on the FREE plan
 * @param groupMaxMembers  most members a watch group can have, owner included
 */
@ConfigurationProperties(prefix = "app.plan-limits")
public record PlanLimitsProperties(@DefaultValue Free free, @DefaultValue("7") int groupMaxMembers) {

    /**
     * @param favorites        films in the personal favourites list
     * @param coupleList       films on the couple's shared list (counted per couple)
     * @param aiSearchPerDay   AI searches per UTC day
     * @param surpriseMePerDay Surprise Me rolls per UTC day
     * @param aiChatPerWeek    AI chat messages per ISO week (resets Monday 00:00 UTC)
     */
    public record Free(
            @DefaultValue("15") int favorites,
            @DefaultValue("15") int coupleList,
            @DefaultValue("3") int aiSearchPerDay,
            @DefaultValue("3") int surpriseMePerDay,
            @DefaultValue("3") int aiChatPerWeek) {
    }
}
