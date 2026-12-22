package vladyslav.stasyshyn.couple_movie.night;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.night.MovieNightRepository.Night;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushRepository;
import vladyslav.stasyshyn.couple_movie.push.PushService;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;
import vladyslav.stasyshyn.couple_movie.service.EmailService;
import vladyslav.stasyshyn.couple_movie.translation.MovieLocalizer;
import vladyslav.stasyshyn.couple_movie.translation.MovieTranslation;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * R-27: emails the other people of a movie night when it is planned, changed or cancelled, so a partner without push
 * on any device still hears about it. Each recipient gets it in their app language (the film title translated when
 * there is a translation), only with a verified address, and only while "Email me about movie nights" is on.
 *
 * <p>Sent after the request's transaction commits, on a background thread: a rolled-back change sends nothing, and a
 * slow or failing mail server never delays or breaks the request.
 */
@Component
public class NightMailer {

    private static final Logger log = LoggerFactory.getLogger(NightMailer.class);
    static final Set<PushCategory> EMAILED = Set.of(PushCategory.MOVIE_NIGHT_PLANNED, PushCategory.MOVIE_NIGHT_CHANGED,
            PushCategory.MOVIE_NIGHT_CANCELLED);

    private final EmailService email;
    private final UserRepository users;
    private final PushRepository settings;
    private final MovieLocalizer localizer;
    private final String frontendUrl;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public NightMailer(EmailService email, UserRepository users, PushRepository settings, MovieLocalizer localizer,
                       @Value("${app.frontend.url}") String frontendUrl) {
        this.email = email;
        this.users = users;
        this.settings = settings;
        this.localizer = localizer;
        this.frontendUrl = frontendUrl;
    }

    /**
     * Queues the email to {@code recipients} (the caller leaves out who made the change).
     *
     * @param actorName who made the change
     * @param groupName the group's name, null for a couple's night
     * @param path      the app page of the night, for example {@code /Couple?night=12}
     */
    public void queue(List<Long> recipients, PushCategory category, Night night, String actorName, String groupName,
                      String path) {
        if (!EMAILED.contains(category) || recipients.isEmpty()) {
            return;
        }
        List<Long> to = List.copyOf(recipients);
        Runnable task = () -> to.forEach(id -> send(id, category, night, actorName, groupName, path));
        Runnable dispatch = () -> executor.execute(task);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch.run();
                }
            });
        } else {
            dispatch.run();
        }
    }

    void send(long userId, PushCategory category, Night night, String actorName, String groupName, String path) {
        try {
            User user = users.findById(userId).orElse(null);
            if (user == null || !user.isVerified() || user.getEmail() == null || user.getEmail().isBlank()
                    || !settings.preferences(userId).emailMovieNights()) {
                return;
            }
            String lang = PushService.language(settings.language(userId));
            String title = null;
            if (night.film() != null) {
                MovieTranslation t = "en".equals(lang) ? null
                        : localizer.translations(List.of(night.film().imdbId()), lang).get(night.film().imdbId());
                title = MovieLocalizer.titles(night.film().title(), t).title();
            }
            NightEmailText.Mail mail = NightEmailText.of(lang).compose(category, lang, actorName, groupName,
                    night.localStart(), night.timeZone(), title, frontendUrl + path);
            email.sendNotificationEmail(user.getEmail(), mail.subject(), mail.body());
        } catch (RuntimeException e) {
            log.warn("Movie night email for night {} not sent: {}", night.id(), e.getClass().getSimpleName());
        }
    }
}
