package vladyslav.stasyshyn.couple_movie.schedule;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.AbstractDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** The timed jobs run while the app is used, at the times they asked for, and otherwise leave the database asleep. */
class DueWorkTest {

    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final DatabaseActivity activity = new DatabaseActivity();
    private final DataSource db = (DataSource) activity.postProcessAfterInitialization(new AbstractDataSource() {
        @Override
        public Connection getConnection() {
            return null;
        }

        @Override
        public Connection getConnection(String username, String password) {
            return null;
        }
    }, "dataSource");
    private final AtomicInteger runs = new AtomicInteger();
    private final AtomicInteger cleanups = new AtomicInteger();
    private Optional<Instant> next = Optional.empty();
    private boolean broken;

    private final DueWork work = new DueWork(activity, List.of(
            new DueWork.Job("reminders", Duration.ZERO, () -> {
                use();
                runs.incrementAndGet();
                if (broken) {
                    throw new IllegalStateException("broken");
                }
            }, () -> next),
            new DueWork.Job("cleanup", Duration.ofHours(1), cleanups::incrementAndGet, Optional::empty)));

    /** Well after the real clock, which DatabaseActivity uses, so activity before a test's ticks is over. */
    private final Instant start = Instant.now().plus(Duration.ofHours(1));

    private void use() {
        try {
            db.getConnection();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void anUnusedAppRunsOnceAtStartAndThenOnlyTheSafetyCheck() {
        assertThat(work.tick(start)).isTrue();
        int checks = 0;
        for (Instant t = start.plus(MINUTE); t.isBefore(start.plus(Duration.ofHours(24))); t = t.plus(MINUTE)) {
            checks += work.tick(t) ? 1 : 0;
        }
        assertThat(checks).as("a day without visitors").isEqualTo(3);
    }

    @Test
    void useOfTheDatabaseBringsTheJobsBackButTheirOwnUseDoesNot() {
        Instant past = Instant.now().minus(Duration.ofMinutes(10));
        assertThat(work.tick(past)).isTrue();
        assertThat(work.tick(past.plus(MINUTE))).as("the job used the database itself").isFalse();
        use();
        assertThat(work.tick(Instant.now())).isTrue();
        assertThat(runs).hasValue(2);
        assertThat(cleanups).as("cleanup waits for its hour").hasValue(1);
    }

    @Test
    void aReminderGoesOutOnTimeWithNobodyAround() {
        next = Optional.of(start.plus(Duration.ofMinutes(90)));
        work.tick(start);
        assertThat(work.tick(start.plus(Duration.ofMinutes(89)))).isFalse();
        next = Optional.empty();
        assertThat(work.tick(start.plus(Duration.ofMinutes(90)))).isTrue();
        assertThat(work.tick(start.plus(Duration.ofMinutes(91)))).isFalse();
        assertThat(runs).hasValue(2);
    }

    @Test
    void aBrokenJobRetriesSlowlyAndTheOthersStillRun() {
        broken = true;
        work.tick(start);
        assertThat(cleanups).hasValue(1);
        assertThat(work.tick(start.plus(Duration.ofMinutes(14)))).isFalse();
        assertThat(work.tick(start.plus(Duration.ofMinutes(15)))).isTrue();
    }
}
