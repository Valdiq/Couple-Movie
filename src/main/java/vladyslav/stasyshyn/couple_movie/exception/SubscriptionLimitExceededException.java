package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;
import vladyslav.stasyshyn.couple_movie.limits.PaidPlan;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimit;

import java.util.List;
import java.util.Map;

public class SubscriptionLimitExceededException extends ApiException {
    /** Generic on purpose: the English detail names the limit and reset time; translations say it in general. */
    public static final String CODE = "LIMIT_EXCEEDED";

    private final PlanLimit limit;
    private final List<PaidPlan> plans;

    /** @param limit the free limit that was reached, or null when no plan lifts it (a paid allowance is used up) */
    public SubscriptionLimitExceededException(PlanLimit limit, String message) {
        this(limit, limit == null ? List.of() : limit.plans(), message);
    }

    /** @param plans the plans that lift the limit here, when that depends on who it is for (one person, a couple, a group) */
    public SubscriptionLimitExceededException(PlanLimit limit, List<PaidPlan> plans, String message) {
        super(HttpStatus.FORBIDDEN, CODE, message);
        this.limit = limit;
        this.plans = plans;
    }

    public PlanLimit getLimit() {
        return limit;
    }

    /** The app offers {@code plans} when a free limit is reached. */
    @Override
    public Map<String, Object> getProperties() {
        return limit == null ? Map.of() : Map.of("limit", limit, "plans", plans);
    }
}
