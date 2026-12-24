package vladyslav.stasyshyn.couple_movie.wrapped;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.push.PushProperties;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * F-08: "Your Wrapped is ready" (F-05 push) from December 1, once per couple or group and year, to everyone who
 * watched at least one film together that year. Runs in December from 10:07 to 22:00 UTC, once a
 * day and hourly while the app is used, so it reaches people in the morning in Europe and also catches couples who
 * watch their first film of the year in December.
 * Safe across instances: each couple or group is claimed by inserting its notice row first (see
 * {@link WrappedRepository#claimCouples}); the notifications go out after that claim commits.
 */
@Service
public class WrappedNotifier {

    static final LocalTime FROM = LocalTime.of(10, 7);
    static final LocalTime UNTIL = LocalTime.of(22, 0);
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

    /** Run by DueWork. */
    public void run() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        // Without push there is nobody to tell; claiming now would skip everyone once push is switched on.
        if (props.enabled() && !now.toLocalTime().isBefore(FROM) && now.toLocalTime().isBefore(UNTIL)) {
            announce(now);
        }
    }

    public Optional<Instant> nextDue() {
        return props.enabled()
                ? Optional.of(nextMorning(LocalDateTime.now(ZoneOffset.UTC)).toInstant(ZoneOffset.UTC))
                : Optional.empty();
    }

    /** The next December day's 10:07 UTC after now. */
    static LocalDateTime nextMorning(LocalDateTime now) {
        LocalDateTime next = now.toLocalDate().atTime(FROM);
        if (!next.isAfter(now)) {
            next = next.plusDays(1);
        }
        return next.getMonth() == Month.DECEMBER ? next : LocalDateTime.of(next.getYear(), 12, 1, 0, 0).with(FROM);
    }

    /** Claims and notifies every couple, group and person on their own not told yet this year; returns how many were claimed. */
    public int announce(LocalDateTime now) {
        if (now.getMonth() != Month.DECEMBER) {
            return 0;
        }
        int year = now.getYear();
        LocalDateTime from = LocalDateTime.of(year, 1, 1, 0, 0);
        LocalDateTime to = from.plusYears(1);
        int claimed = 0;
        for (char kind : new char[]{'c', 'g', 'u'}) {
            for (int i = 0; i < MAX_BATCHES; i++) {
                Integer n = tx.execute(s -> {
                    List<String> keys = switch (kind) {
                        case 'c' -> repo.claimCouples(year, from, to, now, BATCH);
                        case 'g' -> repo.claimGroups(year, from, to, now, BATCH);
                        default -> repo.claimPeople(year, from, to, now, BATCH);
                    };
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
                : subjectKey.startsWith("u:") ? "/Wrapped?mine=1&year=" + year : "/Wrapped?year=" + year;
        Map<String, String> params = subjectKey.startsWith("u:")
                ? Map.of("year", String.valueOf(year), "mine", "1") : Map.of("year", String.valueOf(year));
        for (Long user : repo.recipients(subjectKey)) {
            push.notify(user, PushCategory.WRAPPED_READY, params, path, "wrapped-" + year);
        }
    }
}
