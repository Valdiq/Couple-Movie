package vladyslav.stasyshyn.couple_movie.exception;

/** IMP-16: the global daily AI spend cap is reached; answered as 503 with a friendly message. */
public class AiBudgetExceededException extends ServiceUnavailableException {

    public static final String MESSAGE =
            "The AI chat is taking a break: today's AI allowance for everyone is used up. Please try again tomorrow.";

    public AiBudgetExceededException() {
        super(MESSAGE);
    }
}
