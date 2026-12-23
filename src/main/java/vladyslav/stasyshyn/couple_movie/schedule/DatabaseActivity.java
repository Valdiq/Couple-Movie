package vladyslav.stasyshyn.couple_movie.schedule;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;

/**
 * Remembers when the app last took a database connection, so {@link DueWork} can leave a sleeping database alone.
 * The timed jobs' own connections do not count, otherwise they would keep themselves going.
 */
@Component
public class DatabaseActivity implements BeanPostProcessor {

    private final ThreadLocal<Boolean> ignored = ThreadLocal.withInitial(() -> false);
    private volatile Instant lastUse = Instant.EPOCH;

    public Instant lastUse() {
        return lastUse;
    }

    /** Runs the work without counting its connections as activity. */
    void ignoring(Runnable work) {
        ignored.set(true);
        try {
            work.run();
        } finally {
            ignored.remove();
        }
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        return bean instanceof DataSource pool ? new Watched(pool) : bean;
    }

    private void used() {
        if (!ignored.get()) {
            lastUse = Instant.now();
        }
    }

    private final class Watched extends DelegatingDataSource {

        Watched(DataSource pool) {
            super(pool);
        }

        @Override
        public Connection getConnection() throws SQLException {
            used();
            return super.getConnection();
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            used();
            return super.getConnection(username, password);
        }
    }
}
