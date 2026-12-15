package vladyslav.stasyshyn.couple_movie.ai;

/** IMP-16: the global daily AI spend cap, counted in (estimated) tokens. */
public interface SpendGuard {

    /** False once today's budget is used up (or the budget is 0). */
    boolean hasBudget();

    /** Adds tokens to today's total. */
    void record(long tokens);
}
