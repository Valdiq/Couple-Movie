package vladyslav.stasyshyn.couple_movie.wrapped;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.push.PushProperties;

import java.time.LocalDateTime;
import java.time.Month;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * F-08: "Your Wrapped is ready" (F-05 push) from December 1, once per couple or group and year, to everyone who
 * watched at least one film together that year. Runs hourly from 10:07 to 21:07 UTC in December, so it reaches
 * people in the morning in Europe and also catches couples who watch their first film of the year in December.
 * Safe across instances: each couple or group is claimed by inserting its notice row first (see
 * {@link WrappedRepository#claimCouples}); the notifications go out after that claim commits.
 */
@Service
public class WrappedNotifier {

    static final int BATCH = 500;
    static final int MAX_BATCHES = 40;

    private final WrappedRepository repo;
    private final PushNotifier push;
    private final PushProperties props;
    private final TransactionTemplate tx;

    public WrappedNotifier(WrappedRepository repo, PushNotifier push, PushProperties props, TransactionTemplate tx) {
        this.repo = repo;
        this.push = push;
        this.props = props;
        this.tx = tx;
    }

    @Scheduled(cron = "0 7 10-21 * 12 *", zone = "UTC")
    public void run() {
        // Without push there is nobody to tell; claiming now would skip everyone once push is switched on.
        if (props.enabled()) {
            announce(LocalDateTime.now(ZoneOffset.UTC));
        }
    }

    /** Claims and notifies every couple and group not told yet this year; returns how many were claimed. */
    public int announce(LocalDateTime now) {
        if (now.getMonth() != Month.DECEMBER) {
            return 0;
        }
        int year = now.getYear();
        LocalDateTime from = LocalDateTime.of(year, 1, 1, 0, 0);
        LocalDateTime to = from.plusYears(1);
        int claimed = 0;
        for (boolean couples : new boolean[]{true, false}) {
            for (int i = 0; i < MAX_BATCHES; i++) {
                Integer n = tx.execute(s -> {
                    List<String> keys = couples ? repo.claimCouples(year, from, to, now, BATCH)
                            : repo.claimGroups(year, from, to, now, BATCH);
                    keys.forEach(k -> tell(k, year));
                    return keys.size();
                });
                claimed += n == null ? 0 : n;
                if (n == null || n < BATCH) {
                    break;
                }
            }
        }
        return claimed;
    }

    private void tell(String subjectKey, int year) {
        String path = subjectKey.startsWith("g:") ? "/Wrapped?group=" + subjectKey.substring(2) + "&year=" + year
                : "/Wrapped?year=" + year;
        for (Long user : repo.recipients(subjectKey)) {
            push.notify(user, PushCategory.WRAPPED_READY, Map.of("year", String.valueOf(year)), path,
                    "wrapped-" + year);
        }
    }
}
