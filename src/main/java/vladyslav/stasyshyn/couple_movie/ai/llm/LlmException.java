package vladyslav.stasyshyn.couple_movie.ai.llm;

/**
 * R-24: a failed model call, sorted by what the chat can do about it. The message never contains user text or
 * model output, only the kind and the API status, so it is safe to log.
 */
public class LlmException extends RuntimeException {

    public enum Kind {
        /** Quota or rate limit at the model provider (HTTP 429, RESOURCE_EXHAUSTED); worth one retry. */
        BUSY,
        /** The provider had a passing failure (UNAVAILABLE, INTERNAL, ABORTED); worth one retry. */
        UNAVAILABLE,
        /** The call or the whole turn took too long. */
        TIMEOUT,
        /** The provider refused the request (bad argument, permission, missing model). Retrying will not help. */
        REJECTED
    }

    private final Kind kind;

    public LlmException(Kind kind, String status, Throwable cause) {
        super(kind + (status == null ? "" : " (" + status + ")"), cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public boolean retryable() {
        return kind == Kind.BUSY || kind == Kind.UNAVAILABLE;
    }
}
