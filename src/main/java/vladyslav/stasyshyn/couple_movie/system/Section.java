package vladyslav.stasyshyn.couple_movie.system;

import java.time.Instant;

/**
 * One block of the System page. Every source fails on its own, so one outage never hides the others.
 *
 * @param at when the data was fetched (it may come from the short cache)
 */
public record Section<T>(State state, Instant at, T data) {

    public enum State {
        OK,
        /** Not configured in this environment. */
        OFF,
        /** Configured, but the source has no data yet (Google fills a new billing export within days). */
        WAITING,
        /** The source refused our credentials or their permissions. */
        NO_ACCESS,
        ERROR
    }

    static <T> Section<T> ok(T data) {
        return new Section<>(State.OK, Instant.now(), data);
    }

    static <T> Section<T> empty(State state) {
        return new Section<>(state, Instant.now(), null);
    }
}
