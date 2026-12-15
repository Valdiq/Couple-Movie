package vladyslav.stasyshyn.couple_movie.model;

/**
 * IMP-14: a user's own plan. SOLO upgrades the payer's Me space; DUO upgrades Me for both partners plus the shared
 * Us space (the host pays, the linked partner is covered). The Group plan belongs to a group host and is stored
 * separately ({@code users.group_plan_slots}), so it stacks with any of these.
 */
public enum SubscriptionPlan {
    FREE,
    SOLO,
    DUO
}
