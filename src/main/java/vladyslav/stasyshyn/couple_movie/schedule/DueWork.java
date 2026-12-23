package vladyslav.stasyshyn.couple_movie.schedule;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vladyslav.stasyshyn.couple_movie.liveswipe.GuestInviteService;
import vladyslav.stasyshyn.couple_movie.liveswipe.LiveSwipeService;
import vladyslav.stasyshyn.couple_movie.night.MovieNightService;
import vladyslav.stasyshyn.couple_movie.sealed.SealedRatingService;
import vladyslav.stasyshyn.couple_movie.skips.SkipService;
import vladyslav.stasyshyn.couple_movie.vote.GroupVoteService;
import vladyslav.stasyshyn.couple_movie.wrapped.WrappedNotifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Every timed job that uses the database. An uptime check keeps the server awake all day, but the database (Neon) has
 * a monthly allowance of awake hours and sleeps after 5 minutes without a query, so nothing here may query it "just to
 * look". Once a minute the jobs run only if
 * <ul>
 *   <li>the app used the database since the last run (it is awake, and something may have changed),</li>
 *   <li>the time a job asked for has come (a reminder, a vote deadline), or</li>
 *   <li>{@link #SAFETY} passed, for work created by another instance that has since stopped.</li>
 * </ul>
 * A new job that queries the database belongs in this list, not under its own {@code @Scheduled}.
 */
@Component
public class DueWork {

    private static final Logger log = LoggerFactory.getLogger(DueWork.class);

    static final Duration SAFETY = Duration.ofHours(6);
    /** A failing job must not keep the database awake by retrying every minute. */
    static final Duration RETRY = Duration.ofMinutes(15);
    /** A request may commit a little after it took its connection. */
    static final Duration COMMIT_GRACE = Duration.ofSeconds(30);

    /**
     * One job.
     *
     * @param every   when the jobs run, this one is skipped until so much time has passed since its last run
     * @param nextDue when the job must run even if nobody uses the app; empty = it can wait
     */
    static final class Job {
        private final String name;
        private final Duration every;
        private final Runnable work;
        private final Supplier<Optional<Instant>> nextDue;
        private Instant lastRun = Instant.EPOCH;
        private Instant due = Instant.MAX;

        Job(String name, Duration every, Runnable work, Supplier<Optional<Instant>> nextDue) {
            this.name = name;
            this.every = every;
            this.work = work;
            this.nextDue = nextDue;
        }
    }

    private final DatabaseActivity activity;
    private final List<Job> jobs;
    private Instant lastRun = Instant.EPOCH;

    @Autowired
    public DueWork(DatabaseActivity activity, GroupVoteService votes, MovieNightService nights,
                   SealedRatingService sealed, WrappedNotifier wrapped, GuestInviteService guests,
                   LiveSwipeService liveSwipe, SkipService skips) {
        this(activity, List.of(
                // Votes first: a decided vote may plan a night.
                new Job("group votes", Duration.ZERO, votes::runDueWork, votes::nextDue),
                new Job("movie nights", Duration.ZERO, nights::runDueWork, nights::nextDue),
                new Job("sealed ratings", Duration.ZERO, sealed::revealOverdueRounds, sealed::nextDue),
                new Job("wrapped", Duration.ofHours(1), wrapped::run, wrapped::nextDue),
                new Job("expired guests", Duration.ofMinutes(15), guests::cleanUp, Optional::empty),
                new Job("old live swipe sessions", Duration.ofHours(1), liveSwipe::purgeOld, Optional::empty),
                new Job("old skips", Duration.ofDays(1), skips::deleteExpired, Optional::empty)));
    }

    DueWork(DatabaseActivity activity, List<Job> jobs) {
        this.activity = activity;
        this.jobs = jobs;
    }

    @Scheduled(cron = "${app.due-work.cron:15 * * * * *}")
    public void tick() {
        tick(Instant.now());
    }

    /** Runs what is due; false when the database was left alone. */
    synchronized boolean tick(Instant now) {
        boolean used = !activity.lastUse().isBefore(lastRun.minus(COMMIT_GRACE));
        boolean due = jobs.stream().anyMatch(j -> !j.due.isAfter(now));
        if (!used && !due && now.isBefore(lastRun.plus(SAFETY))) {
            return false;
        }
        lastRun = now;
        activity.ignoring(() -> {
            List<Job> failed = jobs.stream().filter(j -> !run(j, now)).toList();
            // Asked after all jobs ran: one job may create work for another.
            jobs.forEach(j -> j.due = failed.contains(j) ? now.plus(RETRY) : nextDue(j, now));
        });
        return true;
    }

    private static boolean run(Job job, Instant now) {
        if (now.isBefore(job.lastRun.plus(job.every)) && job.due.isAfter(now)) {
            return true;
        }
        job.lastRun = now;
        try {
            job.work.run();
            return true;
        } catch (RuntimeException e) {
            log.warn("Timed job '{}' failed", job.name, e);
            return false;
        }
    }

    private static Instant nextDue(Job job, Instant now) {
        try {
            return job.nextDue.get().orElse(Instant.MAX);
        } catch (RuntimeException e) {
            log.warn("Timed job '{}': next due time unknown", job.name, e);
            return now.plus(RETRY);
        }
    }
}
