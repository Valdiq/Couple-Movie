package vladyslav.stasyshyn.couple_movie.ai;

/** IMP-16: the global daily AI spend cap, counted in (estimated) tokens. */
public interface SpendGuard {

    /** False once today's budget is used up (or the budget is 0). */
    boolean hasBudget();

    /**
     * F-13: false once today's total reaches {@code share} (0 to 1) of the budget. Background jobs use it so they
     * never use up what the chat needs.
     */
    default boolean hasBudget(double share) {
        return hasBudget();
    }

    /** Adds one model call to today's total and to the per-model use that the admin System page prices. */
    void record(String model, long inputTokens, long outputTokens);
}
