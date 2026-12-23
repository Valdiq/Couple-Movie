package vladyslav.stasyshyn.couple_movie.limits;

import java.util.List;

/** A limit of the free plan, with the paid plans that lift it (cheapest first). */
public enum PlanLimit {
    FAVORITES(PaidPlan.SOLO, PaidPlan.DUO),
    SHARED_LIST(PaidPlan.DUO),
    AI_SEARCH(PaidPlan.SOLO, PaidPlan.DUO),
    SURPRISE(PaidPlan.SOLO, PaidPlan.DUO),
    AI_CHAT(PaidPlan.SOLO, PaidPlan.DUO),
    LIVE_SWIPE(PaidPlan.SOLO, PaidPlan.DUO),
    CREATE_GROUP(PaidPlan.GROUP);

    private final List<PaidPlan> plans;

    PlanLimit(PaidPlan... plans) {
        this.plans = List.of(plans);
    }

    public List<PaidPlan> plans() {
        return plans;
    }
}
