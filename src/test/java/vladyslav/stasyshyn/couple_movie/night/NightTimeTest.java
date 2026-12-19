package vladyslav.stasyshyn.couple_movie.night;

import org.junit.jupiter.api.Test;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** F-12: time zones and daylight-saving changes of a movie night. */
class NightTimeTest {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Test
    void aLocalTimeBecomesItsUtcInstantInWinterAndSummer() {
        assertThat(NightTime.toUtcStrict(LocalDateTime.parse("2026-12-24T20:00"), WARSAW))
                .isEqualTo(LocalDateTime.parse("2026-12-24T19:00"));
        assertThat(NightTime.toUtcStrict(LocalDateTime.parse("2026-07-10T20:00"), WARSAW))
                .isEqualTo(LocalDateTime.parse("2026-07-10T18:00"));
        assertThat(NightTime.toUtcStrict(LocalDateTime.parse("2026-12-24T20:00"), NEW_YORK))
                .isEqualTo(LocalDateTime.parse("2026-12-25T01:00"));
    }

    @Test
    void aWeeklyNightKeepsItsLocalTimeAcrossTheSpringAndAutumnChanges() {
        // Warsaw goes to summer time on 29 March 2026 and back on 25 October 2026.
        LocalDateTime before = LocalDateTime.parse("2026-03-26T20:00");
        LocalDateTime after = NightTime.nextWeek(before);
        assertThat(after).isEqualTo(LocalDateTime.parse("2026-04-02T20:00"));
        assertThat(NightTime.toUtc(before, WARSAW)).isEqualTo(LocalDateTime.parse("2026-03-26T19:00"));
        assertThat(NightTime.toUtc(after, WARSAW)).isEqualTo(LocalDateTime.parse("2026-04-02T18:00"));

        LocalDateTime autumn = NightTime.nextWeek(LocalDateTime.parse("2026-10-22T20:00"));
        assertThat(NightTime.toUtc(autumn, WARSAW)).isEqualTo(LocalDateTime.parse("2026-10-29T19:00"));
        assertThat(NightTime.toLocal(NightTime.toUtc(autumn, WARSAW), WARSAW)).isEqualTo(autumn);
    }

    @Test
    void aTimeInTheSpringGapIsRefusedWhenPickedAndMovedForwardInARepeat() {
        LocalDateTime gap = LocalDateTime.parse("2026-03-29T02:30");
        assertThatThrownBy(() -> NightTime.toUtcStrict(gap, WARSAW)).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("clocks change");
        // 02:30 does not exist; a weekly repeat lands at 03:30 summer time = 01:30 UTC.
        assertThat(NightTime.toUtc(gap, WARSAW)).isEqualTo(LocalDateTime.parse("2026-03-29T01:30"));
    }

    @Test
    void anAmbiguousAutumnTimeTakesTheEarlierOffset() {
        // 02:30 on 25 October 2026 happens twice in Warsaw: first at +02:00 (00:30 UTC), then at +01:00.
        assertThat(NightTime.toUtcStrict(LocalDateTime.parse("2026-10-25T02:30"), WARSAW))
                .isEqualTo(LocalDateTime.parse("2026-10-25T00:30"));
    }

    @Test
    void zonesAndTimesAreValidated() {
        assertThat(NightTime.zone("Europe/Warsaw")).isEqualTo(WARSAW);
        assertThat(NightTime.zone("UTC").getId()).isEqualTo("UTC");
        for (String bad : new String[]{null, "", "Mars/Olympus", "x".repeat(65)}) {
            assertThatThrownBy(() -> NightTime.zone(bad)).isInstanceOf(BadRequestException.class);
        }
        assertThat(NightTime.local("2026-12-24T20:00:59")).isEqualTo(LocalDateTime.parse("2026-12-24T20:00"));
        for (String bad : new String[]{null, "tomorrow", "2026-13-01T20:00", "2026-12-24"}) {
            assertThatThrownBy(() -> NightTime.local(bad)).isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void aVoteNightStartsOnTheNextHalfHour() {
        assertThat(NightTime.nextHalfHour(LocalDateTime.parse("2026-12-19T19:10"))).isEqualTo(LocalDateTime.parse("2026-12-19T19:30"));
        assertThat(NightTime.nextHalfHour(LocalDateTime.parse("2026-12-19T19:30"))).isEqualTo(LocalDateTime.parse("2026-12-19T19:30"));
        assertThat(NightTime.nextHalfHour(LocalDateTime.parse("2026-12-19T19:45:10"))).isEqualTo(LocalDateTime.parse("2026-12-19T20:00"));
    }
}
