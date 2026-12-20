package vladyslav.stasyshyn.couple_movie.surprise;

import vladyslav.stasyshyn.couple_movie.entity.User;

import java.util.List;

/**
 * F-14 extension point for "your services": keeps only the candidate films the user can stream. Implemented by the
 * F-03 {@code WatchProviderService} from real provider data; Surprise Me calls it only when the person turns on
 * "only on my services", so no availability is ever made up.
 */
public interface WatchAvailability {

    /**
     * The candidates (best first) that are available to {@code user}, in the same order.
     *
     * @param country the browser's country, used when the user saved none (may be null)
     */
    List<String> available(List<String> imdbIds, User user, String country);
}
