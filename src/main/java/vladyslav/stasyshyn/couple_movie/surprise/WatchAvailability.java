package vladyslav.stasyshyn.couple_movie.surprise;

import vladyslav.stasyshyn.couple_movie.entity.User;

import java.util.List;

/**
 * F-14 extension point for "your services": keeps only the candidate films the user can stream. F-03 (where to watch)
 * replaces {@link AnyService} with a bean that reads real provider data; until then nothing is filtered and the UI
 * offers no services filter, so no availability is ever made up.
 */
public interface WatchAvailability {

    /** The candidates (best first) that are available to {@code user}, in the same order. */
    List<String> available(List<String> imdbIds, User user);

    /** The default until F-03: every film counts as available. */
    final class AnyService implements WatchAvailability {
        @Override
        public List<String> available(List<String> imdbIds, User user) {
            return imdbIds;
        }
    }
}
