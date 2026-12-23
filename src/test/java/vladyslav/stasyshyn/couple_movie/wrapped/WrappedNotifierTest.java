package vladyslav.stasyshyn.couple_movie.wrapped;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class WrappedNotifierTest {

    @Test
    void theNextMorningIsTheNextDecemberDayAt1007() {
        assertThat(next("2026-06-15T12:00")).isEqualTo("2026-12-01T10:07");
        assertThat(next("2026-11-30T23:00")).isEqualTo("2026-12-01T10:07");
        assertThat(next("2026-12-01T10:06")).isEqualTo("2026-12-01T10:07");
        assertThat(next("2026-12-01T10:07")).isEqualTo("2026-12-02T10:07");
        assertThat(next("2026-12-31T12:00")).isEqualTo("2027-12-01T10:07");
    }

    private static LocalDateTime next(String now) {
        return WrappedNotifier.nextMorning(LocalDateTime.parse(now));
    }
}
