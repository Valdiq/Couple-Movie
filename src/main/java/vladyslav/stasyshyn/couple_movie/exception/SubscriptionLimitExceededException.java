package vladyslav.stasyshyn.couple_movie.exception;

import org.springframework.http.HttpStatus;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimit;

import java.util.Map;

public class SubscriptionLimitExceededException extends ApiException {
    /** Generic on purpose: the English detail names the limit and reset time; translations say it in general. */
    public static final String CODE = "LIMIT_EXCEEDED";

    private final PlanLimit limit;

    /** @param limit the free limit that was reached, or null when no plan lifts it (a paid allowance is used up) */
    public SubscriptionLimitExceededException(PlanLimit limit, String message) {
        super(HttpStatus.FORBIDDEN, CODE, message);
        this.limit = limit;
    }

    public PlanLimit getLimit() {
        return limit;
    }

    /** The app offers {@code plans} when a free limit is reached. */
    @Override
    public Map<String, Object> getProperties() {
        return limit == null ? Map.of() : Map.of("limit", limit, "plans", limit.plans());
    }
}
